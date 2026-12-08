package org.example.solver

class Day8Solver : Solver("day8") {
  val seed: String
  val passStart: Int
  val passLen: Int
  val largeStart = 100_000_000_000_000

  init {
    seed = inputLines[0].split(":", limit = 2)[1].trim()
    passStart = inputLines[1].split(":", limit = 2)[1].trim().toInt()
    passLen = inputLines[2].split(":", limit = 2)[1].trim().toInt()
  }

  fun generatePassword(
    seed: String = this.seed,
    passStart: Int = this.passStart,
    passLen: Int = this.passLen
  ): String {
    val result = StringBuilder(seed)
    val passEnd = passStart + passLen
    var i = 0
    while (result.length < passEnd) {
      val end = minOf(i + i + 1, result.length)
      val toBeAppended = result.substring(i, end).reversed()
      result.append(toBeAppended)
      i++
    }
    return result.substring(passStart - 1, passEnd - 1)
  }

  private fun summation(n: Long): Long {
    return if (n % 2L == 0L) (n / 2L) * (n + 1L) else n * ((n + 1L) / 2L)
  }

  private fun inverseSummation(d: Long): Long {
    return ((-1.0 + kotlin.math.sqrt(1.0 + 8.0 * d.toDouble())) / 2.0)
      .toLong()
      .coerceAtLeast(0L)
  }

  fun charAt(seed: String, index: Long): Char {
    var idx = index
    val seedLen = seed.length.toLong()
    while (idx >= seedLen) {
      val d = idx - seedLen
      var i = inverseSummation(d)
      while (summation(i) > d) i--
      while (summation(i + 1L) <= d) i++

      val blockStart = seedLen + summation(i)
      val offset = idx - blockStart
      idx = 2L * i - offset
    }
    return seed[idx.toInt()]
  }

  fun inversePasswordLookup(
    seed: String = this.seed,
    passStart: Long = this.passStart.toLong(),
    passLen: Int = this.passLen
  ): String {
    val zeroBasedStart = passStart - 1L
    return buildString(passLen) {
      for (offset in 0 until passLen) {
        append(charAt(seed, zeroBasedStart + offset))
      }
    }
  }

  override fun solvePart1(): String {
    val password = generatePassword()
    return password
  }

  override fun solvePart2(): String {
    return inversePasswordLookup(passStart = passStart.toLong() + largeStart)
  }
}
