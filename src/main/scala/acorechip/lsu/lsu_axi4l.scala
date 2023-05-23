// SPDX-License-Identifier: Apache-2.0

// Initially written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2022-2-02-25
// Modified by Aleksi Korsman (aleksi.korsman@aalto.fi), 2023-03-21
package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import chisel3.stage.{ChiselStage, ChiselGeneratorAnnotation}
import a_core_common._
import amba.axi4l._
import scala.math.log

case class AXI4L_LSUPort(addr_width: Int, data_width: Int) extends Bundle with LSUPort {
  val lsu_port = Flipped(new AXI4LIO(addr_width, data_width))
}

case class AXI4L_LSUIO(config: ACoreConfig) extends Bundle with LSUPort {
  // AXI Clock and Reset
  val ACLK    = Input(Clock())
  // FIXME: AXI should have an async reset
  //        https://gitlab.com/a-core/a-core_chisel/amba/-/issues/1
  // val ARESETn = Input(AsyncReset())
  val ARESETn = Input(Bool())
  val lsu_port = AXI4L_LSUPort(config.addr_width, config.data_width).lsu_port
  val core = MemoryInterface(config.addr_width, config.data_width)
}

/** Load Store Unit that uses the AXI4-Lite protocol
  * @param addr_width AXI4-Lite address bus width.
  * @param data_width AXI4-Lite data bus width.
  * @param formal Include BlackBoxed verilog formal properties.
  */
class LSU_AXI4L(config: ACoreConfig, formal: Boolean = false) extends RawModule {
  val io = IO(new AXI4L_LSUIO(config))

  // AXI4-Lite interface
  dontTouch(io.lsu_port)

  withClockAndReset(io.ACLK, ~io.ARESETn) {

    val sub_rready = io.lsu_port.AR.ready && io.lsu_port.R.ready
    val sub_wready = io.lsu_port.AW.ready && io.lsu_port.W.ready
    val reset_done = RegNext(true.B, false.B) // stay at false for one cycle after reset

    val read_error = io.lsu_port.R.valid && (io.lsu_port.R.bits.RESP === Response.DECERR || io.lsu_port.R.bits.RESP === Response.SLVERR)
    val write_error = io.lsu_port.B.valid && (io.lsu_port.B.bits.RESP === Response.DECERR || io.lsu_port.B.bits.RESP === Response.SLVERR)

    val req  = io.core.req
    val ren  = io.core.info.ren
    val wen  = io.core.info.wen
    val addr = io.core.info.addr
    val wdata = io.core.info.wdata
    val wmask = io.core.info.wmask
    
    // Invalid access width (DWORD not yet supported)
    val inv_rd_width = Wire(Bool())
    val inv_wr_width = Reg(Bool())
    inv_rd_width := false.B
    inv_wr_width := false.B

    io.core.fault    := write_error || read_error
    io.core.wr_fault := write_error || inv_wr_width
    io.core.rd_fault := read_error || inv_rd_width
    io.core.gnt      := req && !io.core.fault && ((ren && sub_rready) || (wen && sub_wready))


    /* Default Values */
    io.core.rdata.bits := 0.U
    io.core.rdata.valid := false.B
    io.core.rd_misalig := false.B
    io.core.wr_misalig := false.B
    io.lsu_port.AR.valid := false.B
    io.lsu_port.AR.bits.ADDR := 0.U
    io.lsu_port.AR.bits.PROT := 0.U
    io.lsu_port.R.ready := true.B
    io.lsu_port.AW.valid := false.B
    io.lsu_port.AW.bits.ADDR := 0.U
    io.lsu_port.AW.bits.PROT := 0.U
    io.lsu_port.W.valid := false.B
    io.lsu_port.W.bits.DATA := 0.U(config.data_width.W)
    io.lsu_port.W.bits.STRB := 0.U
    io.lsu_port.B.ready := true.B

    when (reset_done && req && ren) {
      io.lsu_port.AR.bits.ADDR := Cat(addr(config.addr_width-1, 2), 0.U(2.W))
      io.lsu_port.AR.valid := true.B
    }

    when (reset_done && req && wen) {
      io.lsu_port.AW.valid := true.B
      io.lsu_port.AW.bits.ADDR := Cat(addr(config.addr_width-1, 2), 0.U(2.W))
      io.lsu_port.W.valid := true.B
      io.lsu_port.W.bits.DATA := wdata
      io.lsu_port.W.bits.STRB := wmask
    }

    when (io.lsu_port.R.valid) {
      io.core.rdata.valid := true.B
      io.core.rdata.bits := io.lsu_port.R.bits.DATA
    }

    /* BlackBoxed Verilog Formal Assertions */
    if (formal) {
      val formal_module = Module(new LSU_AXI4LFormal(config.addr_width, config.data_width))
      // Core Interface
      formal_module.io.req         := io.core.req
      formal_module.io.gnt         := io.core.gnt
      formal_module.io.ren         := io.core.info.ren
      formal_module.io.wen         := io.core.info.wen
      formal_module.io.op_width    := io.core.info.op_width.asUInt
      formal_module.io.op_unsigned := io.core.info.op_unsigned
      formal_module.io.addr        := io.core.info.addr
      formal_module.io.wdata       := io.core.info.wdata
      formal_module.io.wmask       := io.core.info.wmask
      //formal_module.io.rdata_ready := io.rdata.ready
      formal_module.io.rdata_valid := io.core.rdata.valid
      formal_module.io.rdata_bits  := io.core.rdata.bits
      formal_module.io.fault       := io.core.fault
      formal_module.io.rd_misalig  := io.core.rd_misalig
      formal_module.io.wr_misalig  := io.core.wr_misalig
      // AXI Clock and Reset
      formal_module.io.ACLK       := io.ACLK
      formal_module.io.ARESETn    := io.ARESETn
      // Read Address Channel
      formal_module.io.ARREADY    := io.lsu_port.AR.ready
      formal_module.io.ARVALID    := io.lsu_port.AR.valid
      formal_module.io.ARADDR     := io.lsu_port.AR.bits.ADDR
      formal_module.io.ARPROT     := io.lsu_port.AR.bits.PROT
      // Read Data Channel
      formal_module.io.RREADY     := io.lsu_port.R.ready
      formal_module.io.RVALID     := io.lsu_port.R.valid
      formal_module.io.RDATA      := io.lsu_port.R.bits.DATA
      formal_module.io.RRESP      := io.lsu_port.R.bits.RESP.asUInt
      // Write Address Channel
      formal_module.io.AWREADY    := io.lsu_port.AW.ready
      formal_module.io.AWVALID    := io.lsu_port.AW.valid
      formal_module.io.AWADDR     := io.lsu_port.AW.bits.ADDR
      formal_module.io.AWPROT     := io.lsu_port.AW.bits.PROT
      // Write Data Channel
      formal_module.io.WREADY     := io.lsu_port.W.ready
      formal_module.io.WVALID     := io.lsu_port.W.valid
      formal_module.io.WDATA      := io.lsu_port.W.bits.DATA
      formal_module.io.WSTRB      := io.lsu_port.W.bits.STRB
      // Write Response Channel
      formal_module.io.BREADY     := io.lsu_port.B.ready
      formal_module.io.BVALID     := io.lsu_port.B.valid
      formal_module.io.BRESP      := io.lsu_port.B.bits.RESP.asUInt
    }

    def log2(x: Int): Int = {
      (log(x)/log(2)).toInt
    }
  }
}

/* AXI4-Lite Manager Formal Properties */
class LSU_AXI4LFormal(addr_width: Int, data_width: Int) extends BlackBox(
  Map("ADDR_WIDTH" -> addr_width, "DATA_WIDTH" -> data_width)
) with HasBlackBoxResource {
  val io = IO(new Bundle {
    // Core Interface
    val req         = Input(Bool())
    val gnt         = Input(Bool())
    val ren         = Input(Bool())
    val wen         = Input(Bool())
    val op_width    = Input(UInt(2.W)) 
    val op_unsigned = Input(Bool())
    val addr        = Input(UInt(addr_width.W))
    val wdata       = Input(UInt(data_width.W))
    val wmask       = Input(UInt((data_width/8).W))
    val rdata_ready = Input(Bool())
    val rdata_valid = Input(Bool())
    val rdata_bits  = Input(UInt(data_width.W))
    val fault       = Input(Bool())
    val rd_misalig  = Input(Bool())
    val wr_misalig  = Input(Bool())

    // last request
    val last_ren         = Input(Bool())
    val last_wen         = Input(Bool())
    val last_op_width    = Input(UInt(2.W)) 
    val last_op_unsigned = Input(Bool())
    val last_addr        = Input(UInt(addr_width.W))
    val last_wdata       = Input(UInt(data_width.W))

    // Clock and Reset
    val ACLK      = Input(Clock())
    val ARESETn   = Input(Bool())
    // Read Address Channel
    val ARREADY   = Input(Bool())
    val ARVALID   = Input(Bool())
    val ARADDR    = Input(UInt(addr_width.W))
    val ARPROT    = Input(UInt(3.W))
    // Read Data Channel
    val RREADY    = Input(Bool())
    val RVALID    = Input(Bool())
    val RDATA     = Input(UInt(data_width.W))
    val RRESP     = Input(UInt(2.W))
    // Write Address Channel
    val AWREADY   = Input(Bool())
    val AWVALID   = Input(Bool())
    val AWADDR    = Input(UInt(addr_width.W))
    val AWPROT    = Input(UInt(3.W))
    // Write Data Channel
    val WREADY    = Input(Bool())
    val WVALID    = Input(Bool())
    val WDATA     = Input(UInt(data_width.W))
    val WSTRB     = Input(UInt((data_width/8).W))
    // Write Response Channel
    val BREADY    = Input(Bool())
    val BVALID    = Input(Bool())
    val BRESP     = Input(UInt(2.W))
  })
  addResource("/LSU_AXI4LFormal.v")
}

/** This gives you verilog */
object LSU_AXI4L extends App with OptionParser {
  val defaultOpts: Map[String, String] = Map(
    "-addr_width"->"32",
    "-data_width"->"32",
    "-formal"->"false",
  )
  val help = Seq(
    ("-addr_width", "Int", "AXI4-Lite address bus width."),
    ("-data_width", "Int", "AXI4-Lite data bus width."),
    ("-formal", "Boolean", "Include formal assertions in generated verilog."),
  )
  // Parse command-line arguments
  val (options, arguments) = getopts(defaultOpts, args.toList, help)
  printopts(options, arguments)

  val addr_width = options("-addr_width").toInt
  val data_width = options("-data_width").toInt
  val formal = options("-formal").toBoolean
  val config = ACoreConfig.default
  config.addr_width = addr_width
  config.data_width = data_width
  val annos = Seq(ChiselGeneratorAnnotation(() => new LSU_AXI4L(config, formal)))

  (new ChiselStage).execute(arguments.toArray, annos)
}

