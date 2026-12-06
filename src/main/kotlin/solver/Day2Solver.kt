package org.example.solver

class Day2Solver : Solver("day2.txt") {
  val instruction = "roygbv"

  override fun solvePart1(): Long {
    val input = inputLines[0].trim()
    var start = 0
    var total = 0L

    for (ch in input) {
      val end = instruction.indexOf(ch)
      require(end != -1) { "Character '$ch' not found in instruction '$instruction'" }
      var diff = end - start
      if (diff < 1) {
        diff += instruction.length
      }
      total += diff
      start = end
    }

    return total
  }

  override fun solvePart2(): Long {
    val counts = inputLines[0].trim().groupingBy { it }.eachCount()
    var currLoc = 0
    var total = 0L

    for (loc in listOf(0) + (instruction.lastIndex downTo 1)) {
      val count = counts[instruction[loc]] ?: continue
      val diff = (loc - currLoc - 1).mod(instruction.length) + 1
      total += diff + (count - 1L) * instruction.length
      currLoc = loc
    }

    return total
  }


}
