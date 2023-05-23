// SPDX-License-Identifier: Apache-2.0

// Initially written by Aleksi Korsman (aleksi.korsman@aalto.fi), 2023-03-21
package acorechip

import chisel3._
import chisel3.util._
import a_core_common._

/* Outputs for Masking Unit */
case class MaskingOutputs(addr_width: Int, data_width: Int) extends Bundle {
  val core = new MemRequest(addr_width, data_width)
  val mem  = new MemRequest(addr_width, data_width)
  /** Read data */
  val rdata = UInt(data_width.W)
}

/** Inputs for Masking Unit */
case class MaskingInputs(addr_width: Int, data_width: Int) extends Bundle {
  /** Inputs coming from core side */
  val core  = new MemRequest(addr_width, data_width)
  /** Inputs coming from memory side */
  val mem   = new MemRequest(addr_width, data_width)
  /** Read data */
  val rdata = UInt(data_width.W)
}

/** Marking Unit IO */
case class MaskingIO(addr_width: Int, data_width: Int) extends Bundle {
  val in  = Input(MaskingInputs(addr_width, data_width))
  val out = Output(MaskingOutputs(addr_width, data_width))
}

/**
  * Masks reads and writes according to the operation width
  *
  * @param addr_width
  * @param data_width
  */
class MaskingUnit(addr_width: Int, data_width: Int) extends Module {

  val io = IO(MaskingIO(addr_width, data_width))

  val numLanes = data_width/8


  // Write requests. Generates the write mask and shifts write data.

  io.out.mem <> io.in.core

  when (io.in.core.op_width === MemOpWidth.BYTE) {
    for (i <- 0 until numLanes) {
      when (io.in.core.addr(log2Up(numLanes)-1, 0) === i.U) {
        io.out.mem.wdata := io.in.core.wdata(7,0) << i*8
        io.out.mem.wmask := 1.U << i
      }
    }

  } .elsewhen(io.in.core.op_width === MemOpWidth.HWORD) {
    for (i <- 0 until numLanes/2) {
      when (io.in.core.addr(log2Up(numLanes)-1,0) === (2*i).U) {
        io.out.mem.wdata := io.in.core.wdata(15,0) << i*2*8
        io.out.mem.wmask := "b11".U << i*2
      }
    }
  } .elsewhen(io.in.core.op_width === MemOpWidth.WORD) {
    io.out.mem.wdata := io.in.core.wdata
    io.out.mem.wmask := "b1111".U
  } .otherwise {
    // Other widths not supported
    io.out.mem.wdata := 0.U
    io.out.mem.wmask := 0.U
  }

  // Read requests. Sends forwards the data indicated by op width.

  io.out.core <> io.in.mem

  val rdata = WireDefault(0.U(data_width.W))

  when (io.in.mem.op_width === MemOpWidth.BYTE) {
    switch(io.in.mem.addr(1,0)) {
      is(0.U) { rdata := io.in.rdata(7,0) }
      is(1.U) { rdata := io.in.rdata(15,8) }
      is(2.U) { rdata := io.in.rdata(23,16) }
      is(3.U) { rdata := io.in.rdata(31,24) }
    }
    io.out.rdata := 
      Mux(
        io.in.mem.op_unsigned, 
        rdata, 
        rdata(7,0).asSInt.pad(data_width).asUInt
      )
    } .elsewhen(io.in.mem.op_width === MemOpWidth.HWORD) {
      switch(io.in.mem.addr(1,0)) {
        is(0.U) { rdata := io.in.rdata(15,0) }
        is(1.U) { rdata := DontCare }
        is(2.U) { rdata := io.in.rdata(31,16) }
        is(3.U) { rdata := DontCare }
      }
      io.out.rdata := 
        Mux(
          io.in.mem.op_unsigned, 
          rdata, 
          rdata(15,0).asSInt.pad(data_width).asUInt
        )
    } .elsewhen(io.in.mem.op_width === MemOpWidth.WORD) {
      rdata := io.in.rdata
      io.out.rdata := rdata
    } .otherwise {
      // Other widths not supported
      rdata := 0.U
      io.out.rdata := rdata
    }
}

