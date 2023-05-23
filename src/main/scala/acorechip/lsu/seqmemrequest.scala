// SPDX-License-Identifier: Apache-2.0

// Initially written by Aleksi Korsman (aleksi.korsman@aalto.fi), 2023-03-21

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import amba.common._
import a_core_common._


/**
  * Generates sequential memory requests for a cache address 
  * and outputs the read data and the cache index (for multi-word cache lines).
  * Does not support burst, i.e. a new request is generated only 
  * after the previous one finishes. Supports slow memories.
  * Note: works only if config.cache_line_depth is at least 2.
  *
  * @param config
  */
class SeqMemRequest(config: ACoreConfig) extends Module {
  val io = IO(new Bundle {
    /** Cache address for the memory request */
    val cache_addr  = Input(UInt((config.addr_width-config.dCache.line_depth+1).W))
    /** Start memory request */
    val start       = Input(Bool())
    /** Grant from memory */
    val gnt         = Input(Bool())
    /** Read data coming from memory */
    val rdata       = Flipped(ValidIO(UInt(config.data_width.W)))
    /** Request for memory */
    val req         = Output(Bool())
    /** Read enable */
    val ren         = Output(Bool())
    /** Address for memory request */
    val addr        = Output(UInt(config.addr_width.W))
    /** Cache write enable */
    val cache_wen   = Output(Bool())
    /** Cache write data */
    val cache_wdata = Output(UInt(config.data_width.W))
    /** Cache write index (selects the word inside a cache line) */
    val cache_widx  = Output(UInt(log2Ceil(config.dCache.line_depth).W))
    /** Busy signal */
    val busy        = Output(Bool())
  })

  /** Counter to select which word is written to inside a cache line. 
   * The MSB is used to indicate that all words have been written to.
  */
  val lineCountReg = RegInit(0.U((log2Ceil(config.dCache.line_depth) + 1).W))
  val lineCountNext = lineCountReg + 1.U

  val finish = lineCountNext(log2Ceil(config.dCache.line_depth)) === 1.U

  val startedReg = RegInit(false.B)
  startedReg := Mux(finish && io.rdata.valid, io.start, startedReg || io.start)

  val busy = !(finish && io.rdata.valid) && startedReg
  io.busy := busy

  val cacheAddrReg = RegEnable(io.cache_addr, io.start && !busy)

  val granted = RegNext(io.gnt)

  val readReq = (!finish && io.rdata.valid) || (startedReg && !granted && !finish)
  io.req := readReq
  io.ren := readReq

  val wordSelect = Mux(io.rdata.valid, lineCountNext.tail(1), lineCountReg.tail(1))

  io.addr := Cat(cacheAddrReg, wordSelect, 0.U(2.W))
  io.cache_wen := io.rdata.valid
  io.cache_wdata := io.rdata.bits
  io.cache_widx := lineCountReg.tail(1)

  when (finish && io.rdata.valid) {
    lineCountReg := 0.U
  } .elsewhen(io.rdata.valid && startedReg) {
    lineCountReg := lineCountNext
  } .otherwise {
    lineCountReg := lineCountReg
  }

}
