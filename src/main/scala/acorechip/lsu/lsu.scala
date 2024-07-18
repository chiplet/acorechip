// SPDX-License-Identifier: Apache-2.0

// Initially written by Aleksi Korsman (aleksi.korsman@aalto.fi), 2023-03-21
package acorechip

import chisel3._
import chisel3.util._
import a_core_common._
import amba.axi4l._
import amba.common._
import BusType._

case class LSUIO(config: ACoreConfig) extends Bundle with LSUPort {
  val lsu_port = config.bus_type match {
    case BusType.AXI4L => 
      AXI4L_LSUPort(config.addr_width, config.data_width).lsu_port
    case BusType.WishboneB4 =>
      ???
    case _ =>
      ???
  }
  val core = MemoryInterface(config.addr_width, config.data_width)
}

class LSU (memory_map: Map[MemoryRange, _], config: ACoreConfig) extends Module {

  val io = IO(LSUIO(config))

  val masking_unit = Module(new MaskingUnit(config.addr_width, config.data_width))

  val lsu = config.bus_type match {
    case BusType.AXI4L =>
      Module(new LSU_AXI4L(config))
    case BusType.WishboneB4 =>
      ???
    case _ =>
      ???
  }

  lsu.io.core.info.op_width    := MemOpWidth.WORD
  lsu.io.core.info.op_unsigned := false.B

  // Misalign checks. Done for requests coming from core side.
  val rd_misalig = WireDefault(false.B)
  val wr_misalig = WireDefault(false.B)

  when (io.core.info.op_width === MemOpWidth.HWORD 
        && io.core.info.addr(0) === 1.U) {
    rd_misalig := io.core.info.ren
    wr_misalig := io.core.info.wen
  } .elsewhen(io.core.info.op_width.isOneOf(Seq(MemOpWidth.WORD, MemOpWidth.DWORD)) 
              && io.core.info.addr(1,0) =/= 0.U) {
    rd_misalig := io.core.info.ren
    wr_misalig := io.core.info.wen
  }

  io.core.rd_misalig := rd_misalig
  io.core.wr_misalig := wr_misalig

  /** Register that holds previous mem request info */
  val last_info = RegEnable(next=io.core.info, enable=io.core.gnt)
  masking_unit.io.in.mem <> last_info

  if (config.dCache.option == CacheOption.NONE) {
    lsu.io.core.info.wen         := io.core.info.wen
    lsu.io.core.info.ren         := io.core.info.ren
    lsu.io.core.info.addr        := io.core.info.addr
    lsu.io.core.info.wdata       := masking_unit.io.out.mem.wdata
    lsu.io.core.info.wmask       := masking_unit.io.out.mem.wmask

    io.core.gnt         := lsu.io.core.gnt
    io.core.wr_fault    := lsu.io.core.wr_fault
    io.core.rd_fault    := lsu.io.core.rd_fault
    io.core.fault       := lsu.io.core.fault
    io.core.rdata.valid := lsu.io.core.rdata.valid

    // Stop request if it was misaligned
    lsu.io.core.req  := (io.core.req && !(rd_misalig || wr_misalig))
    lsu.io.core.atomic_req := false.B

    masking_unit.io.in.rdata := lsu.io.core.rdata.bits

  } else if (config.dCache.option == CacheOption.ALWAYS_ON) {
    val cache = Module(new DataCache(memory_map, config))

    cache.io.mem.mem_if <> lsu.io.core

    io.core.gnt         := cache.io.core.mem_if.gnt
    io.core.wr_fault    := cache.io.core.mem_if.wr_fault
    io.core.rd_fault    := cache.io.core.mem_if.rd_fault
    io.core.fault       := cache.io.core.mem_if.fault
    io.core.rdata.valid := cache.io.core.mem_if.rdata.valid

    cache.io.core.mem_if.req := (io.core.req && !(rd_misalig || wr_misalig))
    cache.io.core.mem_if.atomic_req := io.core.atomic_req

    cache.io.core.mem_if.info.wdata       := masking_unit.io.out.mem.wdata
    cache.io.core.mem_if.info.wmask       := masking_unit.io.out.mem.wmask
    cache.io.core.mem_if.info.wen         := io.core.info.wen
    cache.io.core.mem_if.info.ren         := io.core.info.ren
    cache.io.core.mem_if.info.addr        := io.core.info.addr
    cache.io.core.mem_if.info.op_width    := MemOpWidth.WORD
    cache.io.core.mem_if.info.op_unsigned := false.B

    lsu.io.core.req        := cache.io.mem.mem_if.req
    lsu.io.core.info.ren   := cache.io.mem.mem_if.info.ren
    lsu.io.core.info.wen   := cache.io.mem.mem_if.info.wen
    lsu.io.core.info.addr  := cache.io.mem.mem_if.info.addr
    lsu.io.core.info.wdata := cache.io.mem.mem_if.info.wdata
    lsu.io.core.info.wmask := cache.io.mem.mem_if.info.wmask

    masking_unit.io.in.rdata := cache.io.core.mem_if.rdata.bits
  }



  
  
  io.lsu_port <> lsu.io.lsu_port
  masking_unit.io.in.core <> io.core.info

  io.core.rdata.bits := masking_unit.io.out.rdata

  lsu.io.ACLK    := clock
  lsu.io.ARESETn := !(reset.asBool)

}

/* AXI4-Lite Manager Formal Properties */
class LSU_Formal(config: ACoreConfig) extends BlackBox with HasBlackBoxResource {
  val io = IO(new Bundle {
    // Core Interface
    val req         = Input(Bool())
    val gnt         = Input(Bool())
    val ren         = Input(Bool())
    val wen         = Input(Bool())
    val op_width    = Input(UInt(2.W)) 
    val op_unsigned = Input(Bool())
    val addr        = Input(UInt(config.addr_width.W))
    val wdata       = Input(UInt(config.data_width.W))
    val wmask       = Input(UInt((config.data_width/8).W))
    val rdata_ready = Input(Bool())
    val rdata_valid = Input(Bool())
    val rdata_bits  = Input(UInt(config.data_width.W))
    val fault       = Input(Bool())
    val rd_misalig  = Input(Bool())
    val wr_misalig  = Input(Bool())

    // last request
    val last_ren         = Input(Bool())
    val last_wen         = Input(Bool())
    val last_op_width    = Input(UInt(2.W)) 
    val last_op_unsigned = Input(Bool())
    val last_addr        = Input(UInt(config.addr_width.W))
    val last_wdata       = Input(UInt(config.data_width.W))

    // Clock and Reset
    val ACLK      = Input(Clock())
    val ARESETn   = Input(Bool())
    // Read Address Channel
    val ARREADY   = Input(Bool())
    val ARVALID   = Input(Bool())
    val ARADDR    = Input(UInt(config.addr_width.W))
    val ARPROT    = Input(UInt(3.W))
    // Read Data Channel
    val RREADY    = Input(Bool())
    val RVALID    = Input(Bool())
    val RDATA     = Input(UInt(config.data_width.W))
    val RRESP     = Input(UInt(2.W))
    // Write Address Channel
    val AWREADY   = Input(Bool())
    val AWVALID   = Input(Bool())
    val AWADDR    = Input(UInt(config.addr_width.W))
    val AWPROT    = Input(UInt(3.W))
    // Write Data Channel
    val WREADY    = Input(Bool())
    val WVALID    = Input(Bool())
    val WDATA     = Input(UInt(config.data_width.W))
    val WSTRB     = Input(UInt((config.data_width/8).W))
    // Write Response Channel
    val BREADY    = Input(Bool())
    val BVALID    = Input(Bool())
    val BRESP     = Input(UInt(2.W))
  })
  addResource("/LSU_AXI4LFormal.v")
}