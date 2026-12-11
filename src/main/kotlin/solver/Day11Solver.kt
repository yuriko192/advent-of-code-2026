package org.example.solver

class Day11Solver : Solver("day11") {
  enum class Operator(val symbol: String) {
    ADD("+"),
    SUBTRACT("-");

    fun apply(left: Long, right: Long): Long = when (this) {
      ADD -> left + right
      SUBTRACT -> left - right
    }

    companion object {
      fun fromSymbol(symbol: String): Operator =
        entries.firstOrNull { it.symbol == symbol }
          ?: throw IllegalArgumentException("Unknown operator: '$symbol'")
    }
  }

  enum class Comparison(val symbol: String) {
    LESS_THAN("<"),
    GREATER_THAN(">"),
    LESS_OR_EQUAL("<="),
    GREATER_OR_EQUAL(">="),
    EQUAL("=="),
    NOT_EQUAL("!=");

    fun test(left: Long, right: Long): Boolean = when (this) {
      LESS_THAN -> left < right
      GREATER_THAN -> left > right
      LESS_OR_EQUAL -> left <= right
      GREATER_OR_EQUAL -> left >= right
      EQUAL -> left == right
      NOT_EQUAL -> left != right
    }

    companion object {
      fun fromSymbol(symbol: String): Comparison =
        entries.firstOrNull { it.symbol == symbol }
          ?: throw IllegalArgumentException("Unknown comparison operator: '$symbol'")
    }
  }

  sealed interface Expression {
    fun evaluate(variables: Map<String, Long>): Long
    fun format(): String

    data class Variable(val name: String) : Expression {
      override fun evaluate(variables: Map<String, Long>): Long =
        variables[name] ?: throw IllegalArgumentException("Unknown variable: '$name'")

      override fun format(): String = name
    }

    data class Constant(val value: Long) : Expression {
      override fun evaluate(variables: Map<String, Long>): Long = value

      override fun format(): String = value.toString()
    }

    data class Binary(
      val left: Expression,
      val operator: Operator,
      val right: Expression
    ) : Expression {
      override fun evaluate(variables: Map<String, Long>): Long =
        operator.apply(left.evaluate(variables), right.evaluate(variables))

      override fun format(): String = "${left.format()} ${operator.symbol} ${right.format()}"
    }
  }

  data class Condition(
    val left: Expression,
    val operator: Comparison,
    val right: Expression
  ) {
    fun evaluate(variables: Map<String, Long>): Boolean =
      operator.test(left.evaluate(variables), right.evaluate(variables))

    fun format(): String = "${left.format()} ${operator.symbol} ${right.format()}"
  }

  data class Equation(
    val target: String,
    val expression: Expression,
    val condition: Condition? = null
  ) {
    fun format(): String = buildString {
      append(target)
      append(" = ")
      append(expression.format())
      if (condition != null) {
        append(" if ")
        append(condition.format())
      }
    }

    companion object {
      private fun isIdentifier(token: String): Boolean =
        token.isNotEmpty() &&
          (token[0].isLetter() || token[0] == '_') &&
          token.all { it.isLetterOrDigit() || it == '_' }

      private fun parseOperand(token: String): Expression {
        token.toLongOrNull()?.let { return Expression.Constant(it) }
        require(isIdentifier(token) && token != "if") {
          "Invalid operand: '$token'"
        }
        return Expression.Variable(token)
      }

      fun parse(tokens: List<String>): Expression {
        require(tokens.size == 3) {
          "Expected 3 tokens for expression, got ${tokens.size}: $tokens"
        }
        return Expression.Binary(
          left = parseOperand(tokens[0]),
          operator = Operator.fromSymbol(tokens[1]),
          right = parseOperand(tokens[2])
        )
      }

      fun parseCondition(tokens: List<String>): Condition {
        require(tokens.size == 3) {
          "Expected 3 tokens for condition, got ${tokens.size}: $tokens"
        }
        return Condition(
          left = parseOperand(tokens[0]),
          operator = Comparison.fromSymbol(tokens[1]),
          right = parseOperand(tokens[2])
        )
      }
    }
  }

  class Calculator(
    val equations: List<Equation>,
    initialVariables: Map<String, Long> = emptyMap()
  ) {
    private val variables: MutableMap<String, Long> = initialVariables.toMutableMap()

    fun state(): Map<String, Long> = variables.toMap()

    operator fun get(name: String): Long? = variables[name]

    operator fun set(name: String, value: Long) {
      variables[name] = value
    }

    fun step(equation: Equation) {
      if (equation.condition == null || equation.condition.evaluate(variables)) {
        variables[equation.target] = equation.expression.evaluate(variables)
      }
    }

    fun run(): Map<String, Long> {
      for (equation in equations) {
        step(equation)
      }
      return state()
    }
  }

  data class Interval(val lo: Long, val hi: Long) {
    init {
      require(lo <= hi) { "Invalid interval: [$lo, $hi]" }
    }

    val size: Long get() = hi - lo + 1L

    operator fun contains(value: Long): Boolean = value in lo..hi

    fun intersect(minBound: Long?, maxBound: Long?): Interval? {
      val newLo = if (minBound == null) lo else maxOf(lo, minBound)
      val newHi = if (maxBound == null) hi else minOf(hi, maxBound)
      return if (newLo <= newHi) Interval(newLo, newHi) else null
    }
  }

  class InverseCalculator(
    val equations: List<Equation>
  ) {
    private data class DomainBounds(val min: Long?, val max: Long?)

    private fun flipComparison(comparison: Comparison): Comparison = when (comparison) {
      Comparison.LESS_THAN -> Comparison.GREATER_THAN
      Comparison.GREATER_THAN -> Comparison.LESS_THAN
      Comparison.LESS_OR_EQUAL -> Comparison.GREATER_OR_EQUAL
      Comparison.GREATER_OR_EQUAL -> Comparison.LESS_OR_EQUAL
      Comparison.EQUAL -> Comparison.EQUAL
      Comparison.NOT_EQUAL -> Comparison.NOT_EQUAL
    }

    private fun invertExpression(interval: Interval, expression: Expression): Interval {
      return when (expression) {
        is Expression.Variable -> interval
        is Expression.Binary -> {
          val left = expression.left
          val right = expression.right
          when (expression.operator) {
            Operator.ADD -> when {
              left is Expression.Variable && right is Expression.Constant ->
                Interval(interval.lo - right.value, interval.hi - right.value)
              left is Expression.Constant && right is Expression.Variable ->
                Interval(interval.lo - left.value, interval.hi - left.value)
              else -> throw IllegalArgumentException("Unsupported expression for inverse: ${expression.format()}")
            }
            Operator.SUBTRACT -> when {
              left is Expression.Variable && right is Expression.Constant ->
                Interval(interval.lo + right.value, interval.hi + right.value)
              left is Expression.Constant && right is Expression.Variable ->
                Interval(left.value - interval.hi, left.value - interval.lo)
              else -> throw IllegalArgumentException("Unsupported expression for inverse: ${expression.format()}")
            }
          }
        }
        else -> throw IllegalArgumentException("Unsupported expression for inverse: ${expression.format()}")
      }
    }

    private fun conditionDomains(condition: Condition): Pair<List<DomainBounds>, List<DomainBounds>> {
      val left = condition.left
      val right = condition.right
      val (comparison, threshold) = when {
        left is Expression.Variable && right is Expression.Constant ->
          condition.operator to right.value
        left is Expression.Constant && right is Expression.Variable ->
          flipComparison(condition.operator) to left.value
        else -> throw IllegalArgumentException("Unsupported condition for inverse: ${condition.format()}")
      }

      return when (comparison) {
        Comparison.LESS_THAN ->
          listOf(DomainBounds(null, threshold - 1L)) to listOf(DomainBounds(threshold, null))
        Comparison.LESS_OR_EQUAL ->
          listOf(DomainBounds(null, threshold)) to listOf(DomainBounds(threshold + 1L, null))
        Comparison.GREATER_THAN ->
          listOf(DomainBounds(threshold + 1L, null)) to listOf(DomainBounds(null, threshold))
        Comparison.GREATER_OR_EQUAL ->
          listOf(DomainBounds(threshold, null)) to listOf(DomainBounds(null, threshold - 1L))
        Comparison.EQUAL ->
          listOf(DomainBounds(threshold, threshold)) to
            listOf(DomainBounds(null, threshold - 1L), DomainBounds(threshold + 1L, null))
        Comparison.NOT_EQUAL ->
          listOf(DomainBounds(null, threshold - 1L), DomainBounds(threshold + 1L, null)) to
            listOf(DomainBounds(threshold, threshold))
      }
    }

    fun mergeIntervals(intervals: List<Interval>): List<Interval> {
      if (intervals.isEmpty()) return emptyList()
      val sorted = intervals.sortedWith(compareBy<Interval> { it.lo }.thenBy { it.hi })
      val merged = ArrayList<Interval>(sorted.size)
      var current = sorted[0]
      for (i in 1 until sorted.size) {
        val next = sorted[i]
        if (current.hi == Long.MAX_VALUE || next.lo - 1L <= current.hi) {
          current = Interval(current.lo, maxOf(current.hi, next.hi))
        } else {
          merged.add(current)
          current = next
        }
      }
      merged.add(current)
      return merged
    }

    fun stepBack(intervals: List<Interval>, equation: Equation): List<Interval> {
      if (intervals.isEmpty()) return emptyList()
      val condition = equation.condition
      if (condition == null) {
        return mergeIntervals(intervals.map { invertExpression(it, equation.expression) })
      }

      val (trueDomains, falseDomains) = conditionDomains(condition)
      val next = ArrayList<Interval>(intervals.size * 2)
      for (interval in intervals) {
        val preimage = invertExpression(interval, equation.expression)
        for (domain in trueDomains) {
          preimage.intersect(domain.min, domain.max)?.let(next::add)
        }
        for (domain in falseDomains) {
          interval.intersect(domain.min, domain.max)?.let(next::add)
        }
      }
      return mergeIntervals(next)
    }

    fun findValidInputs(target: Long ): List<Interval> {
      var current = listOf(Interval(target, target))
      for (equation in equations.asReversed()) {
        current = stepBack(current, equation)
      }
      return current
    }

    fun countValidInputs(target: Long): Long =
      findValidInputs(target).sumOf { it.size }
  }

  fun parseEquation(line: String): Equation {
    val trimmed = line.trim()
    require(trimmed.isNotEmpty()) { "Equation line must not be blank" }
    require(trimmed.startsWith("acc =")) { "Expected line to start with 'acc =': $line" }

    val body = trimmed.removePrefix("acc =").trim()
    require(body.isNotEmpty()) { "Missing expression after 'acc =': $line" }

    val arr = body.split(" ").filter { it.isNotEmpty() }
    require(arr.size >= 3) { "Expected 3 expression tokens after 'acc =', got ${arr.size} in line: $line" }

    val expression = Equation.parse(arr.slice(0..2))
    val condition = if (arr.size > 3) {
      require(arr[3] == "if") { "Expected 'if', got '${arr[3]}' in line: $line" }
      require(arr.size == 7) { "Expected 3 condition tokens after 'if', got ${arr.size - 4} in line: $line" }
      Equation.parseCondition(arr.slice(4..6))
    } else {
      null
    }

    return Equation(
      target = "acc",
      expression = expression,
      condition = condition
    )
  }

  fun parseEquations(lines: List<String> = inputLines): List<Equation> =
    lines.filter { it.isNotBlank() }.map(::parseEquation)

  val equations: List<Equation> = parseEquations(inputLines)

  override fun solvePart1(): Long {
    val calculator = Calculator(equations, mapOf("acc" to 2026L))
    calculator.run()
    return calculator["acc"] ?: 0L
  }

  override fun solvePart2(): Long {
    val calculator = InverseCalculator(equations)
    val validInput =calculator.findValidInputs(2026)
    return validInput.sumOf { it.size }
  }
}
