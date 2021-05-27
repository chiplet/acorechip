
// Chisel module ACoreChip
// Description here
// Inititally written by chisel-blocks-utils initmodule.sh, 2021-05-27
package acorechip

import chisel3._
import chisel3.util._
import chisel3.experimental._
import dsptools.{DspTester, DspTesterOptionsManager, DspTesterOptions}
import dsptools.numbers._
import breeze.math.Complex

/** IO definitions for ACoreChip */
class ACoreChipIO[T <:Data](proto: T,n: Int)
   extends Bundle {
        val A       = Input(Vec(n,proto))
        val B       = Output(Vec(n,proto))
        override def cloneType = (new ACoreChipIO(proto.cloneType,n)).asInstanceOf[this.type]
}

/** Module definition for ACoreChip
  * @param proto type information
  * @param n number of elements in register
  */
class ACoreChip[T <:Data] (proto: T,n: Int) extends Module {
    val io = IO(new ACoreChipIO( proto=proto, n=n))
    val register=RegInit(VecInit(Seq.fill(n)(0.U.asTypeOf(proto.cloneType))))
    register:=io.A
    io.B:=register
}

/** This gives you verilog */
object ACoreChip extends App {
    chisel3.Driver.execute(args, () => new ACoreChip(
        proto=DspComplex(UInt(16.W),UInt(16.W)), n=8)
    )
}

/** This is a simple unit tester for demonstration purposes */
class UnitTester(c: ACoreChip[DspComplex[UInt]] ) extends DspTester(c) {
    // Tests are here 
    poke(c.io.A(0).real, 5)
    poke(c.io.A(0).imag, 102)
    step(5)
    fixTolLSBs.withValue(1) {
        expect(c.io.B(0).real, 5)
        expect(c.io.B(0).imag, 102)
    }
}

/** Unit test driver */
object UnitTestDriver extends App {
    iotesters.Driver.execute(args, () => new ACoreChip(
        proto=DspComplex(UInt(16.W),UInt(16.W)), n=8
    )) {
        c => new UnitTester(c)
    }
}
