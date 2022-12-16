// SPDX-License-Identifier: Apache-2.0

// Chisel module ACoreChip
// Inititally written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2021-05-27

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.stage.{ChiselStage, ChiselGeneratorAnnotation}
import a_core_common._
import acorebase._
import progmem._
import amba.axi4l._
import amba.common._
import jtag._
import jtag.config._

import java.nio.file.Paths

/** IO definitions for ACoreChip */
class ACoreChipIO(progmem_depth_bits: Int = 16, hasTRSTn: Boolean = false) extends Bundle {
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
}

// TODO: Should this reuse ACoreBase DebugIO instead?
class DebugIO extends Bundle {
  val instruction_text = Output(Bits(100.W))
}

/** Invert active low async reset and synchronize its deassertation
  * Use this to synchronize asyncronous resets from top-level IO
  */
class AsyncResetSyncBB(activeLow: Boolean = false) extends BlackBox with HasBlackBoxInline {
  val io = IO(new Bundle {
    val clock       = Input(Clock())        // system clock
    val areset_in   = Input(AsyncReset())   // async reset from external world with configurable polarity
    val areset_sync = Output(AsyncReset())  // active high async reset with synchronized deassertion
  })
  val polarity = if (activeLow) "negedge" else "posedge"
  val level = if (activeLow) "!areset_in" else "areset_in"
  setInline(
    "AsyncResetSyncBB.v",
    s"""
    |module AsyncResetSyncBB(
    |  input  wire clock,
    |  input  wire areset_in,
    |  output wire areset_sync
    |);
    |  reg first, second;
    |  always @(posedge clock or $polarity areset_in)
    |    if ($level) begin
    |      first <= 1'b1;
    |      second <= 1'b1;
    |    end else begin
    |      first <= 1'b0;
    |      second <= first;
    |    end
    |  assign areset_sync = second;
    |endmodule
    """.stripMargin
  )
}

/** Module definition for ACoreChip */
class ACoreChip(
  XLEN: Int = 32,
  progmem_depth_bits: Int = 16,
  debug: Boolean = false,
  jtag_config: JtagConfig,
  gen_cheaders: Boolean = false,
  cheaders_target_dir: Option[String] = None
) extends Module with genCHeaders {

  val io = IO(new ACoreChipIO(hasTRSTn=jtag_config.has_trstn.getOrElse(false)))
  val debug_io = if (debug) Some(IO(new DebugIO)) else None

  //=========================================== Submodules =============================================
  
  val jtag = Module(new JTAG(config=jtag_config)) 
  val core = Module(new ACoreBase(debug=debug, enable_rvfi=false))

  val aclk = clock
  val aresetn = !(reset.asBool)

  val progmem = Module(new ProgMem(first_addr="h0000_1000", depth_bits=progmem_depth_bits, addr_width=XLEN, data_width=XLEN))
  val ram = Module(new AXI4LSRAM(addr_width=32, data_width=32, mem_depth=12))
  val gpio = Module(new AXI4LGPIO(addr_width=32, data_width=32, XLEN=32, withSync=true))
  val uart = Module(new AXI4LUART(addr_width=32, data_width=32, XLEN=XLEN))

  val memory_map = Map[MemoryRange, AXI4LSlave] (
    MemoryRange(begin="h0000_1000", depth=progmem_depth_bits, mode=MemoryMode.R) -> progmem,
    MemoryRange(begin="h2000_0000", depth=12+2, mode=MemoryMode.RW) -> ram,
    MemoryRange(begin="h3000_0000", depth=5, mode=MemoryMode.RW) -> gpio,
    MemoryRange(begin="h3000_1000", depth=4, mode=MemoryMode.W) -> uart
  )

  if (gen_cheaders) printAllCHeaders()

  def printAllCHeaders() = {
    val target_dir = cheaders_target_dir.getOrElse(System.getProperty("user.dir"))
    genCHeaders(memory_map, file=Paths.get(target_dir, "a-core.h").toString(), moduleName="a_core")
    gpio.genCHeaders(gpio.memory_map, file=Paths.get(target_dir, "/acore-gpio.h").toString(), moduleName="ACORE_GPIO")
    uart.genCHeaders(uart.memory_map, file=Paths.get(target_dir, "/acore-uart.h").toString(), moduleName="ACORE_UART")
  }
  
  // FIXME: Disallow overlapping memory ranges in memory map

  val axi4l_mm_demux = Module(new AXI4LMMDemux(addr_width=32, data_width=32, memory_map))
  axi4l_mm_demux.clk_rst.ACLK := aclk
  axi4l_mm_demux.clk_rst.ARESETn := aresetn

  // TODO: turn into a function somewhere
  core.lsu_io <> axi4l_mm_demux.slave_port
  for ((module,i) <- memory_map.values.zipWithIndex) {
    axi4l_mm_demux.master_ports(i) <> module.slave_port
    module.clk_rst.ACLK := aclk
    module.clk_rst.ARESETn := aresetn
  }

  //================================== Connections between modules ==================================== 

  // TODO: move to a_core_common
  def synchronize(s: UInt) = {
    val first = RegNext(s)
    RegNext(first)
  }
  // Double-flop synchronizers or clock domain crossing
  // The suffix `_cdc_reg` can be used as a search term for timing constraints
  val prog_addr_cdc_reg = synchronize(jtag.tdrio.out(1)) 
  val prog_data_cdc_reg = synchronize(jtag.tdrio.out(2)) 
  val prog_write_en_cdc_reg = synchronize(jtag.tdrio.out(3)) 
  val core_en_cdc_reg = synchronize(jtag.tdrio.out(4)) 
  println(prog_addr_cdc_reg)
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
  if (debug) {
    debug_io.get.instruction_text := core.debug_io.get.instruction_text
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
    "-isa_string"          ->  "rv32i",
    "-progmem_depth_bits"  ->  "16",
    "-config_file"         ->  "jtag-config.yml",
    "-debug"               ->  "false",
    "-cheaders_target_dir" ->  "include",
    "-gen_cheaders"        ->  "false"
  )
  val help = Seq(
    ("-debug",               "Boolean",  "Generate debug nets. Default \"false\""),
    ("-isa_string",          "String",   "RISC-V ISA string. Default \"rv32i\""),
    ("-progmem_depth_bits",  "Int",      "Program memory address bus depth in bits. Default \"16\""),
    ("-config_file",         "String",   "Generator YAML configuration file name. Default \"jtag-config.yml\"."),
    ("-cheaders_target_dir", "String",   "Path where to save generated include files"),
    ("-gen_cheaders",        "Boolean",  "Generate C Headers for compatible modules (e.g. AXI4LSlave's)")
  )
  val (options, arguments) = getopts(default_opts, args.toList, help)
  printopts(options, arguments)

  // parse options isa_string from isa string and update ACoreOptions state
  val isa_string = options("-isa_string")
  if (!ACoreOptions.from(isa_string)) {
    println("Error: Could not parse A-Core options from \"-isa_string "+isa_string+"\"")
    sys.exit(-1)
  }
  println(ACoreOptions)

  // Parse JTAG configuration from a YAML file
  val config_file = options("-config_file")
  var jtag_config: Option[JtagConfig] = None
  JtagConfig.loadFromFile(config_file) match {
    case Left(config) => jtag_config = Some(config)
    case Right(err) => {
      System.err.println(s"\nCould not load JTAG configuration from file:\n${err.msg}")
      System.err.println("Run your JTAG configuration YAML through jtag-config-lint for more comprehensive checks!")
      System.err.println("TODO: link to jtag-config-lint repository")
      System.exit(-1)
    }
  }

  val annos = Seq(ChiselGeneratorAnnotation(() => new ACoreChip(
      XLEN=ACoreOptions.xlen,
      progmem_depth_bits=options("-progmem_depth_bits").toInt,
      jtag_config=jtag_config.get,
      debug=options("-debug").toBoolean,
      gen_cheaders=options("-gen_cheaders").toBoolean,
      cheaders_target_dir=Option(options("-cheaders_target_dir"))
  )))
  (new ChiselStage).execute(arguments.toArray, annos)
}

