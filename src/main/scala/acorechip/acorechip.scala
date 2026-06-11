// SPDX-License-Identifier: Apache-2.0
package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.stage.{ChiselStage, ChiselGeneratorAnnotation}
import acoreblocks.common._
import acoreblocks.common.util._
import acoreblocks.acorebase._
import acoreblocks.icache._
import acoreblocks.debug._
import amba.axi4l._
import amba.common._
import jtag._
import jtag.config._
import acorechip.config._
import genericblocks.asyncqueue._
import genericblocks.asyncqueue.modules._
import genericblocks.static_clkdiv._

import java.nio.file.Paths
import scala.collection.immutable.ListMap
import acoreblocks.intctrl.AXI4LTimerIPI
import acoreblocks.intctrl.AXI4LPLICtrl
import acoreblocks.intctrl.ExtInterruptSource

/** IO definitions for ACoreChip */
class ACoreChipIO(
    hasTRSTn: Boolean = false,
    enable_debug: Boolean = false
) extends Bundle {
  // Jtag IOs
  val jtag = Flipped(new TAPIO(hasTRSTn))
  // Core error flag
  val core_fault = Output(Bool())
  // Memory mapped IO
  val gpi = Input(UInt(32.W))
  val gpo = Output(UInt(32.W))

  // uart
  val uart = new Bundle {
    val tx = Output(Bool())
    val rx = Input(Bool())
  }

  // Debug interface
  val debug = if (enable_debug) Some(DebugIO()) else None
}

/** Module definition for ACoreChip
  *
  * @param acorechip_config
  *   ACoreChip configuration class
  * @param jtag_config
  *   JTAG Config
  * @param gen_cheaders
  *   Generate C header files
  * @param cheaders_target_dir
  *   Target directory for generated C header files
  */
class ACoreChip(
    acorechip_config: ACoreChipConfig,
    jtag_config: JtagConfig,
    gen_cheaders: Boolean = false,
    cheaders_target_dir: Option[String] = None
) extends Module with genCHeaders {

  override def desiredName = "acorechip"

  val ch_target_dir = cheaders_target_dir.getOrElse(System.getProperty("user.dir"))

  val uart_tx_en = true
  val uart_rx_en = true

  val io = IO(new ACoreChipIO(
    hasTRSTn = jtag_config.has_trstn.getOrElse(false),
    enable_debug = acorechip_config.core_config.debug
  ))

  val clk_rst = Wire(new AXI4LClkRst)
  clk_rst.ACLK    := clock
  clk_rst.ARESETn := !(reset.asBool)

  // =========================================== Chip modules ===========================================

  val jtag_debug = Module(new JtagDebug(jtag_config, addr_width = 32, data_width = 32))

  val core = Seq.tabulate(acorechip_config.number_of_cores) { i =>
    Module(new ACoreBase(
      config = acorechip_config.core_config,
      enable_rvfi = false,
      hartid = i
    ))
  }

  val progmem = Module(new AXI4LSRAM(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width,
    mem_depth = acorechip_config.progmem_depth - 2,
    if_type = "dual-port"
  ))

  val ram = Module(new AXI4LSRAM(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width,
    mem_depth = acorechip_config.datamem_depth - 2,
    if_type = "dual-port"
  ))

  val gpio = Module(new AXI4LGPIO(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width,
    withSync = true
  ))

  val uart = Module(new AXI4LUART(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width,
    tx_en = uart_tx_en,
    rx_en = uart_rx_en,
    tx_fifo_depth = 8
  ))

  val int_ctrl = Module(new AXI4LTimerIPI(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width,
    n_cores = acorechip_config.number_of_cores
  ))

  val pli_ctrl = Module(new AXI4LPLICtrl(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width,
    n_cores = acorechip_config.number_of_cores,
    int_srcs = Seq(
      ExtInterruptSource("DMA", "Platform DMA"),
      ExtInterruptSource("UART", "UART RX fifo has data"),
      ExtInterruptSource("GPI", "IO interrupt")
    ),
    prio_width = 4
  ))

  val sctrl = Module(new AXI4LSCTRL(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width
  ))

  val errorSlave = Module(new AXI4LError(
    addr_width = acorechip_config.core_config.addr_width,
    data_width = acorechip_config.core_config.data_width
  ))

  // lazy val because we define memory_map later
  lazy val interconnect = Module(new AXI4LXBar(
    addr_width = 32,
    data_width = 32,
    n_masters = acorechip_config.n_masters + 1,
    memory_map,
    arb_type = "round-robin"
  ))

  // Memory map for AXI4L Crossbar
  // errorSlave must be index 0
  val default_memory_map = Seq[MemoryRange](
    MemoryRange(
      begin = 0,
      end = acorechip_config.core_config.pc_init.U.litValue - 1,
      mode = MemoryMode.RW,
      name = "AXI4LERROR"
    ),
    MemoryRange(
      begin = acorechip_config.core_config.pc_init,
      depth = acorechip_config.progmem_depth,
      mode = MemoryMode.R,
      name = "PROGMEM"
    ),
    MemoryRange(begin = "h2000_0000", depth = acorechip_config.datamem_depth, mode = MemoryMode.RW, name = "AXI4LSRAM"),
    MemoryRange(begin = "h3000_0000", depth = 5, mode = MemoryMode.RW, name = "AXI4LGPIO"),
    MemoryRange(begin = "h3000_1000", depth = 4, mode = MemoryMode.W, name = "AXI4LUART"),
    MemoryRange(begin = "h3000_3000", depth = 8, mode = MemoryMode.RW, name = "AXI4LTIMERIPI"),
    MemoryRange(begin = "h4000_0000", depth = 26, mode = MemoryMode.RW, name = "AXI4LPLIC"),
    MemoryRange(begin = "h3001_0000", depth = 2, mode = MemoryMode.RW, name = "AXI4LSCTRL")
  )

  // Entries to be added to the crossbar memory map
  var extra_memory_map = List[MemoryRange]()

  // Store extra masters to a list
  var master_list = List[AXI4LDMA]()

  // Optional direct memory access (DMA) modules
  var dma_use = false

  for ((dma, i) <- acorechip_config.memory_bus.extra_masters.dmas.zipWithIndex) {
    if (dma.use) {
      dma_use = true
      val dma = Module(new AXI4LDMA(
        addr_width = acorechip_config.core_config.addr_width,
        data_width = acorechip_config.core_config.data_width,
        fifo_depth = acorechip_config.memory_bus.extra_masters.dmas(i).fifo_depth,
        increment_depth = acorechip_config.memory_bus.extra_masters.dmas(i).increment_depth
      ))
      master_list = master_list :+ dma
      val dma_name: String = {
        if (i == 0) "AXI4LDMA"
        else s"AXI4LDMA_$i"
      }
      extra_memory_map = extra_memory_map :+ (MemoryRange(
        begin = acorechip_config.memory_bus.extra_slaves.dma_controllers(i).address,
        depth = 6,
        name = dma_name
      ))
      dma.clk_rst          := clk_rst
      dma.io.start_trigger := 0.U
      // One header file for all dmas is enough if they don't have any separating features
      if (gen_cheaders) genCHeaders(dma.memory_map, Paths.get(ch_target_dir, "/acore-dma.h").toString(), "dma", false)
    }
  }

  // Construct the final crossbar memory map
  val memory_map: Seq[MemoryRange] = default_memory_map ++ extra_memory_map

  // ================================== Connections between modules ====================================

  interconnect.clk_rst := clk_rst

  val rtcClockDiv = Module(new ClkDiv3)
  rtcClockDiv.io.clock_in := clock
  // For now, the RTC is just our system clock divided by 3
  int_ctrl.io.rtc := rtcClockDiv.io.clock_out

  // Connect interrupts
  core.zip(int_ctrl.io.ipis).foreach({ case (acb, irq) => acb.io.irq.sw := irq })
  core.zip(int_ctrl.io.tmrs).foreach({ case (acb, irq) => acb.io.irq.tmr := irq })
  core.zip(pli_ctrl.io.irqs).foreach({ case (acb, irq) => acb.io.irq.ext := irq })
  pli_ctrl.io.int_src(0) := { if (master_list.size > 0) master_list(0).io.done_trigger else 0.U }
  pli_ctrl.io.int_src(1) := uart.io.rx_fifo_not_empty
  pli_ctrl.io.int_src(2) := io.gpi(0)

  // Connect axi4l slaves to crossbar
  interconnect.master_ports(0) <> errorSlave.slave_port
  interconnect.master_ports(1) <> progmem.slave_port
  interconnect.master_ports(2) <> ram.slave_port
  interconnect.master_ports(3) <> gpio.slave_port
  interconnect.master_ports(4) <> uart.slave_port
  interconnect.master_ports(5) <> int_ctrl.slave_port
  interconnect.master_ports(6) <> pli_ctrl.slave_port
  interconnect.master_ports(7) <> sctrl.slave_port

  for ((module, i) <- master_list.zipWithIndex) {
    interconnect.master_ports(i + 8) <> module.slave_port
    module.clk_rst := clk_rst
  }

  // Connect clocks and resets
  errorSlave.clk_rst := clk_rst
  progmem.clk_rst    := clk_rst
  ram.clk_rst        := clk_rst
  gpio.clk_rst       := clk_rst
  uart.clk_rst       := clk_rst
  int_ctrl.clk_rst   := clk_rst
  pli_ctrl.clk_rst   := clk_rst
  sctrl.clk_rst      := clk_rst
  jtag_debug.clk_rst := clk_rst

  require(
    jtag_config.tdrs.find(_.name == "core_en").get.width >= acorechip_config.number_of_cores,
    "core_en TDR must have a control bit for each core"
  )

  jtag_debug.io.tdrio.in := DontCare

  // synchronize core_en to core clock
  val coreEnableSyncedToClock = AsyncResetSynchronizerShiftReg(
    in = jtag_debug.io.tdrio.out(jtag_config.tdrs.find(_.name == "core_en").get.ir),
    sync = 3,
    init = 0.U,
    name = Option("cdc_reg")
  )

  for (i <- 0 until acorechip_config.number_of_cores) {
    core(i).io.core_en := coreEnableSyncedToClock(i) || sctrl.out_en(i)

    // TODO: add support for interrupts
    core(i).io.irq.tmr := false.B
    core(i).io.irq.ext := false.B
    core(i).io.irq.sw  := false.B
  }

  val dmemConv = Seq.tabulate(acorechip_config.number_of_cores) { i =>
    Module(new OBItoAXI4L(
      acorechip_config.core_config.addr_width,
      acorechip_config.core_config.data_width,
      core(i).dMemObiConifg,
      4,
      with_assertions = false
    ))
  }

  for (i <- 0 until acorechip_config.number_of_cores) {
    dmemConv(i).io.obi <> core(i).io.dmem
  }

  // Connect axi4l masters to crossbar
  jtag_debug.axi4l <> interconnect.slave_ports(0)

  for (i <- 0 until acorechip_config.number_of_cores) {
    dmemConv(i).io.axi4l <> interconnect.slave_ports(i + 1)
  }

  if (acorechip_config.icache) {
    val icacheConfig = ICacheConfig(
      fetch_addr_width = 32,
      fetch_data_width = 32,
      refill_data_width = 32,
      nb_ways = 4,
      cache_size = 512,
      cache_line = 4,
      data_memory_type = "sram",
      tag_memory_type = "reg"
    )
    val icache = Seq.tabulate(acorechip_config.number_of_cores) { i =>
      Module(new ICache(icacheConfig))
    }
    for (i <- 0 until acorechip_config.number_of_cores) {
      icache(i).io.fetch <> core(i).io.ifetch
      icache(i).io.refill <> interconnect.slave_ports(i + 1 + acorechip_config.number_of_cores)
    }
  } else {
    val ifetchConv = Seq.tabulate(acorechip_config.number_of_cores) { i =>
      Module(new OBItoAXI4L(
        acorechip_config.core_config.addr_width,
        acorechip_config.core_config.data_width,
        core(i).iFetchObiConifg,
        4,
        with_assertions = false
      ))
    }
    for (i <- 0 until acorechip_config.number_of_cores) {
      ifetchConv(i).io.obi <> core(i).io.ifetch
      ifetchConv(i).io.axi4l <> interconnect.slave_ports(i + 1 + acorechip_config.number_of_cores)
    }
  }

  for ((module, i) <- master_list.zipWithIndex) {
    interconnect.slave_ports(
      i + acorechip_config.number_of_cores + 1 + acorechip_config.number_of_cores
    ) <> module.io.axi4l
    module.clk_rst := clk_rst
  }

  // ================================= Connections to external world ===================================

  // gpio
  io.gpo         := gpio.io.out_vec
  gpio.io.in_vec := io.gpi

  // uart
  io.uart.tx := uart.io.tx
  uart.io.rx := io.uart.rx

  // fault goes high if any core fault signal is high
  io.core_fault := core.map(_.io.core_fault).reduce(_ | _)

  // TODO: Take debug instruction from other cores
  if (acorechip_config.core_config.debug) {
    io.debug.get.instruction_text := core(0).io.debug.get.instruction_text
  }

  // JTAG TAP
  io.jtag <> jtag_debug.io.tapio

  if (gen_cheaders) {
    genCHeaders(memory_map, Paths.get(ch_target_dir, "/a-core.h").toString(), "a_core", false)
    genCHeaders(gpio.memory_map, Paths.get(ch_target_dir, "/acore-gpio.h").toString(), "gpio", false)
    genCHeaders(uart.memory_map, Paths.get(ch_target_dir, "/acore-uart.h").toString(), "uart", false)
    genCHeaders(int_ctrl.memory_map, Paths.get(ch_target_dir, "/acore-tmr-irq.h").toString(), "tmr_irq", false)
    genCHeaders(pli_ctrl.memory_map, Paths.get(ch_target_dir, "/acore-plic.h").toString(), "plic", false)
  }

}

/** This gives you verilog */
object ACoreChip extends App with genericblocks.util.OptionParser {

  // Parse command-line arguments
  val default_opts: Map[String, String] = Map(
    "-acorechip_config"    -> "ci/acorechip-default.yml",
    "-jtag_config"         -> "ci/jtag-default.yml",
    "-cheaders_target_dir" -> "include",
    "-gen_cheaders"        -> "false"
  )

  val help = Seq(
    ("-acorechip_config", "String", "ACoreChip configuration YAML file. Default \"ci/acorechip-default.yml\"."),
    ("-jtag_config", "String", "JTAG configuration YAML file path. Default \"ci/jtag-config.yml\"."),
    ("-cheaders_target_dir", "String", "Path where to save generated include files. Default \"include\""),
    ("-gen_cheaders", "Boolean", "Generate C Headers for compatible modules (e.g. AXI4LSlave's). Default \"false\".")
  )

  val (options, arguments) = getopts(default_opts, args.toList, help)
  printopts(options, arguments)

  val acorechip_config_file             = options("-acorechip_config")
  val acorechip_config: ACoreChipConfig = ACoreChipConfig.loadFromFile(acorechip_config_file)

  // val isa_string = options("-isa_string")
  // if (isa_string != "") {
  //   core_config.isa_string = ACoreConfig.parseExtensionSet(isa_string)
  // }

  acorechip_config.validate()

  println("\nLoaded chip config:\n" + acorechip_config)

  // Parse JTAG configuration from a YAML file
  val jtag_config_file                = options("-jtag_config")
  var jtag_config: Option[JtagConfig] = None

  JtagConfig.loadFromFile(jtag_config_file) match {
    case Left(config) => jtag_config = Some(config)
    case Right(err) => {
      System.err.println(s"\nCould not load JTAG configuration from file:\n${err.msg}")
      System.err.println("Run your JTAG configuration YAML through jtag-config-lint for more comprehensive checks!")
      System.err.println("TODO: link to jtag-config-lint repository")
      throw new IllegalArgumentException();
    }
  }

  val annos = Seq(ChiselGeneratorAnnotation(() =>
    new ACoreChip(
      acorechip_config = acorechip_config,
      jtag_config = jtag_config.get,
      gen_cheaders = options("-gen_cheaders").toBoolean,
      cheaders_target_dir = Option(options("-cheaders_target_dir"))
    )
  ))

  (new ChiselStage).execute(arguments.toArray, annos)
}
