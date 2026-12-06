package org.example.solver

class Day4Solver : Solver("day4") {

  private fun check(arr: List<Char>, input: String): Boolean {
    val window = arr.toCharArray()
    for (i in input.indices) {
      val wIdx = i % window.size
      val ch = input[i]
      if (ch == '?') continue
      if (window[wIdx] == '?') {
        window[wIdx] = ch
      } else if (window[wIdx] != ch) {
        return false
      }
    }
    return true
  }

  private fun solveLine(line: String): Long {
    val input = line.trim('?')
    if (input.isEmpty()) return 1L

    var count = 1L
    val arr = mutableListOf<Char>()
    for (ch in input) {
      arr.add(ch)
      if (check(arr, input)) {
        break
      } else {
        count += 1L
      }
    }
    return count
  }

  override fun solvePart1(): Long {
    return inputLines
      .filter { it.isNotEmpty() }
      .sumOf { solveLine(it) }
  }

  override fun solvePart2(): Long {
    val combined = inputLines.joinToString("")
    return solveLine(combined)
  }


}
