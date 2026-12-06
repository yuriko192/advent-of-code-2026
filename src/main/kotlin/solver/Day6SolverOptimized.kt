package org.example.solver

import kotlin.random.Random

class Day6SolverOptimized(random: Random = Random.Default) : Solver("day6") {
  private val anchors = listOf(
    Triple(1L, 47, 30),
    Triple(2L, 29, 59),
    Triple(3L, 56, 35)
  )

  data class OrientedGrid(
    private val grid: Array<LongArray>,
    val rotations: Int = 0,
    val flipped: Boolean = false
  ) {
    val rows: Int
      get() = if (rotations % 2 == 0) grid.size else grid[0].size

    val cols: Int
      get() = if (rotations % 2 == 0) grid[0].size else grid.size

    operator fun get(r: Int, c: Int): Long {
      val h = grid.size
      val w = grid[0].size
      val (br, bc) = when (rotations % 4) {
        0 -> r to c
        1 -> (h - 1 - c) to r
        2 -> (h - 1 - r) to (w - 1 - c)
        else -> c to (w - 1 - r)
      }
      val finalC = if (flipped) w - 1 - bc else bc
      return grid[br][finalC]
    }

    fun locate(br: Int, bc: Int): Pair<Int, Int> {
      val h = grid.size
      val w = grid[0].size
      val y0 = if (flipped) w - 1 - bc else bc
      return when (rotations % 4) {
        0 -> br to y0
        1 -> y0 to (h - 1 - br)
        2 -> (h - 1 - br) to (w - 1 - y0)
        else -> (w - 1 - y0) to br
      }
    }

    fun locateValue(target: Long): Pair<Int, Int>? {
      for (br in grid.indices) {
        val row = grid[br]
        for (bc in row.indices) {
          if (row[bc] == target) {
            return locate(br, bc)
          }
        }
      }
      return null
    }

    fun rotate(): OrientedGrid = copy(rotations = (rotations + 1) % 4)

    fun flip(): OrientedGrid = copy(rotations = 0, flipped = !flipped)
  }

  data class AlignedGrid(
    val grid: OrientedGrid,
    val rowOffset: Int,
    val colOffset: Int
  )


  val grid: OrientedGrid
  val rowOffset: Int
  val colOffset: Int

  init {
    val graph = parseGraph(inputLines)
    val aligned = orientGrid(constructGrid(graph, random))
    grid = aligned.grid
    rowOffset = aligned.rowOffset
    colOffset = aligned.colOffset
  }

  private fun parseGraph(lines: List<String>): Map<Long, Set<Long>> {
    val graph = mutableMapOf<Long, MutableSet<Long>>()
    for (line in lines) {
      if (line.isBlank()) continue
      val parts = line.trim().split("-", limit = 2)
      require(parts.size == 2) { "Invalid graph line: $line" }
      val x = parts[0].trim().toLong()
      val arrY = parts[1].split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { it.toLong() }

      val xNeighbors = graph.getOrPut(x) { mutableSetOf() }
      for (y in arrY) {
        xNeighbors.add(y)
        graph.getOrPut(y) { mutableSetOf() }.add(x)
      }
    }
    return graph
  }

  private fun getPath(graph: Map<Long, Set<Long>>, start: Long, end: Long): List<Long> {
    if (start == end) return listOf(start)
    val parent = mutableMapOf<Long, Long?>(start to null)
    val queue = ArrayDeque<Long>()
    queue.addLast(start)

    while (queue.isNotEmpty()) {
      val current = queue.removeFirst()
      if (current == end) {
        val path = mutableListOf<Long>()
        var node: Long? = end
        while (node != null) {
          path.add(node)
          node = parent[node]
        }
        return path.reversed()
      }
      for (neighbor in graph[current].orEmpty()) {
        if (neighbor !in parent) {
          parent[neighbor] = current
          queue.addLast(neighbor)
        }
      }
    }
    error("No path found from $start to $end")
  }

  private fun constructGrid(graph: Map<Long, Set<Long>>, random: Random): Array<LongArray> {
    val corners = graph.filterValues { it.size == 2 }.keys.toList()
    require(corners.size >= 3) { "Expected at least 3 corners, found ${corners.size}" }

    val shuffledCorners = corners.shuffled(random)
    val firstCorner = shuffledCorners[0]
    val cornerA = shuffledCorners[1]
    val cornerB = shuffledCorners[2]

    val pathA = getPath(graph, firstCorner, cornerA)
    val pathB = getPath(graph, firstCorner, cornerB)
    val firstRow = if (pathA.size - 1 <= pathB.size - 1) pathA else pathB

    val rows = mutableListOf(firstRow)
    val visited = firstRow.toMutableSet()

    while (true) {
      val prevRow = rows.last()
      val nextFirst = graph[prevRow[0]].orEmpty().firstOrNull { it !in visited } ?: break
      val currentRow = mutableListOf(nextFirst)
      visited.add(nextFirst)

      for (col in 1 until prevRow.size) {
        val above = prevRow[col]
        val leftNeighbors = graph[currentRow[col - 1]].orEmpty()
        val nextNode = graph[above].orEmpty().firstOrNull { it !in visited && it in leftNeighbors }
          ?: error("Could not find next grid node at row ${rows.size}, col $col")
        currentRow.add(nextNode)
        visited.add(nextNode)
      }
      rows.add(currentRow)
    }

    return Array(rows.size) { r -> rows[r].toLongArray() }
  }

  private fun findRawPositions(
    rawGrid: Array<LongArray>,
    targets: Set<Long>
  ): Map<Long, Pair<Int, Int>> {
    val positions = mutableMapOf<Long, Pair<Int, Int>>()
    for (br in rawGrid.indices) {
      val row = rawGrid[br]
      for (bc in row.indices) {
        val value = row[bc]
        if (value in targets) {
          positions[value] = br to bc
          if (positions.size == targets.size) return positions
        }
      }
    }
    return positions
  }

  private fun findOffset(
    grid: OrientedGrid,
    rawPositions: Map<Long, Pair<Int, Int>>
  ): Pair<Int, Int>? {
    if (rawPositions.size != anchors.size) return null

    val offsets = anchors.map { (node, targetRow, targetCol) ->
      val (br, bc) = rawPositions.getValue(node)
      val (r, c) = grid.locate(br, bc)
      (targetRow - r) to (targetCol - c)
    }
    return if (offsets.distinct().size == 1) offsets.first() else null
  }

  private fun orientGrid(grid: Array<LongArray>): AlignedGrid {
    val rawPositions = findRawPositions(grid, anchors.map { it.first }.toSet())
    var current = OrientedGrid(grid)
    var rotations = 0
    var flipped = false

    while (true) {
      val offset = findOffset(current, rawPositions)
      if (offset != null) {
        return AlignedGrid(current, offset.first, offset.second)
      }
      if (rotations < 3) {
        current = current.rotate()
        rotations++
      } else {
        check(!flipped) { "Could not align grid with any rotation or flip" }
        current = current.flip()
        flipped = true
        rotations = 0
      }
    }
  }

  override fun solvePart1(): Long {
    return grid[grid.rows / 2, grid.cols / 2]
  }

  override fun solvePart2(): Long {
    for (r in 0 until grid.rows) {
      val line = (0 until grid.cols).joinToString(" ") { c ->
        grid[r, c].toString().padStart(4)
      }
      println(line)
    }

    val (r, c) = grid.locateValue(2026L) ?: error("Node 2026 not found in grid")
    println("Node 2026 location: ${r + rowOffset},${c + colOffset} (0-indexed: $r,$c)")
    return 0L
  }
}
