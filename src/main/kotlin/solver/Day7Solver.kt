package org.example.solver

import java.math.BigInteger

/*
TLDR logic:
convert all input into array of instructions.
a variable can be defined in multiple instruction.
ex: x = 10, x = y+5


-- Solve Single variable --
we then loop over every instruction, skipping all known single value.
in the case above x is considered solved, and is skipped.

then for every instructions we substitute all known coefficient, and try to solve it.
ex x = y+5 can be converted with 10-5 = y.

we then reloop again, to check if there are any other instructions can be solved with the newly known values.


-- Solve with Pivot --
on some occasion an equation have multiple unknown coefficient. (see test case)
in this case a random pivot is picked with the smallest number of unknown coefficient.

then reloop with solve single variable.
at the end, we pop the pivot ( Pivot is stored as stack ) and solve each equation chosen.
stack is chosen because each pivot substitution may change subsequent pivot equation
*/

class Day7Solver : Solver("day7") {
  data class Point(val x: Long, val y: Long)

  /** Exact fraction, always in lowest terms with a positive denominator when built with [of]. */
  data class Rational(val num: BigInteger, val den: BigInteger) {
    operator fun plus(other: Rational): Rational =
      of(num * other.den + other.num * den, den * other.den)

    operator fun minus(other: Rational): Rational =
      of(num * other.den - other.num * den, den * other.den)

    operator fun unaryMinus(): Rational = Rational(num.negate(), den)

    operator fun times(other: Rational): Rational =
      of(num * other.num, den * other.den)

    operator fun div(other: Rational): Rational {
      require(other.num != BigInteger.ZERO) { "Division by zero" }
      return of(num * other.den, den * other.num)
    }

    val isZero: Boolean get() = num == BigInteger.ZERO

    fun toLongExact(): Long {
      check(den == BigInteger.ONE) { "Non-integer coordinate: $num/$den" }
      return num.longValueExact()
    }

    companion object {
      val ZERO = Rational(BigInteger.ZERO, BigInteger.ONE)
      val ONE = Rational(BigInteger.ONE, BigInteger.ONE)

      fun of(n: Long): Rational = Rational(BigInteger.valueOf(n), BigInteger.ONE)

      fun of(num: BigInteger, den: BigInteger): Rational {
        require(den != BigInteger.ZERO) { "Zero denominator" }
        if (num == BigInteger.ZERO) return ZERO
        val (n, d) = if (den.signum() < 0) num.negate() to den.negate() else num to den
        val g = n.gcd(d)
        return Rational(n / g, d / g)
      }
    }
  }

  private class Coefficients(
    private val map: MutableMap<String, Rational> = mutableMapOf()
  ) : MutableMap<String, Rational> by map {
    fun add(variable: String, delta: Rational) {
      val updated = (map[variable] ?: Rational.ZERO) + delta
      if (updated.isZero) {
        map.remove(variable)
      } else {
        map[variable] = updated
      }
    }

    fun subtractScaled(other: Coefficients, factor: Rational) {
      for ((variable, value) in other) {
        add(variable, -(factor * value))
      }
    }

    fun divideBy(divisor: Rational) {
      for (entry in map.entries) {
        entry.setValue(entry.value / divisor)
      }
    }
  }

  private data class Equation(
    val coeffs: Coefficients,
    var rx: Rational,
    var ry: Rational
  ) {
    companion object {
      fun absolute(variable: String, x: Long, y: Long): Equation = Equation(
        coeffs = Coefficients().apply { add(variable, Rational.ONE) },
        rx = Rational.of(x),
        ry = Rational.of(y),
      )

      fun between(variable: String, a: String, b: String): Equation = Equation(
        coeffs = Coefficients().apply {
          add(variable, Rational.of(2L))
          add(a, Rational.of(-1L))
          add(b, Rational.of(-1L))
        },
        rx = Rational.ZERO,
        ry = Rational.ZERO,
      )

      fun relative(variable: String, relPoint: String, x: Long, y: Long): Equation = Equation(
        coeffs = Coefficients().apply {
          add(variable, Rational.ONE)
          add(relPoint, Rational.of(-1L))
        },
        rx = Rational.of(x),
        ry = Rational.of(y),
      )
    }
  }

  class InstructionMap {
    private val active = mutableListOf<Equation>()
    private val solved = mutableMapOf<String, Pair<Rational, Rational>>()

    fun parseInstruction(line: String) {
      val trimmed = line.trim()
      if (trimmed.isEmpty()) return

      val split = trimmed.split(' ').filter { it.isNotEmpty() }
      val variable = split[0].uppercase()

      val equation = when {
        split.getOrNull(2) == "at" -> {
          val (x, y) = split[3].split(",").map { it.toLong() }
          Equation.absolute(variable, x, y)
        }

        split.getOrNull(2) == "between" -> {
          Equation.between(variable, split[3].uppercase(), split[5].uppercase())
        }

        else -> {
          require(split.getOrNull(3) == "from") { "Invalid instruction: $line" }
          val (x, y) = split[2].split(",").map { it.toLong() }
          Equation.relative(variable, split[4].uppercase(), x, y)
        }
      }

      active.add(equation)
    }

    fun get(variable: String): Point {
      val key = variable.uppercase()
      val (rx, ry) = solved[key]
        ?: throw IllegalArgumentException("Unknown or unresolved variable: $variable")
      return Point(rx.toLongExact(), ry.toLongExact())
    }

    fun solve() {
      val pivots = mutableListOf<Pair<String, Equation>>()

      while (active.isNotEmpty()) {
        solveSingleVariables()
        if (active.isEmpty()) break
        substitutePivot(pivots)
      }

      resolvePivots(pivots)
    }

    private fun resolvePivots(pivots: List<Pair<String, Equation>>) {
      val pivotExprs = mutableMapOf<String, Equation>()
      for (i in pivots.lastIndex downTo 0) {
        val (piv, eq) = pivots[i]
        for (v in eq.coeffs.keys.toList()) {
          val known = solved[v]
          if (known != null) {
            val factor = eq.coeffs.remove(v)!!
            eq.rx -= factor * known.first
            eq.ry -= factor * known.second
          } else {
            val expr = pivotExprs[v] ?: continue
            val factor = eq.coeffs.remove(v)!!
            eq.coeffs.subtractScaled(expr.coeffs, factor)
            eq.rx -= factor * expr.rx
            eq.ry -= factor * expr.ry
          }

        }

        if (eq.coeffs.isEmpty()) {
          solved[piv] = eq.rx to eq.ry
        } else {
          pivotExprs[piv] = eq
        }
      }
    }

    private fun substitutePivot(pivots: MutableList<Pair<String, Equation>>) {
      val occurrences = mutableMapOf<String, Int>()
      for (eq in active) {
        for (v in eq.coeffs.keys) {
          occurrences[v] = (occurrences[v] ?: 0) + 1
        }
      }

      val bestIdx = active.indices.minBy { active[it].coeffs.size }
      val chosen = active.removeAt(bestIdx)
      val pivotVar = chosen.coeffs.keys.minBy { occurrences.getValue(it) }
      val pivotCoeff = chosen.coeffs.remove(pivotVar)!!
      chosen.coeffs.divideBy(pivotCoeff)
      chosen.rx /= pivotCoeff
      chosen.ry /= pivotCoeff
      pivots.add(pivotVar to chosen)

      for (eq in active) {
        val factor = eq.coeffs.remove(pivotVar) ?: continue
        eq.coeffs.subtractScaled(chosen.coeffs, factor)
        eq.rx -= factor * chosen.rx
        eq.ry -= factor * chosen.ry
      }
    }

    private fun solveSingleVariables() {
      while (active.isNotEmpty()) {
        var progressed = false
        val nextActive = mutableListOf<Equation>()
        for (eq in active) {
          substituteKnownCoeff(eq)
          progressed = constructSingleVariable(eq, nextActive) || progressed
        }
        active.clear()
        active.addAll(nextActive)
        if (!progressed) break
      }
    }

    private fun substituteKnownCoeff(eq: Equation) {
      val it = eq.coeffs.entries.iterator()
      while (it.hasNext()) {
        val (v, factor) = it.next()
        val known = solved[v]
        if (known != null) {
          it.remove()
          eq.rx -= factor * known.first
          eq.ry -= factor * known.second
        } else if (factor.isZero) {
          it.remove()
        }
      }
    }

    private fun constructSingleVariable(
      eq: Equation,
      nextActive: MutableList<Equation>,
    ): Boolean {
      if (eq.coeffs.isEmpty()) {
        check(eq.rx.isZero && eq.ry.isZero) { "Inconsistent equations" }
        return false
      }
      if (eq.coeffs.size > 1) {
        nextActive.add(eq)
        return false
      }

      val (v, factor) = eq.coeffs.entries.first()
      val sx = eq.rx / factor
      val sy = eq.ry / factor
      val existing = solved[v]
      if (existing != null) {
        check(existing.first == sx && existing.second == sy) {
          "Inconsistent value for $v"
        }
        return false
      }
      solved[v] = sx to sy
      return true
    }
  }

  private val instructionMap = InstructionMap()

  init {
    for (line in inputLines) {
      instructionMap.parseInstruction(line)
    }
    instructionMap.solve()
  }

  override fun solvePart1(): Point {
    return instructionMap.get("shovel")
  }

  override fun solvePart2(): Point {
    return instructionMap.get("X")
  }
}
