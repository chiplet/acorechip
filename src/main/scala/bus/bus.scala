// SPDX-License-Identifier: Apache-2.0

package bus

import chisel3._
import chisel3.util._
import chisel3.experimental._
import a_core_common._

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
  require(begin <= end, "Invalid range: [0x%08x, 0x%08x]".format(begin, end))

  override def toString : String = s"MemoryRange [0x%08x, 0x%08x] $mode".format(begin, end)
}
/** Companion object for [[MemoryRange]] with additional constructor functions */
object MemoryRange {
  /** Define convenience methods for [[String]] type */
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
    if (depth < 0) {
      throw new IllegalArgumentException(s"Memory depth must not be negative")
    }
    val begin_int = begin.toBigInt
    val end_int = begin_int + BigInt(scala.math.pow(2, depth).toInt) - 1
    new MemoryRange(begin_int, end_int, mode)
  }
}

