// SPDX-License Identifier: Apache-2.0
// System Controller

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.experimental.dataview._
import amba.axi4l._
import amba.common._
import chisel3.stage.{ChiselStage, ChiselGeneratorAnnotation}

class AXI4LSCTRL(
    val addr_width: Int = 32,
    val data_width: Int = 32
) extends RawModule with AXI4LSlaveLogic with AXI4LSlave {
  val out_en = IO(Output(UInt(data_width.W)))

  val core_en_reg = withClockAndReset(clk_rst.ACLK, ~clk_rst.ARESETn) {
    RegInit(0.U(data_width.W))
  }

  // Memory map for AXI4L slave register interface
  val memory_map = Map[Data, MemoryRange](
    core_en_reg -> MemoryRange(begin = "h0000_0000", end = "h0000_0003", mode = MemoryMode.RW, name = "core_enable")
  )

  buildAxi4LiteSlaveLogic()

  out_en := core_en_reg
}

class AXI4LSCTRLTestWrapper(addr_width: Int, data_width: Int)
    extends RawModule {

  val axi4lsctrl = Module(new AXI4LSCTRL(addr_width, data_width))

  val io = IO(new Bundle {
    val out_en = Output(UInt(data_width.W))
  })

  val axi4l_io = IO(new Bundle {
    val aclk    = Input(Clock())
    val aresetn = Input(Bool())
    val arready = Output(Bool())
    val arvalid = Input(Bool())
    val araddr  = Input(UInt(addr_width.W))
    val arprot  = Input(UInt(3.W))
    val rready  = Input(Bool())
    val rvalid  = Output(Bool())
    val rdata   = Output(UInt(data_width.W))
    val rresp   = Output(Response())
    val awready = Output(Bool())
    val awvalid = Input(Bool())
    val awaddr  = Input(UInt(addr_width.W))
    val awprot  = Input(UInt(3.W))
    val wready  = Output(Bool())
    val wvalid  = Input(Bool())
    val wdata   = Input(UInt(data_width.W))
    val wstrb   = Input(UInt((data_width / 8).W))
    val bready  = Input(Bool())
    val bvalid  = Output(Bool())
    val bresp   = Output(Response())
  })

  // Connect AXI4 signals
  axi4l_io.arready := axi4lsctrl.slave_port.AR.ready
  axi4l_io.rvalid  := axi4lsctrl.slave_port.R.valid
  axi4l_io.rdata   := axi4lsctrl.slave_port.R.bits.DATA
  axi4l_io.rresp   := axi4lsctrl.slave_port.R.bits.RESP
  axi4l_io.awready := axi4lsctrl.slave_port.AW.ready
  axi4l_io.wready  := axi4lsctrl.slave_port.W.ready
  axi4l_io.bvalid  := axi4lsctrl.slave_port.B.valid
  axi4l_io.bresp   := axi4lsctrl.slave_port.B.bits.RESP

  axi4lsctrl.clk_rst.ACLK            := axi4l_io.aclk
  axi4lsctrl.clk_rst.ARESETn         := axi4l_io.aresetn
  axi4lsctrl.slave_port.AR.valid     := axi4l_io.arvalid
  axi4lsctrl.slave_port.AR.bits.ADDR := axi4l_io.araddr
  axi4lsctrl.slave_port.AR.bits.PROT := axi4l_io.arprot
  axi4lsctrl.slave_port.R.ready      := axi4l_io.rready
  axi4lsctrl.slave_port.AW.valid     := axi4l_io.awvalid
  axi4lsctrl.slave_port.AW.bits.ADDR := axi4l_io.awaddr
  axi4lsctrl.slave_port.AW.bits.PROT := axi4l_io.awprot
  axi4lsctrl.slave_port.W.valid      := axi4l_io.wvalid
  axi4lsctrl.slave_port.W.bits.DATA  := axi4l_io.wdata
  axi4lsctrl.slave_port.W.bits.STRB  := axi4l_io.wstrb
  axi4lsctrl.slave_port.B.ready      := axi4l_io.bready

  io.out_en := axi4lsctrl.out_en
}

object AXI4LSCTRLTestWrapper extends App {
  val annos = Seq(ChiselGeneratorAnnotation(() => new AXI4LSCTRLTestWrapper(addr_width = 32, data_width = 32)))
  (new ChiselStage).execute(args, annos)
}
