// SPDX-License-Identifier: Apache-2.0

// Chisel module ACoreChip
// Inititally written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2021-05-27

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.stage.{ChiselStage, ChiselGeneratorAnnotation}
import dsptools.{DspTester, DspTesterOptionsManager, DspTesterOptions}
import a_core_common._
import acorebase._
import bus._
import progmem._
import ram._
import gpio._
import jtag._
import jtag.config._

/** IO definitions for ACoreChip */
class ACoreChipIO(progmem_depth_bits: Int = 16) extends Bundle {
  // TODO: Replace with JTAG based programming interface
  //val programming_iface = new ProgIface(depth_bits=progmem_depth_bits)
  //val prog_write_en = Input(Bool())

  //Jtag IOs
  val tapRST = Input(Bool())
  val TCK = Input(Bool())
  val TMS = Input(Bool())
  val TDI = Input(Bool())
  val TDO = Output(new Tristate())

  val core_fault = Output(Bool())

  // GPIO
  val gpo = Output(UInt(2.W))

  override def cloneType = (new ACoreChipIO(progmem_depth_bits=progmem_depth_bits)).asInstanceOf[this.type]
}

// TODO: Should this reuse ACoreBase DebugIO instead?
class DebugIO extends Bundle {
  val instruction_text = Output(Bits(48.W))
}

/** Module definition for ACoreChip */
class ACoreChip(
  XLEN: Int = 32,
  progmem_depth_bits: Int = 16,
  debug: Boolean = false,
  jtag_config: JtagConfig
) extends MultiIOModule {

  val io = IO(new ACoreChipIO)
  val debug_io = if (debug) Some(IO(new DebugIO)) else None

  //=========================================== Submodules =============================================
  
  val jtag = Module(new JTAG(config=jtag_config)) 
  val core = Module(new ACoreBase(debug=debug, enable_rvfi=false))

  val progmem = Module(new ProgMem(depth_bits=progmem_depth_bits))
  // TODO: the start address should probably be provided using mem_map instead
  val ram = Module(new RAM(XLEN=XLEN, ram_start="h2000_0000", ram_depth=14))
  val gpo = Module( GPO(XLEN=XLEN, begin="h4000_0000", bits=2))
  // val gpi = Module( GPI(XLEN=XLEN, begin="h6000_0000", bits=2))

  //================================== Connections between modules ==================================== 
  // make bulk connections first
  ram.bus_io.bulk <> core.bus_io
  gpo.bus_io.bulk <> core.bus_io
  // gpi.bus_io.bulk <> core.bus_io

  // map from bus device objects to their corresponding address range definitions
  val mem_map = Map (
    ram   -> MemoryRange(begin="h2000_0000", depth=progmem_depth_bits, mode=MemoryMode.RW),
    gpo  -> MemoryRange(begin=gpo.begin, end=gpo.end, mode=MemoryMode.RW),
    // gpi  -> MemoryRange(begin=gpi.begin, end=gpi.end, mode=MemoryMode.RW),
  )

  // sanity check
  disallow_overlapping_regions(mem_map)

  // print memory map
  println("Memory map:")
  for ((module, range) <- mem_map) {
    println(s"$module : $range")
  }
  // generate bus decoder and read multiplexer based on memory map
  bus_decoder(core.bus_io, mem_map) // connect memory peripheral device select lines
  core.bus_io.rdata := bus_read_mux(core.bus_io, mem_map)

  
  // TODO: move to a_core_common
  def synchronize(s: UInt) = {
    val first = RegNext(s)
    RegNext(first)
  }
  // Double-flop synchronizers or clock domain crossing
  // Using the suffix `_cdc_reg` as a search term for timing constraints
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
  core.io.progmem_data := progmem.io.mem_data_out
  progmem.io.mem_data_addr := core.io.progmem_addr


  //================================= Connections to external world =================================== 

  io.gpo := gpo.io.out
  // gpi.io.in := gpo.io.out  // loop GPO output back via GPI

  io.core_fault := core.io.core_fault
  if (debug) {
    debug_io.get.instruction_text := core.debug_io.get.instruction_text
  }

  //jtag
  jtag.io.tapRST 	<> io.tapRST
  jtag.io.TCK		<> io.TCK
  jtag.io.TMS		<> io.TMS
  jtag.io.TDI		<> io.TDI
  jtag.io.TDO		<> io.TDO

  //TODO: Figure out what is not connected
  jtag.tdrio.in := DontCare
  if (jtag_config.debug.getOrElse(false)) {
    jtag.debug.get.idcode.get := DontCare
  }
}

/** This gives you verilog */
object ACoreChip extends App with OptionParser {
  // Parse command-line arguments
  val (options, arguments) = getopts(default_opts, args.toList)
  printopts(options, arguments)

  // parse options isa_string from isa string and update ACoreOptions state
  val isa_string = options("isa_string")
  if (!ACoreOptions.from(isa_string)) {
    println("Error: Could not parse A-Core options from \"-isa_string "+isa_string+"\"")
    sys.exit(-1)
  }
  println(ACoreOptions)

  // Parse JTAG configuration from a YAML file
  val config_file = options("config_file")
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
      progmem_depth_bits=options("progmem_depth_bits").toInt,
      jtag_config=jtag_config.get,
      debug=options("debug").toBoolean,
  )))
  (new ChiselStage).execute(arguments.toArray, annos)
}

/** Module-specific command-line option parser */
trait OptionParser {
  // Module specific command-line option flags
  val available_opts: List[String] = List(
      "-isa_string",
      "-progmem_depth_bits",
      "-config_file",
      "-debug",
  )

  // Default values for the command-line options
  val default_opts : Map[String, String] = Map(
    "isa_string"->"rv32i",
    "progmem_depth_bits"->"16",
    "config_file"->"jtag-config.yml",
    "debug"->"false",
  )

  /** Recursively parse option flags from command line args
   * @param options Map of command line option names to their respective values.
   * @param arguments List of arguments to parse.
   * @return a tuple whose first element is the map of parsed options to their values 
   *         and the second element is the list of arguments that don't take any values.
   */
  def getopts(options: Map[String, String], arguments: List[String]) : (Map[String, String], List[String]) = {
    val usage = s"""
      |Usage: ${this.getClass.getName.replace("$","")} [-<option> <argument>]
      |
      | Options
      |     -debug              [Boolean] : Generate debug nets. Default "false"
      |     -isa_string         [String]  : RISC-V ISA string. Default "rv32i"
      |     -progmem_depth_bits [Int]     : Program memory address bus depth in bits. Default "16"
      |     -config_file        [String]  : Generator YAML configuration file name. Default "jtag-config.yml".
      |     -h                            : Show this help message.
      """.stripMargin

    // Parse next elements in argument list
    arguments match {
      case "-h" :: tail => {
        println(usage)
        sys.exit
      }
      case option :: value :: tail if available_opts contains option => {
        val (newopts, newargs) = getopts(
            options ++ Map(option.replace("-","") -> value), tail
        )
        (newopts, newargs)
      }
      case argument :: tail => {
        val (newopts, newargs) = getopts(options, tail)
        (newopts, argument.toString +: newargs)
      }
      case Nil => (options, arguments)
    }
  }

  /** Print parsed options and arguments to stdout */
  def printopts(options: Map[String, String], arguments: List[String]) = {
      println("Command line options:")
      for ((k,v) <- options) {
        println(s"  $k = $v")
      }
      println("Command line arguments:")
      for (arg <- arguments) {
        println(s"  $arg")
      }
  }
}
