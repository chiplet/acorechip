package acorechip.config

import acoreblocks.common._
import org.scalatest._
import flatspec._
import matchers._

class ACoreChipConfigSpec extends AnyFlatSpec with should.Matchers {

  it should "initialize ACoreChipConfig from ci/chip-config-test.yaml" in {
    val chip_config = ACoreChipConfig.loadFromFile("ci/chip-config-test.yaml")
    println(chip_config)

    // core config
    chip_config.core_config.extension_set should be { Set(ISAExtension.M) }
    chip_config.core_config.data_width should be { 32 }
    chip_config.core_config.addr_width should be { 32 }
    chip_config.core_config.bus_type should be { BusType.AXI4L }
    chip_config.core_config.debug should be { false }
    chip_config.core_config.perf_monitors.hpm_counters should be { Set(3, 6) }
    chip_config.core_config.dCache.tag_memory_type should be { MemoryType.ASYNC }
    chip_config.core_config.dCache.cache_memory_type should be { MemoryType.SYNC }
    chip_config.core_config.dCache.depth should be { 128 }
    chip_config.core_config.dCache.line_depth should be { 4 }
    chip_config.core_config.dCache.option should be { CacheOption.ALWAYS_ON }
    chip_config.core_config.dCache.write_policy should be { WritePolicy.WRITE_THROUGH }

    // chip config
    chip_config.progmem_depth should be { 16 }
    chip_config.datamem_depth should be { 16 }
    chip_config.memory_bus.extra_masters.dmas.size should be { 2 }
    chip_config.memory_bus.extra_masters.dmas(0).use should be { true }
    chip_config.memory_bus.extra_masters.dmas(0).increment_depth should be { 10 }
    chip_config.memory_bus.extra_masters.dmas(1).fifo_depth should be { 3 }
    chip_config.memory_bus.extra_slaves.dma_controllers.size should be { 2 }
    chip_config.memory_bus.extra_slaves.dma_controllers(0).address should be { "h3000_2000" }
    chip_config.memory_bus.extra_slaves.dma_controllers(1).address should be { "h3000_3000" }

    println(chip_config)
  }

}
