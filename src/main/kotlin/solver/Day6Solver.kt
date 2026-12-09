package org.example.solver

import kotlin.random.Random

class Day6Solver : Solver("day6") {
  /** Anchor nodes and the (row, col) each must land on once the grid is oriented. */
  val anchors = listOf(
    Triple(1L, 47, 30),
    Triple(2L, 29, 59),
    Triple(3L, 56, 35)
  )

  fun parseGraph(lines: List<String>): Map<Long, Set<Long>> {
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

  fun longestDistance(graph: Map<Long, Set<Long>>, start: Long): Int {
    val visited = mutableSetOf(start)
    val queue = ArrayDeque<Pair<Long, Int>>()
    queue.addLast(start to 0)
    var maxDistance = 0

    while (queue.isNotEmpty()) {
      val (current, dist) = queue.removeFirst()
      if (dist > maxDistance) {
        maxDistance = dist
      }
      for (neighbor in graph[current].orEmpty()) {
        if (visited.add(neighbor)) {
          queue.addLast(neighbor to dist + 1)
        }
      }
    }
    return maxDistance
  }

  fun findCenter(graph: Map<Long, Set<Long>>): Long {
    var center: Long? = null
    var minMaxDist = Int.MAX_VALUE

    for (node in graph.keys) {
      val distance = longestDistance(graph, node)
      if (distance < minMaxDist) {
        center = node
        minMaxDist = distance
      }
    }
    return center ?: 0L
  }

  fun findCorners(graph: Map<Long, Set<Long>>): List<Long> {
    return graph.filterValues { it.size == 2 }.keys.toList()
  }

  fun shortestPath(graph: Map<Long, Set<Long>>, start: Long, end: Long): List<Long> {
    if (start == end) return listOf(start)
    val parent = mutableMapOf<Long, Long?>()
    parent[start] = null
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

  fun constructGrid(graph: Map<Long, Set<Long>>, random: Random = Random.Default): Array<LongArray> {
    val corners = findCorners(graph)
    require(corners.size == 4) { "Expected 4 corners, found ${corners.size}" }

    val firstCorner = corners[0]
    val cornerA = corners[1]
    val cornerB = corners[2]

    val pathA = shortestPath(graph, firstCorner, cornerA)
    val pathB = shortestPath(graph, firstCorner, cornerB)
    val firstRow = if (pathA.size - 1 <= pathB.size - 1) pathA else pathB

    val grid = mutableListOf(firstRow)
    val visited = firstRow.toMutableSet()

    while (true) {
      val prevRow = grid.last()
      val nextFirst = graph[prevRow[0]].orEmpty().firstOrNull { it !in visited } ?: break
      val currentRow = mutableListOf(nextFirst)
      visited.add(nextFirst)

      for (col in 1 until prevRow.size) {
        val above = prevRow[col]
        val left = currentRow[col - 1]
        val leftNeighbors = graph[left].orEmpty()
        val nextNode = graph[above].orEmpty().firstOrNull { it !in visited && it in leftNeighbors }
          ?: error("Could not find next grid node at row ${grid.size}, col $col")
        currentRow.add(nextNode)
        visited.add(nextNode)
      }
      grid.add(currentRow)
    }

    return Array(grid.size) { r -> grid[r].toLongArray() }
  }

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

    fun rotate(): OrientedGrid = copy(rotations = (rotations + 1) % 4)

    fun flip(): OrientedGrid = copy(rotations = 0, flipped = !flipped)
  }

  data class AlignedGrid(
    val grid: OrientedGrid,
    val rowOffset: Int,
    val colOffset: Int
  )


  fun findOffset(grid: OrientedGrid): Pair<Int, Int>? {
    val targetNodes = anchors.map { it.first }.toSet()
    val positions = mutableMapOf<Long, Pair<Int, Int>>()

    for (r in 0 until grid.rows) {
      for (c in 0 until grid.cols) {
        val value = grid[r, c]
        if (value in targetNodes) {
          positions[value] = r to c
        }
      }
    }
    if (positions.size != anchors.size) return null

    val offsets = anchors.map { (node, targetRow, targetCol) ->
      val (r, c) = positions.getValue(node)
      (targetRow - r) to (targetCol - c)
    }
    return if (offsets.distinct().size == 1) offsets.first() else null
  }

  fun isAligned(grid: OrientedGrid): Boolean = findOffset(grid) != null

  fun orientGrid(grid: Array<LongArray>): AlignedGrid {
    var current = OrientedGrid(grid)
    var rotations = 0
    var flipped = false

    while (true) {
      val offset = findOffset(current)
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
    val graph = parseGraph(inputLines)
    return findCenter(graph)
  }

  override fun solvePart2(): Long {
    val graph = parseGraph(inputLines)
    val aligned = orientGrid(constructGrid(graph))
    val grid = aligned.grid

    for (r in 0 until grid.rows) {
      val line = (0 until grid.cols).joinToString(" ") { c ->
        grid[r, c].toString().padStart(4)
      }
      println(line)
    }

    for (r in 0 until grid.rows) {
      for (c in 0 until grid.cols) {
        if (grid[r, c] == 2026L) {
          println("Node 2026 location: ${r + aligned.rowOffset},${c + aligned.colOffset} (0-indexed: $r,$c)")
        }
      }
    }
    return 0L
  }
}
