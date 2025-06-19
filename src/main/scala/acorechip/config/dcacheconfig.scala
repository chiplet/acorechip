package acorechip.config

import acoreblocks.common._

/** Cache configuration class.
  *
  * @param tag_memory_type
  *   Tag memory type
  * @param cache_memory_type
  *   Cache memory type
  * @param depth
  *   Number of cache lines
  * @param line_depth
  *   Number of words in a cache line
  * @param option
  *   Cache option (ALWAYS_ON, NONE, DYNAMIC)
  * @param write_policy
  *   Cache write policy
  *
  * @note
  *   All fields are var's, so that they can be easily modified before providing the config as an input parameter for a
  *   class. However, the require-checks are done only during initialization, so it is recommended that the fields are
  *   modified only in tests.
  */
case class CacheConfig(
    var tag_memory_type: MemoryType = MemoryType.ASYNC,
    var cache_memory_type: MemoryType = MemoryType.SYNC,
    var depth: Int = 16,
    var line_depth: Int = 4,
    var option: CacheOption = CacheOption.NONE,
    var write_policy: WritePolicy = WritePolicy.WRITE_THROUGH
) {

  def validate() = {
    require(
      Seq(MemoryType.ASYNC).contains(tag_memory_type),
      "Only async data cache tag memory supported for now"
    )

    require(
      Seq(MemoryType.SYNC).contains(cache_memory_type),
      "Only synchronous data cache memory supported for now"
    )

    require(depth >= 2, "Cache must have at least two lines")
    require(ConfigHelpers.isPowerOfTwo(depth), "Cache depth must be a power of two")
    require(line_depth >= 2, "Cache line must have at least two words")

    require(
      ConfigHelpers.isPowerOfTwo(line_depth),
      "Cache line depth must be a power of two"
    )

    require(
      Seq(CacheOption.ALWAYS_ON, CacheOption.NONE).contains(option),
      "Cache option can be either ALWAYS_ON or NONE"
    )

    require(
      Seq(WritePolicy.WRITE_THROUGH).contains(write_policy),
      "Only write-through cache policy is supported"
    )
  }

  override def toString(): String =
    s"""|CacheConfig (
        |  tag_memory_type   = $tag_memory_type,
        |  cache_memory_type = $cache_memory_type,
        |  depth             = $depth,
        |  line_depth        = $line_depth,
        |  option            = $option,
        |  write_policy      = $write_policy
        |)""".stripMargin

}
