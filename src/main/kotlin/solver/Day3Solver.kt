package org.example.solver

class Day3Solver : Solver("day3") {

  override fun solvePart1(): Long {
    val lines = inputLines.filter { it.isNotEmpty() }
    var total = 0L

    for (y in lines.indices) {
      val line = lines[y]
      for (x in line.indices) {
        if (line[x] != '#') continue
        for (x2 in (x + 1) until line.length) {
          if (line[x2] != '#') continue
          val diff = x2 - x
          val y2 = y + diff
          if (y2 >= lines.size) break
          val bottomLine = lines[y2]
          if (x2 < bottomLine.length && bottomLine[x] == '#' && bottomLine[x2] == '#') {
            total += 1
          }
        }
      }
    }

    return total
  }

  override fun solvePart2(): Long {
    val lines = inputLines.filter { it.isNotEmpty() }
    var total = 0L

    for (y in lines.indices) {
      val line = lines[y]
      for (x in line.indices) {
        if (line[x] != '#') continue
        for (y2 in y until lines.size) {
          val dy = y2 - y
          val x3 = x - dy
          if (x3 < 0) break
          val line2 = lines[y2]
          for (x2 in (x + 1) until line2.length) {
            if (line2[x2] != '#') continue
            val dx = x2 - x
            val y3 = y + dx
            val y4 = y2 + dx
            if (y4 >= lines.size) break
            val x4 = x2 - dy
            if (x3 < lines[y3].length && x4 < lines[y4].length &&
              lines[y3][x3] == '#' && lines[y4][x4] == '#'
            ) {
              total += 1
            }
          }
        }
      }
    }

    return total
  }


}
