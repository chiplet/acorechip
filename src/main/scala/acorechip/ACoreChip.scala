// Chisel module ACoreChip
// Inititally written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2021-05-27

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import dsptools.{DspTester, DspTesterOptionsManager, DspTesterOptions}
import a_core_common._
import a_core_base_chisel._
import ram._
import gpio._

/** IO definitions for ACoreChip */
class ACoreChipIO(progmem_depth_bits: Int = 16) extends Bundle {
  // TODO: Replace with JTAG based programming interface
  val programming_iface = new ProgIface(depth_bits=progmem_depth_bits)
  val prog_write_en = Input(Bool())

  val core_fault = Output(Bool())
  val core_en = Input(Bool())

  // GPIO
  val gpio = Output(UInt(8.W))

  override def cloneType = (new ACoreChipIO(progmem_depth_bits=progmem_depth_bits)).asInstanceOf[this.type]
}

// TODO: Should this reuse a_core_base_chisel DebugIO instead?
class DebugIO extends Bundle {
  val instruction_text = Output(Bits(48.W))
}

/** Module definition for ACoreChip */
class ACoreChip(XLEN: Int = 32, progmem_depth_bits: Int = 16, debug: Boolean = false) extends MultiIOModule {
  val io = IO(new ACoreChipIO)
  val debug_io = if (debug) Some(IO(new DebugIO)) else None

  //=========================================== Submodules =============================================
  val core = Module(new a_core_base_chisel(progmem_depth_bits=16, debug=debug, enable_rvfi=false))
  core.io.programming_iface <> io.programming_iface
  core.io.prog_write_en := io.prog_write_en
  core.io.core_en := io.core_en

  val ram = Module(new RAM(XLEN=XLEN, ram_start="h2000_0000", ram_depth=14))
  val gpio = Module(new GPIO(XLEN=XLEN))

  //================================== Connections between modules ==================================== 
  // FIXME: figure out how to do multiple bulk connections
  // ram.bus_io.bulk <> core.bus_io
  // gpio.bus_io.bulk <> core.bus_io
  ram.bus_io.bulk.addr := core.bus_io.addr
  ram.bus_io.bulk.wdata := core.bus_io.wdata
  ram.bus_io.bulk.ren := core.bus_io.ren
  ram.bus_io.bulk.wen := core.bus_io.wen
  ram.bus_io.bulk.op_width := core.bus_io.op_width

  gpio.bus_io.bulk.addr := core.bus_io.addr
  gpio.bus_io.bulk.wdata := core.bus_io.wdata
  gpio.bus_io.bulk.ren := core.bus_io.ren
  gpio.bus_io.bulk.wen := core.bus_io.wen
  gpio.bus_io.bulk.op_width := core.bus_io.op_width

  val ram_rdata = ram.bus_io.bulk.rdata
  val gpio_rdata = gpio.bus_io.bulk.rdata
  val rdata = ram_rdata | gpio_rdata
  core.bus_io.rdata := rdata

  // FIXME: these should not be asserted at the same time!
  ram.bus_io.sel := true.B // TODO: connect to bus decoder
  gpio.bus_io.sel := true.B // TODO: connect to bus decoder

  //================================= Connections to external world =================================== 

  io.gpio := gpio.io.out

  io.core_fault := core.io.core_fault
  if (debug) {
    debug_io.get.instruction_text := core.debug_io.get.instruction_text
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
