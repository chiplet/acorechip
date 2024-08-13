// SPDX-License-Identifier: Apache-2.0

// Chisel module ACoreChip
// Inititally written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2021-05-27

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.stage.{ChiselStage, ChiselGeneratorAnnotation}
import a_core_common._
import a_core_common.util._
import acorebase._
import progmem._
import amba.axi4l._
import amba.common._
import jtag._
import jtag.config._

import java.nio.file.Paths
import scala.collection.immutable.ListMap

/** IO definitions for ACoreChip */
class ACoreChipIO(hasTRSTn: Boolean = false, 
                  enable_debug: Boolean = false) extends Bundle {
  // Jtag IOs
  val jtag = Flipped(new TAPIO(hasTRSTn))
  // Core error flag
  val core_fault = Output(Bool())
  // Memory mapped IO
  val gpi = Input(UInt(32.W))
  val gpo = Output(UInt(32.W))
  // uart
  val tx = Output(Bool())
  val rx = Input(Bool())
  // Debug interface
  val debug = if (enable_debug) Some(DebugIO()) else None
}

/**
  * Module definition for ACoreChip
  *
  * @param config ACoreConfig configuration class
  * @param jtag_config JTAG Config
  * @param gen_cheaders Generate C header files
  * @param cheaders_target_dir Target directory for generated C header files
  */
class ACoreChip(
  config: ACoreConfig,
  jtag_config: JtagConfig,
  gen_cheaders: Boolean = false,
  cheaders_target_dir: Option[String] = None
) extends Module with genCHeaders {

  override def desiredName = "acorechip"

  val io = IO(new ACoreChipIO(hasTRSTn=jtag_config.has_trstn.getOrElse(false), enable_debug=config.debug))

  //=========================================== Submodules =============================================

  val jtag = Module(new JTAG(config=jtag_config)) 
  val core = Module(new ACoreBase(config=config, enable_rvfi=false))

  val aclk = clock
  val aresetn = !(reset.asBool)


  val progmem = Module(new ProgMem(first_addr=config.pc_init, depth_bits=config.progmem_depth, addr_width=config.addr_width,
    data_width=config.data_width))
  val ram = Module(new AXI4LSRAM(addr_width=32, data_width=32, mem_depth=config.datamem_depth-2, if_type="dual-port"))
  val gpio = Module(new AXI4LGPIO(addr_width=32, data_width=32, withSync=true))
  val uart = Module(new AXI4LUART(addr_width=32, data_width=32, tx_fifo_depth=8))
  val errorSlave = Module(new AXI4LError(addr_width=32, data_width=32))

  // errorSlave must be index 0
  // ListMap maintains order
  val default_memory_map = ListMap[MemoryRange, AXI4LSlave] (
    MemoryRange(begin="h0000_0000", depth=2, mode=MemoryMode.RW, cached=false) -> errorSlave,
    MemoryRange(begin=config.pc_init, depth=config.progmem_depth, mode=MemoryMode.R, cached=false) -> progmem,
    MemoryRange(begin="h2000_0000", depth=config.datamem_depth, mode=MemoryMode.RW, cached=true) -> ram,
    MemoryRange(begin="h3000_0000", depth=5, mode=MemoryMode.RW, cached=false) -> gpio,
    MemoryRange(begin="h3000_1000", depth=4, mode=MemoryMode.W, cached=false) -> uart
  )

  var extra_memory_map = scala.collection.mutable.Map[MemoryRange, AXI4LSlave]()

  // Store extra masters to a list
  var master_list = List[AXI4LDMA]()

  // Optional direct memory access modules
  for ((dma, i) <- config.memory_bus.extra_masters.dmas.zipWithIndex) {
    if (dma.use) {
      val dma = Module(new AXI4LDMA(addr_width=config.addr_width,
                                    data_width=config.data_width,
                                    fifo_depth=config.memory_bus.extra_masters.dmas(i).fifo_depth,
                                    increment_depth=config.memory_bus.extra_masters.dmas(i).increment_depth))
      master_list = master_list :+ dma
      extra_memory_map += (MemoryRange(begin=config.memory_bus.extra_slaves.dma_controllers(i).address,
                                      depth = 6) -> dma)
      dma.clk_rst.ACLK := aclk
      dma.clk_rst.ARESETn := aresetn
      dma.io.start_trigger := 0.U
    }
  }

  val memory_map: ListMap[MemoryRange, AXI4LSlave] = default_memory_map ++ extra_memory_map
  
  val interconnect = Module(new AXI4LXBar(addr_width=32, data_width=32, n_masters=config.n_masters, memory_map.keySet.toSeq, arb_type = "round-robin"))
  interconnect.clk_rst.ACLK := aclk
  interconnect.clk_rst.ARESETn := aresetn
  
  val lsu = Module(new LSU(memory_map=memory_map, config=config))
  
  lsu.io.lsu_port <> interconnect.slave_ports(0)

  if (gen_cheaders) printAllCHeaders()

  def printAllCHeaders() = {
    val target_dir = cheaders_target_dir.getOrElse(System.getProperty("user.dir"))
    genCHeaders(memory_map, file=Paths.get(target_dir, "a-core.h").toString(), moduleName="a_core")
    for (module <- memory_map.values) {
      module match {
        case x: AXI4LGPIO => genCHeaders(x.memory_map, file=Paths.get(target_dir, "/acore-gpio.h").toString(), moduleName="gpio")
        case x: AXI4LUART => genCHeaders(x.memory_map, file=Paths.get(target_dir, "/acore-uart.h").toString(), moduleName="uart")
        case x: AXI4LDMA =>  genCHeaders(x.memory_map, file=Paths.get(target_dir, "/acore-dma.h").toString(), moduleName="dma")
        case _ => 
      }
    }
  }

  for ((module,i) <- master_list.zipWithIndex) {
    interconnect.slave_ports(i+1) <> module.io.axi4l
    module.clk_rst.ACLK := aclk
    module.clk_rst.ARESETn := aresetn
  }

  for ((module,i) <- memory_map.values.zipWithIndex) {
    interconnect.master_ports(i) <> module.slave_port
    module.clk_rst.ACLK := aclk
    module.clk_rst.ARESETn := aresetn
  }

  core.io.dmem <> lsu.io.core

  //================================== Connections between modules ==================================== 

  val prog_addr_cdc_reg = synchronize(jtag.tdrio.out(1)) 
  val prog_data_cdc_reg = synchronize(jtag.tdrio.out(2)) 
  val prog_write_en_cdc_reg = synchronize(jtag.tdrio.out(3)) 
  val core_en_cdc_reg = synchronize(jtag.tdrio.out(4)) 
  progmem.io.programming_iface.addr := prog_addr_cdc_reg
  progmem.io.programming_iface.data := prog_data_cdc_reg
  progmem.io.prog_write_en := prog_write_en_cdc_reg
  core.io.core_en := core_en_cdc_reg

  //progmem
  core.io.ifetch_rdata_valid := progmem.io.mem_rdata_valid
  core.io.ifetch_rdata := progmem.io.mem_rdata
  core.io.ifetch_gnt := progmem.io.mem_gnt
  core.io.ifetch_fault := progmem.io.fault
  progmem.io.mem_raddr := core.io.ifetch_raddr
  progmem.io.mem_req := core.io.ifetch_req


  //================================= Connections to external world =================================== 

  // gpio
  io.gpo := gpio.io.out_vec
  gpio.io.in_vec := io.gpi

  // uart
  io.tx := uart.io.tx
  uart.io.rx := io.rx

  io.core_fault := core.io.core_fault
  if (config.debug) {
    io.debug.get.instruction_text := core.io.debug.get.instruction_text
  }

  // JTAG TAP  
  io.jtag <> jtag.tapio
  jtag.tdrio.in := DontCare  // TODO: Figure out what is not connected
  
  // Connect TRSTn if defined
  if (jtag_config.has_trstn.getOrElse(false)) {
    // syncronize async reset deassertion
    val trstn_sync = Module(new AsyncResetSyncBB(activeLow = true))
    trstn_sync.io.clock := clock
    trstn_sync.io.areset_in := io.jtag.TRSTn.get
    jtag.tapio.TRSTn.get := trstn_sync.io.areset_sync
  }

}

/** This gives you verilog */
object ACoreChip extends App with a_core_common.OptionParser {
  // Parse command-line arguments
  val default_opts : Map[String, String] = Map(
    "-core_config"         ->  "core-default.yml",
    "-jtag_config"         ->  "jtag-config.yml",
    "-isa_string"          -> "",
    "-cheaders_target_dir" ->  "include",
    "-gen_cheaders"        ->  "false"
  )
  val help = Seq(
    ("-core_config",         "String",   "A-Core configuration YAML file. Default \"core-default.yml\"."),
    ("-jtag_config",         "String",   "JTAG configuration YAML file path. Default \"jtag-config.yml\"."),
    ("-isa_string",          "String",  "Manually set isa_string (e.g. \"rv32imfc\")."),
    ("-cheaders_target_dir", "String",   "Path where to save generated include files. Default \"include\""),
    ("-gen_cheaders",        "Boolean",  "Generate C Headers for compatible modules (e.g. AXI4LSlave's). Default \"false\".")
  )
  val (options, arguments) = getopts(default_opts, args.toList, help)
  printopts(options, arguments)

  val core_config_file = options("-core_config")
  val core_config: ACoreConfig = ACoreConfig.loadFromFile(core_config_file)

  val isa_string = options("-isa_string")
  
  if (isa_string != "") {
    core_config.extension_set = ACoreConfig.parseExtensionSet(isa_string)
  }

  core_config.validate()

  println(core_config)

  // Parse JTAG configuration from a YAML file
  val jtag_config_file = options("-jtag_config")
  var jtag_config: Option[JtagConfig] = None
  JtagConfig.loadFromFile(jtag_config_file) match {
    case Left(config) => jtag_config = Some(config)
    case Right(err) => {
      System.err.println(s"\nCould not load JTAG configuration from file:\n${err.msg}")
      System.err.println("Run your JTAG configuration YAML through jtag-config-lint for more comprehensive checks!")
      System.err.println("TODO: link to jtag-config-lint repository")
      System.exit(-1)
    }
  }

  val annos = Seq(ChiselGeneratorAnnotation(() => new ACoreChip(
      config=core_config,
      jtag_config=jtag_config.get,
      gen_cheaders=options("-gen_cheaders").toBoolean,
      cheaders_target_dir=Option(options("-cheaders_target_dir"))
  )))
  (new ChiselStage).execute(arguments.toArray, annos)
}

