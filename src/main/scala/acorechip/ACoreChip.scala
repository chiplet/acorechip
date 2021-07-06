// Chisel module ACoreChip
// Inititally written by Verneri Hirvonen (verneri.hirvonen@aalto.fi), 2021-05-27

package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import dsptools.{DspTester, DspTesterOptionsManager, DspTesterOptions}
import a_core_common._
import a_core_base_chisel._

/** IO definitions for ACoreChip */
class ACoreChipIO(progmem_depth_bits: Int = 16) extends Bundle {
  // TODO: Replace with JTAG based programming interface
  val programming_iface = new ProgIface(depth_bits=progmem_depth_bits)
  val prog_write_en = Input(Bool())

  val core_en = Input(Bool())
  override def cloneType = (new ACoreChipIO(progmem_depth_bits=progmem_depth_bits)).asInstanceOf[this.type]
}

/** Module definition for ACoreChip */
class ACoreChip extends Module {
  val io = IO(new ACoreChipIO)

  //=========================================== Submodules =============================================
  val a_core = Module(new a_core_base_chisel(progmem_depth_bits=16, debug=false, enable_rvfi=false))
  a_core.io.programming_iface <> io.programming_iface
  a_core.io.prog_write_en := io.prog_write_en
  a_core.io.core_en := io.core_en

  //================================== Connections between modules ==================================== 
}

/** This gives you verilog */
object ACoreChip extends App {
    chisel3.Driver.execute(args, () => new ACoreChip)
}

/** This is a simple unit tester for demonstration purposes */
class UnitTester(c: ACoreChip) extends DspTester(c) {
    // Tests are here 
    /*
    poke(c.io.A(0).real, 5)
    poke(c.io.A(0).imag, 102)
    step(5)
    fixTolLSBs.withValue(1) {
        expect(c.io.B(0).real, 5)
        expect(c.io.B(0).imag, 102)
    }
    */
}

/** Unit test driver */
object UnitTestDriver extends App {
    iotesters.Driver.execute(args, () => new ACoreChip) {
        c => new UnitTester(c)
    }
}
