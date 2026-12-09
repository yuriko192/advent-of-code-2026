package org.example.solver

class Day8Solver : Solver("day8") {
  val seed: String
  val passStart: Int
  val passLen: Int
  val largeStart = 100_000_000_000_000

  /** Part 2 expands the seed to `passLen * seedExpansionFactor` characters before looking up the range. */
  val seedExpansionFactor = 2

  init {
    seed = inputLines[0].split(":", limit = 2)[1].trim()
    passStart = inputLines[1].split(":", limit = 2)[1].trim().toInt()
    passLen = inputLines[2].split(":", limit = 2)[1].trim().toInt()
  }

  fun expandSeed(seed: String, targetLen: Int): String {
    if (seed.length >= targetLen) return seed
    val result = StringBuilder(targetLen)
    result.append(seed)
    var i = 0
    while (result.length < targetLen) {
      val end = minOf(i + i + 1, result.length)
      val toBeAppended = result.substring(i, end).reversed()
      result.append(toBeAppended)
      i++
    }
    return result.toString()
  }

  fun generatePassword(
    seed: String = this.seed,
    passStart: Int = this.passStart,
    passLen: Int = this.passLen
  ): String {
    if (passLen <= 0) return ""
    val passEnd = passStart + passLen - 1
    return expandSeed(seed, passEnd).substring(passStart - 1, passEnd)
  }

  /**
   * Calculates the total number of characters appended before iteration `n`
   * (the `n`-th triangular number, since iteration `k` appends `k + 1` chars):
   *
   * <pre>
   * S(n) = 1 + 2 + … + n
   *
   *        n(n + 1)
   *      = ────────
   *           2
   * </pre>
   *
   * Divides the even factor by 2 before multiplying to reduce overflow risk.
   */
  private fun summation(n: Long): Long {
    return if (n % 2L == 0L) (n / 2L) * (n + 1L) else n * ((n + 1L) / 2L)
  }

  /**
   * Estimates the iteration `i` that produced appended offset `d`
   * (where `S(i) ≤ d < S(i + 1)`). Solving `i(i + 1) / 2 = d` gives `i ≈ (-1 + √(1 + 8d)) / 2`:
   *
   * <pre>
   * i(i + 1)
   * ──────── = d   ⟹   i² + i - 2d = 0
   *    2
   *
   *      -1 + √(1 + 8d)
   * i ≈ ────────────────
   *            2
   * </pre>
   *
   * Note: `Double` precision may round near boundaries, so callers adjust `i`.
   */
  private fun inverseSummation(d: Long): Long {
    return ((-1.0 + kotlin.math.sqrt(1.0 + 8.0 * d.toDouble())) / 2.0)
      .toLong()
      .coerceAtLeast(0L)
  }

  private fun getBlockIteration(d: Long): Long {
    var i = inverseSummation(d)
    while (summation(i) > d) i--
    while (summation(i + 1L) <= d) i++
    return i
  }

  // reverse lookup for password from end to start
  fun charAt(seed: String, index: Long): Char {
    var idx = index
    val seedLen = seed.length.toLong()

    // lookup previous block, until the lookup block is the known (seed)
    while (idx >= seedLen) {
      val d = idx - seedLen
      val i = getBlockIteration(d)

      // find the index in the previous block
      val blockStart = seedLen + summation(i)
      val offset = idx - blockStart
      idx = 2L * i - offset
    }
    return seed[idx.toInt()]
  }

  // Single character lookup variation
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

  private fun sliceRange(
    seed: String,
    left: Long,
    right: Long,
    reversed: Boolean,
    baseSeedLen: Long = seed.length.toLong()
  ): String {
    val expandedLen = seed.length.toLong()
    if (right < expandedLen) {
      val sub = seed.substring(left.toInt(), right.toInt() + 1)
      return if (reversed) sub.reversed() else sub
    }
    if (left < expandedLen) {
      val leftPart = sliceRange(seed, left, expandedLen - 1L, reversed, baseSeedLen)
      val rightPart = sliceRange(seed, expandedLen, right, reversed, baseSeedLen)
      return if (reversed) rightPart + leftPart else leftPart + rightPart
    }

    val iL = getBlockIteration(left - baseSeedLen)
    val iR = getBlockIteration(right - baseSeedLen)
    if (iL == iR) {
      val blockStart = baseSeedLen + summation(iL)
      val mappedLeft = 2L * iL - (right - blockStart)
      val mappedRight = 2L * iL - (left - blockStart)
      return sliceRange(seed, mappedLeft, mappedRight, !reversed, baseSeedLen)
    }

    val blockEnd = baseSeedLen + summation(iL + 1L) - 1L
    val firstPart = sliceRange(seed, left, blockEnd, reversed, baseSeedLen)
    val secondPart = sliceRange(seed, blockEnd + 1L, right, reversed, baseSeedLen)
    return if (reversed) secondPart + firstPart else firstPart + secondPart
  }

  // range lookup variation
  fun inversePasswordLookupRange(
    seed: String = this.seed,
    passStart: Long = this.passStart.toLong(),
    passLen: Int = this.passLen,
    seedExpansionFactor: Int = 1
  ): String {
    if (passLen <= 0) return ""
    val zeroBasedStart = passStart - 1L
    val effectiveSeed = if (seedExpansionFactor > 1) {
      val targetLen = (passLen.toLong() * seedExpansionFactor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
      expandSeed(seed, targetLen)
    } else {
      seed
    }
    return sliceRange(
      seed = effectiveSeed,
      left = zeroBasedStart,
      right = zeroBasedStart + passLen - 1L,
      reversed = false,
      baseSeedLen = seed.length.toLong()
    )
  }

  override fun solvePart1(): String {
    return generatePassword()
  }

  override fun solvePart2(): String {
    return inversePasswordLookupRange(
      passStart = passStart.toLong() + largeStart,
      seedExpansionFactor = seedExpansionFactor
    )
  }
}
