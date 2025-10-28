package acorechip.config

import acoreblocks.common._
import org.scalatest._
import flatspec._
import matchers._

class ACoreChipConfigSpec extends AnyFlatSpec with should.Matchers {

  it should "initialize ACoreChipConfig from ci/chip-config-test.yaml" in {
    val acorechip_config = ACoreChipConfig.loadFromFile("ci/acorechip-config-test.yaml")
    println(acorechip_config)

    // core config
    acorechip_config.core_config.isa_string should be { Set(ISAExtension.M) }
    acorechip_config.core_config.data_width should be { 32 }
    acorechip_config.core_config.addr_width should be { 32 }
    acorechip_config.core_config.pc_init should be { "h1000" }
    acorechip_config.core_config.debug should be { false }
    acorechip_config.core_config.perf_monitors.hpm_counters should be { Set(3, 6) }
    acorechip_config.core_config.fpu_disable_sqrt should be { true }
    acorechip_config.core_config.fpu_disable_div should be { true }

    // acorechip config
    acorechip_config.progmem_depth should be { 16 }
    acorechip_config.datamem_depth should be { 16 }
    acorechip_config.number_of_cores should be { 1 }
    acorechip_config.icache should be { true }
    acorechip_config.memory_bus.extra_masters.dmas.size should be { 2 }
    acorechip_config.memory_bus.extra_masters.dmas(0).use should be { true }
    acorechip_config.memory_bus.extra_masters.dmas(0).fifo_depth should be { 2 }
    acorechip_config.memory_bus.extra_masters.dmas(0).increment_depth should be { 10 }
    acorechip_config.memory_bus.extra_masters.dmas(1).use should be { true }
    acorechip_config.memory_bus.extra_masters.dmas(1).fifo_depth should be { 3 }
    acorechip_config.memory_bus.extra_slaves.dma_controllers.size should be { 2 }
    acorechip_config.memory_bus.extra_slaves.dma_controllers(0).address should be { "h3000_2000" }
    acorechip_config.memory_bus.extra_slaves.dma_controllers(1).address should be { "h3000_3000" }

    println(acorechip_config)
  }

}
