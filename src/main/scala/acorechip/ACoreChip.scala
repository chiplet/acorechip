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
  // make bulk connections first
  ram.bus_io.bulk <> core.bus_io
  gpio.bus_io.bulk <> core.bus_io

  /** Define new convenience methods for [[String]] type */
  implicit class StringHelpers(str: String) {
    /** Convert number from chisel string representation to BigInt */
    def toBigInt = {
      val (base, num) = str.splitAt(1)
      val radix = base match {
        case "x" | "h" => 16
        case "d" => 10
        case "o" => 8
        case "b" => 2
        case _ => throw new IllegalArgumentException(s"""Could not parse number from string "$str", invalid base '$base'""")
      }
      BigInt(num.filterNot(_ == '_'), radix)
    }
  }

  /** Enumeration of memory access modes
    *
    * R  - read only
    * W  - write only
    * RW - read/write
    */
  object MemoryMode extends Enumeration {
    type MemoryMode = Value
    val R  = Value
    val W  = Value
    val RW = Value
  }

  /** Type for representing memory ranges for memory mapped IO
    *
    * @param begin First address of the memory range as [[BigInt]]
    * @param end address of the memory range as [[BigInt]]
    * @param mode Access mode of the memory region as indicated by [[MemoryMode]]
    */
  class MemoryRange(val begin: BigInt, val end: BigInt, val mode: MemoryMode.MemoryMode) {
    // assert valid address range bounds
    if (end < begin) {
      throw new IllegalArgumentException(s"Invalid range: [$begin, $end].")
    }

    override def toString : String = s"MemoryRange [0x%08x, 0x%08x] $mode".format(begin, end)
  }
  /** Companion object for [[MemoryRange]] with additional constructor functions */
  object MemoryRange {

    /** Used to construct [[MemoryRange]] without the `new` keyword */
    def apply(begin: BigInt, end: BigInt, mode: MemoryMode.MemoryMode) = {
      new MemoryRange(begin, end, mode)
    }

    /** Alternative constructor for [[MemoryRange]]
      *
      * @param begin First address of the memory range in Chisel string format
      * @param end Last address of the memory range in Chisel string format
      * @param mode Access mode of the memory region as indicated by [[MemoryMode]]
      */
    def apply(begin: String, end: String, mode: MemoryMode.MemoryMode) = {
      new MemoryRange(begin.toBigInt, end.toBigInt, mode)
    }

    /** Alternative constructor for [[MemoryRange]]
      *
      * @param begin First address of the memory range in Chisel string format
      * @param depth Depth of the memory range starting at `begin`
      * @param mode Access mode of the memory region as indicated by [[MemoryMode]]
      */
    def apply(begin: String, depth: Int, mode: MemoryMode.MemoryMode) = {
      // assert valid depth
      if (depth < 1) {
        throw new IllegalArgumentException(s"Memory depth must be greater than zero bits")
      }
      val begin_int = begin.toBigInt
      val end_int = begin_int + BigInt(scala.math.pow(2, depth).toInt)
      new MemoryRange(begin_int, end_int, mode)
    }
  }

  // map from bus device objects to their corresponding address range definitions
  val mem_map = Map (
    ram   -> MemoryRange(begin="h2000_0000", depth=progmem_depth_bits, mode=MemoryMode.RW),
    gpio  -> MemoryRange(begin="h4000_0000", end="h4000_0000", mode=MemoryMode.RW),
  )

  // print memory map
  println("Memory map:")
  for ((module, range) <- mem_map) {
    println(s"$module : $range")
  }

  // TODO: generate bus decoder and read mux from memory map

  /** Generate bus decoder which drives device select signals */
  def bus_decoder(bus_host: BusIface, mem_map: Map[_ <: BusDevice, MemoryRange]) = {
    // assert that map is not empty
    if (mem_map.isEmpty) {
      throw new IllegalArgumentException("Memory map must not be empty")
    }
    for ((module, range) <- mem_map) {
      module.bus_io.sel := 0.U // disable device by default

      // enable on reads if memory range is read only or read/write
      if (range.mode == MemoryMode.R || range.mode == MemoryMode.RW) {
        when (bus_host.ren && range.begin.U <= bus_host.addr && bus_host.addr <= range.end.U) {
          module.bus_io.sel := 1.U
        }
      }

      // enable on writes if memory range is write only or read/write
      if (range.mode == MemoryMode.W || range.mode == MemoryMode.RW) {
        when (bus_host.wen && range.begin.U <= bus_host.addr && bus_host.addr <= range.end.U) {
          module.bus_io.sel := 1.U
        }
      }
    }
  }

  /** Generate read mux from memory map */
  def bus_read_mux(bus_host: BusIface, mem_map: Map[_ <: BusDevice, MemoryRange]) : UInt = {
    // assert that map is not empty
    if (mem_map.isEmpty) {
      throw new IllegalArgumentException("Memory map must not be empty")
    }
    val read_mux_out = WireDefault(0.U)
    for ((module, range) <- mem_map) {
      when (range.begin.U <= bus_host.addr && bus_host.addr <= range.end.U) {
        read_mux_out := module.bus_io.bulk.rdata
      }
    }
    read_mux_out
  }

  // override rdata connections
  // val ram_rdata = ram.bus_io.bulk.rdata
  // val gpio_rdata = gpio.bus_io.bulk.rdata
  // val rdata = ram_rdata | gpio_rdata

  bus_decoder(core.bus_io, mem_map)
  core.bus_io.rdata := bus_read_mux(core.bus_io, mem_map)
  // core.bus_io.rdata := ram.bus_io.bulk.rdata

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
