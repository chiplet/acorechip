// SPDX-License-Identifier: Apache-2.0

// Chisel module ACoreChip
// Inititally written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2021-05-27

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import dsptools.{DspTester, DspTesterOptionsManager, DspTesterOptions}
import a_core_common._
import acorebase._
import bus._
import progmem._
import ram._
import gpio._
import jtag._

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
  val core_en = Input(Bool())

  // GPIO
  val gpo = Output(UInt(24.W))
  val gpo1 = Output(UInt(8.W))

  override def cloneType = (new ACoreChipIO(progmem_depth_bits=progmem_depth_bits)).asInstanceOf[this.type]
}

// TODO: Should this reuse ACoreBase DebugIO instead?
class DebugIO extends Bundle {
  val instruction_text = Output(Bits(100.W))
}

/** Module definition for ACoreChip */
class ACoreChip(XLEN: Int = 32, progmem_depth_bits: Int = 16, debug: Boolean = false) extends MultiIOModule {
  val io = IO(new ACoreChipIO)
  val debug_io = if (debug) Some(IO(new DebugIO)) else None
  //=========================================== Submodules =============================================

  val jtag_config = jtagConfig(
    irLength = 8,
    idcode = idcodeConfig(1, 1, 1),
    registers=Seq(
      registerConfig("b00000001", 0, progmem_depth_bits, chainType.UpdateChain), 	// programming_iface.addr 
      registerConfig("b00000010", 0, 8, chainType.UpdateChain), 			// programming_iface.data 
      registerConfig("b00000011", 0, 1, chainType.UpdateChain),				// prog_write_en 
        ),
      debug = debug
  )

  val jtag = Module(new JTAG(config=jtag_config)) 

  //=========================================== Submodules =============================================
  val core = Module(new ACoreBase(debug=debug, enable_rvfi=false))
  core.io.core_en := io.core_en

  val progmem = Module(new ProgMem(depth_bits=progmem_depth_bits))
  // TODO: the start address should probably be provided using mem_map instead
  val ram = Module(new RAM(XLEN=XLEN, ram_start="h2000_0000", ram_depth=14))
  val gpo = Module( GPO(XLEN=XLEN, begin="h4000_0000", bits=24))
  val gpo1 = Module( GPO(XLEN=XLEN, begin="h5000_0000", bits=8))
  val gpi = Module( GPI(XLEN=XLEN, begin="h6000_0000", bits=24))

  //================================== Connections between modules ==================================== 
  // make bulk connections first
  ram.bus_io.bulk <> core.bus_io
  gpo.bus_io.bulk <> core.bus_io
  gpo1.bus_io.bulk <> core.bus_io
  gpi.bus_io.bulk <> core.bus_io
  gpi.io.in := gpo.io.out // just some default value

  // map from bus device objects to their corresponding address range definitions
  val mem_map = Map (
    ram   -> MemoryRange(begin="h2000_0000", depth=progmem_depth_bits, mode=MemoryMode.RW),
    gpo  -> MemoryRange(begin=gpo.begin, end=gpo.end, mode=MemoryMode.RW),
    gpo1  -> MemoryRange(begin=gpo1.begin, end=gpo1.end, mode=MemoryMode.RW),
    gpi  -> MemoryRange(begin=gpi.begin, end=gpi.end, mode=MemoryMode.RW),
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

  progmem.io.programming_iface.addr := jtag.tdrio.out(1)
  progmem.io.programming_iface.data := jtag.tdrio.out(2)
  progmem.io.prog_write_en := jtag.tdrio.out(3)

  //progmem
  core.io.progmem_data := progmem.io.mem_data_out
  progmem.io.mem_data_addr := core.io.progmem_addr


  //================================= Connections to external world =================================== 

  io.gpo := gpo.io.out
  io.gpo1 := gpo1.io.out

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
  jtag.tdrio.in 		:= DontCare
  if (debug) {
    jtag.debug.get.idcode.get 	:= DontCare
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

  chisel3.Driver.execute(arguments.toArray, () => new ACoreChip(
    XLEN=ACoreOptions.xlen,
    progmem_depth_bits=options("progmem_depth_bits").toInt,
    debug=options("debug").toBoolean,
  ))
}

/** Module-specific command-line option parser */
trait OptionParser {
  // Module specific command-line option flags
  val available_opts: List[String] = List(
      "-isa_string",
      "-progmem_depth_bits",
      "-debug",
  )

  // Default values for the command-line options
  val default_opts : Map[String, String] = Map(
    "isa_string"->"rv32i",
    "progmem_depth_bits"->"16",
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
