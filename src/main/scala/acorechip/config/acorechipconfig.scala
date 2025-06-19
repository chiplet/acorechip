package acorechip.config

import chisel3._
import chisel3.experimental._
import chisel3.util._
import pureconfig._
import pureconfig.generic.auto._
import pureconfig.generic.semiauto._
import pureconfig.generic.ProductHint
import pureconfig.module.yaml._

import acoreblocks.common._
import acoreblocks.acorebase._
import acoreblocks.acorebase.config._
import BusType._
import MemoryType._

case class ACoreChipConfig(
    var core_config: ACoreConfig,
    var progmem_depth: Int,
    var datamem_depth: Int,
    var number_of_cores: Int,
    var icache: Boolean,
    var memory_bus: MemoryBusConfig = MemoryBusConfig()
) {

  validate()

  def validate(): Unit = {
    require(progmem_depth > 0, "Program memory depth must be larger than 0")
    require(datamem_depth > 0, "Data memory depth must be larger than 0")
    require(number_of_cores > 0, "Number of cores should be greater than zero")
    core_config.validate()
    memory_bus.validate()
  }

  override def toString(): String =
    s"""|ACoreChipConfig (
        |  progmem_depth   = $progmem_depth,
        |  datamem_depth   = $datamem_depth,
        |  number_of_cores = $number_of_cores,
        |  icache          = $icache,
        |  core_config     = ${ConfigHelpers.indent(2, core_config.toString)},
        |  memory_bus      = ${ConfigHelpers.indent(2, memory_bus.toString)},
        |)""".stripMargin

  /** How many masters are in the memory bus */
  def n_masters: Int = {
    // Each core requires two slave ports:
    // - instruction fetch port
    // - data memory access port
    var n = 2 * number_of_cores
    // Add DMAs
    for (dma <- memory_bus.extra_masters.dmas) {
      if (dma.use) { n += 1 }
    }
    n
  }

}

object ACoreChipConfig {

  def default: ACoreChipConfig = {
    ACoreChipConfig(
      core_config = ACoreConfig.default,
      progmem_depth = 16,
      datamem_depth = 16,
      number_of_cores = 1,
      icache = false,
      memory_bus = MemoryBusConfig()
    )
  }

  /** Create ACoreChipConfig from a config file.
    *
    * @param filename
    *   .conf file
    * @return
    *   ACoreChipConfig
    */
  def loadFromFile(filename: String): ACoreChipConfig = {

    // Enums (implemented with sealed traits) require their convert functions
    // defined like this
    // ConfigFieldMapping ensures that there is no name format change from YAML to scala
    // implicit val busTypeConvert: ConfigReader[BusType] =
    //   deriveEnumerationReader[BusType](ConfigFieldMapping(SnakeCase, SnakeCase))

    // Again, ensures that there is no name format change from YAML to scala
    // Sadly, this needs to be defined for each config class separately
    // ACoreChipConfig
    implicit val chipProdHint: ProductHint[ACoreChipConfig] =
      ProductHint[ACoreChipConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    // - ACoreConfig
    implicit val coreProdHint: ProductHint[ACoreConfig] =
      ProductHint[ACoreConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    implicit val perfProdHint: ProductHint[PerfMonitorConfig] =
      ProductHint[PerfMonitorConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    implicit val extensionSetReader: ConfigReader[Set[ISAExtension]] =
      ConfigReader[String].map(ConfigHelpers.parseExtensionSet(_))
    // - MemoryBusConfig
    implicit val memBusProdHint: ProductHint[MemoryBusConfig] =
      ProductHint[MemoryBusConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    implicit val exMasProdHint: ProductHint[ExtraMastersConfig] =
      ProductHint[ExtraMastersConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    implicit val exSlavProdHint: ProductHint[ExtraSlavesConfig] =
      ProductHint[ExtraSlavesConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    implicit val dmaConfProdHint: ProductHint[DMAConfig] =
      ProductHint[DMAConfig](ConfigFieldMapping(SnakeCase, SnakeCase))
    implicit val dmaContrProdHint: ProductHint[DMAControllerConfig] =
      ProductHint[DMAControllerConfig](ConfigFieldMapping(SnakeCase, SnakeCase))

    val source = YamlConfigSource.file(filename)
    val config = source.loadOrThrow[ACoreChipConfig]
    config
  }

}

/** Extra masters configuration
  *
  * @param dmas
  *   DMA configuration
  */
case class ExtraMastersConfig(
    var dmas: Seq[DMAConfig] = Seq(DMAConfig())
) {

  def validate() = {
    dmas.foreach(dma => dma.validate())
  }

  override def toString(): String = {
    ("|ExtraMastersConfig (\n" + {
      var body = ""
      for ((dma, i) <- dmas.zipWithIndex) {
        if (dma.use) {
          body += s"|  dma_$i = " + ConfigHelpers.indent(2, dma.toString()) + ",\n"
        }
      }
      body += "|)"
      body
    }).stripMargin
  }

}

/** Extra slaves configuration
  *
  * @param dma_controllers
  *   DMA controller configuration
  */
case class ExtraSlavesConfig(
    var dma_controllers: Seq[DMAControllerConfig] = Seq(DMAControllerConfig())
) {

  def validate() = {
    dma_controllers.foreach(dma_controller => dma_controller.validate())
  }

  override def toString(): String = {
    ("|ExtraSlavesConfig (\n" + {
      var body = ""
      for ((dma_controller, i) <- dma_controllers.zipWithIndex) {
        if (dma_controller.use) {
          body += s"|  dma_controller_$i = " + ConfigHelpers.indent(2, dma_controller.toString()) + ",\n"
        }
      }
      body += "|)"
      body
    }).stripMargin
  }

}

/** DMA Configuration
  *
  * @param use
  *   Use DMA
  * @param fifo_depth
  *   Internal FIFO depth (>=1)
  * @param increment_depth
  *   How many bits the increment includes. Maximum increment is 2^increment_depth.
  */
case class DMAConfig(
    var use: Boolean = false,
    var fifo_depth: Int = 1,
    var increment_depth: Int = 4
) {

  def validate() = {
    if (use) {
      require(fifo_depth >= 1, "DMA Fifo depth should be at least 1")
      require(increment_depth >= 1, "DMA increment depth should be at least 1")
    }
  }

  override def toString(): String =
    s"""|DMAConfig (
        |  use = $use,
        |  fifo_depth = $fifo_depth,
        |  increment_depth = $increment_depth,
        |)""".stripMargin

}

/** DMA Controller configuration
  *
  * @param use
  *   Use DMA controller
  * @param address
  *   Slave address for DMA controller
  */
case class DMAControllerConfig(
    var use: Boolean = false,
    var address: String = "h3000_2000"
) {

  def validate() = {
    if (use) {
      require(address.take(1) == "h", "DMA controller slave address should be a Chisel hex string (e.g. h3000_2000)")
    }
  }

  override def toString(): String =
    s"""|DMAControllerConfig (
        |  use = $use,
        |  address = $address,
        |)""".stripMargin

}

/** Memory bus configuration
  *
  * @param extra_masters
  *   Define extra masters
  * @param extra_slaves
  *   Define extra slaves
  */
case class MemoryBusConfig(
    var extra_masters: ExtraMastersConfig = ExtraMastersConfig(),
    var extra_slaves: ExtraSlavesConfig = ExtraSlavesConfig()
) {

  def validate() = {
    require(
      extra_masters.dmas.size == extra_slaves.dma_controllers.size,
      "You need to define the same number of DMAs and DMA Controllers"
    )
    for ((dma, dma_controller) <- extra_masters.dmas.zip(extra_slaves.dma_controllers)) {
      if (dma.use || dma_controller.use) {
        require(
          dma.use && dma_controller.use,
          "You need to define DMA Controller if DMA has been defined, and vice versa"
        )
      }
    }
    extra_masters.validate()
    extra_slaves.validate()
  }

  override def toString(): String =
    s"""|MemoryBusConfig (
        |  extra_masters = ${ConfigHelpers.indent(2, extra_masters.toString)},
        |  extra_slaves = ${ConfigHelpers.indent(2, extra_slaves.toString)},
        |)""".stripMargin

}
