// SPDX-License-Identifier: Apache-2.0

import chisel3._
import chisel3.util._
import chisel3.experimental._
import a_core_common._

// TODO: Write comprehensive tests for check_for_overlap
package object bus {
  /** Throws an [[IllegalArgumentException]] if any of the address ranges overlap */
  def disallow_overlapping_regions(mem_map: Map[_ <: BusDevice, MemoryRange]) = {

    // check for overlaps between pairs of ranges
    for (pair <- mem_map.iterator.toList.combinations(2)) {
      val x1 = pair(0)._2.begin
      val x2 = pair(0)._2.end
      val y1 = pair(1)._2.begin
      val y2 = pair(1)._2.end

      if ( x1 <= y2 && y1 <= x2) {
        throw new IllegalArgumentException(s"""Memory ranges must not overlap!
                                             |\tOverlapping ranges:
                                             |\t\t${pair(0)}
                                             |\t\t${pair(1)}""".stripMargin)
      }
    }
  }

  /** Generate bus decoder which drives device select signals */
  def bus_decoder(bus_host: BusIface, mem_map: Map[_ <: BusDevice, MemoryRange]) = {
    // assert that map is not empty
    require(!mem_map.isEmpty, "Memory map must not be empty")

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
    require(!mem_map.isEmpty, "Memory map must not be empty")

    val read_mux_out = WireDefault(0.U)
    for ((module, range) <- mem_map) {
      when (range.begin.U <= bus_host.addr && bus_host.addr <= range.end.U) {
        read_mux_out := module.bus_io.bulk.rdata
      }
    }
    read_mux_out
  }
}

