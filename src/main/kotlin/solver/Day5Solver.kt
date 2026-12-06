package org.example.solver

class Day5Solver : Solver("day5") {

  sealed interface Instruction {
    data class Append(val a: Long) : Instruction
    data class Multiply(val a: Long) : Instruction
    data class Divide(val a: Long) : Instruction
    data class Replace(val a: Long, val b: Long) : Instruction
    data object Oct : Instruction
    data object Bksp : Instruction
  }

  fun parseInstructions(line: String): Array<Instruction> {
    if (line.isBlank()) return emptyArray()
    return line.trim()
      .split(' ')
      .map { it.trim() }
      .filter { it.isNotEmpty() }
      .map { token ->
        require(token.startsWith("[") && token.endsWith("]")) {
          "Invalid instruction token: $token"
        }
        val body = token.substring(1, token.length - 1)
        when {
          body == "oct" -> Instruction.Oct
          body == "bksp" -> Instruction.Bksp
          body.startsWith("*") -> Instruction.Multiply(body.drop(1).toLong())
          body.startsWith("/") -> Instruction.Divide(body.drop(1).toLong())
          "->" in body -> {
            val parts = body.split("->")
            require(parts.size == 2) { "Invalid replace instruction: $token" }
            Instruction.Replace(parts[0].toLong(), parts[1].toLong())
          }
          else -> {
            val a = body.toLongOrNull()
              ?: throw IllegalArgumentException("Unknown instruction: $token")
            Instruction.Append(a)
          }
        }
      }
      .toTypedArray()
  }

  fun apply(value: Long, instruction: Instruction): Long {
    return when (instruction) {
      is Instruction.Append -> append(value, instruction.a)
      is Instruction.Multiply -> multiply(value, instruction.a)
      is Instruction.Divide -> divide(value, instruction.a)
      is Instruction.Replace -> replace(value, instruction.a, instruction.b)
      Instruction.Oct -> oct(value)
      Instruction.Bksp -> bksp(value)
    }
  }

  fun append(value: Long, a: Long): Long {
    return if (value == 0L) a else "$value$a".toLong()
  }

  fun multiply(value: Long, a: Long): Long {
    return value * a
  }

  fun divide(value: Long, a: Long): Long {
    require(a != 0L) { "Cannot divide by zero" }
    return Math.floorDiv(value, a)
  }

  fun replace(value: Long, a: Long, b: Long): Long {
    return value.toString().replace(a.toString(), b.toString()).toLong()
  }

  fun oct(value: Long): Long {
    return value.toString(8).toLong()
  }

  fun bksp(value: Long): Long {
    return value / 10L
  }

  override fun solvePart1(): Long {
    val instructions = inputLines.firstOrNull { it.isNotBlank() }
      ?.let { parseInstructions(it) }
      ?: return 0L

    val finalRes = mutableSetOf<Long>()
    for (x in instructions) {
      for (y in instructions) {
        for (z in instructions) {
          var value = 0L
          value = apply(value, x)
          value = apply(value, y)
          value = apply(value, z)
          finalRes.add(value)
        }
      }
    }
    return finalRes.sum()
  }

  override fun solvePart2(): Long {
    val instructions = inputLines.firstOrNull { it.isNotBlank() }
      ?.let { parseInstructions(it) }
      ?: return 0L

    val finalRes = mutableSetOf<Long>()
    val stack = ArrayDeque<Long>()
    stack.addLast(0L)
    finalRes.add(0L)

    while (stack.isNotEmpty()) {
      val current = stack.removeLast()
      for (instruction in instructions) {
        val next = apply(current, instruction)
        if (next <= 9999L && finalRes.add(next)) {
          stack.addLast(next)
        }
      }
    }
    return finalRes.sum()
  }
}
