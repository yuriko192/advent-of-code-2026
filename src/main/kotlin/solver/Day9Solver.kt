package org.example.solver

class Day9Solver : Solver("day9") {
  enum class Direction(val dRow: Int, val dCol: Int) {
    UP(-1, 0),
    DOWN(1, 0),
    LEFT(0, -1),
    RIGHT(0, 1);

    fun opposite(): Direction = when (this) {
      UP -> DOWN
      DOWN -> UP
      LEFT -> RIGHT
      RIGHT -> LEFT
    }
  }

  enum class Traces(
    val symbol: Char,
    val connections: Set<Direction>,
    val basePrintTime: Long
  ) {
    Obstruction('#', emptySet(), 0L),
    Damaged('.', emptySet(), 0L),
    Vertical('|', setOf(Direction.UP, Direction.DOWN), 2L),
    Horizontal('-', setOf(Direction.LEFT, Direction.RIGHT), 3L),
    CornerF('F', setOf(Direction.DOWN, Direction.RIGHT), 5L),
    Corner7('7', setOf(Direction.DOWN, Direction.LEFT), 7L),
    CornerL('L', setOf(Direction.UP, Direction.RIGHT), 11L),
    CornerJ('J', setOf(Direction.UP, Direction.LEFT), 13L);

    fun connectsTo(direction: Direction): Boolean = direction in connections

    companion object {
      val traceShapes: List<Traces> = entries.filter { it.connections.size == 2 }

      fun fromChar(ch: Char): Traces = when (ch) {
        '#' -> Obstruction
        '.' -> Damaged
        '|' -> Vertical
        '-' -> Horizontal
        'F' -> CornerF
        '7' -> Corner7
        'L' -> CornerL
        'J' -> CornerJ
        else -> throw IllegalArgumentException("Unknown trace character: '$ch'")
      }

      fun getPossible(
        required: Set<Direction>,
        possible: Set<Direction>
      ): List<Traces> {
        if (required.size > 2 || possible.size < 2) {
          return emptyList()
        }
        return traceShapes.filter { trace ->
          trace.connections.containsAll(required) &&
              possible.containsAll(trace.connections)
        }
      }
    }
  }

  fun parseLine(line: String): List<Traces> = line.map { Traces.fromChar(it) }

  fun parseGrid(lines: List<String>): List<List<Traces>> {
    val nonEmpty = lines.filter { it.isNotEmpty() }
    if (nonEmpty.isEmpty()) return emptyList()
    val width = nonEmpty.first().length
    return nonEmpty.mapIndexed { rowIndex, line ->
      require(line.length == width) {
        "Inconsistent row length at row $rowIndex: expected $width, got ${line.length}"
      }
      parseLine(line)
    }
  }

  fun calculateBoardPrintTime(board: List<List<Traces>>): Long {
    var total = 0L
    for (row in board.indices) {
      for (col in board[row].indices) {
        val positionFactor = 1L + row.toLong() + 1000L * col.toLong()
        total += board[row][col].basePrintTime * positionFactor
      }
    }
    return total
  }

  fun formatBoard(board: List<List<Traces>>): List<String> =
    board.map { row -> row.joinToString("") { it.symbol.toString() } }

  fun getTraceCandidate(
    board: List<List<Traces>>,
    row: Int,
    col: Int
  ): List<Traces> {
    val current = board[row][col]
    if (current != Traces.Damaged) {
      return if (current == Traces.Obstruction) emptyList() else listOf(current)
    }

    val requiredDirection = mutableSetOf<Direction>()
    val possibleDirection = mutableSetOf<Direction>()

    for (dir in Direction.entries) {
      val nr = row + dir.dRow
      val nc = col + dir.dCol
      val isOOB = nr < 0 || nr >= board.size || nc < 0 || nc >= board[nr].size
      if (isOOB) continue

      val neighbor = board[nr][nc]
      if (neighbor == Traces.Obstruction) {
        continue
      }

      if (neighbor == Traces.Damaged) {
        possibleDirection.add(dir)
        continue
      }

      if (neighbor.connectsTo(dir.opposite())) {
        requiredDirection.add(dir)
        possibleDirection.add(dir)
      }
    }

    return Traces.getPossible(requiredDirection, possibleDirection)
  }

  private fun getTraceCandidate(
    grid: Array<Array<Traces>>,
    row: Int,
    col: Int
  ): List<Traces> {
    val current = grid[row][col]
    if (current != Traces.Damaged) {
      return if (current == Traces.Obstruction) emptyList() else listOf(current)
    }

    val requiredDirection = mutableSetOf<Direction>()
    val possibleDirection = mutableSetOf<Direction>()

    for (dir in Direction.entries) {
      val nr = row + dir.dRow
      val nc = col + dir.dCol
      val isOOB = nr < 0 || nr >= grid.size || nc < 0 || nc >= grid[nr].size
      if (isOOB) continue

      val neighbor = grid[nr][nc]
      if (neighbor == Traces.Obstruction) continue
      if (neighbor == Traces.Damaged) {
        possibleDirection.add(dir)
        continue
      }
      if (neighbor.connectsTo(dir.opposite())) {
        requiredDirection.add(dir)
        possibleDirection.add(dir)
      }
    }

    return Traces.getPossible(requiredDirection, possibleDirection)
  }

  fun fixDamagedCells(board: List<List<Traces>>): List<List<Traces>> {
    if (board.isEmpty()) return board
    val grid = board.map { it.toMutableList() }

    do {
      var changed = false
      for (row in grid.indices) {
        for (col in grid[row].indices) {
          if (grid[row][col] != Traces.Damaged) continue
          val candidate = getTraceCandidate(grid, row, col)
          if (candidate.size == 1) {
            grid[row][col] = candidate[0]
            changed = true
          }
        }
      }
    } while (changed)

    return grid.map { it.toList() }
  }

  val board: List<List<Traces>> = fixDamagedCells(parseGrid(inputLines))

  private class Dsu(private val rows: Int, private val cols: Int) {
    constructor(n: Int) : this(1, n)

    // Non-negative value = parent index; negative value (-size) = root with component size
    private val parent = IntArray(rows * cols) { -1 }
    private val damaged = BooleanArray(rows * cols)

    private fun index(row: Int, col: Int): Int = row * cols + col

    fun find(x: Int): Int {
      var cur = x
      while (parent[cur] >= 0) {
        cur = parent[cur]
      }
      return cur
    }

    fun find(row: Int, col: Int): Int = find(index(row, col))

    operator fun get(x: Int): Int = find(x)

    operator fun get(row: Int, col: Int): Int = find(row, col)

    fun componentSize(x: Int): Int = -parent[find(x)]

    fun componentSize(row: Int, col: Int): Int = componentSize(index(row, col))

    fun hasDamaged(x: Int): Boolean = damaged[find(x)]

    fun hasDamaged(row: Int, col: Int): Boolean = hasDamaged(index(row, col))

    fun markDamaged(x: Int) {
      damaged[find(x)] = true
    }

    fun markDamaged(row: Int, col: Int) = markDamaged(index(row, col))

    fun union(a: Int, b: Int) {
      require(parent[a] < 0 && parent[b] < 0) { "union expects root indices" }
      if (a == b) return
      var ra = a
      var rb = b
      if (parent[ra] > parent[rb]) {
        val tmp = ra
        ra = rb
        rb = tmp
      }
      parent[ra] += parent[rb]
      parent[rb] = ra
      damaged[ra] = damaged[ra] || damaged[rb]
    }
  }

  private enum class PruneResult { NO_CHANGE, CHANGED, CONTRADICTION }

  private fun deduceNeighborConnections(
    grid: Array<Array<Traces>>,
    candidates: Array<Array<List<Traces>>>,
    queue: ArrayDeque<Pair<Int, Int>>,
    inQueue: Array<BooleanArray>
  ): Boolean {
    val rows = grid.size
    val cols = grid[0].size

    while (queue.isNotEmpty()) {
      val (row, col) = queue.removeFirst()
      inQueue[row][col] = false

      val trace = grid[row][col]
      if (trace == Traces.Damaged || trace == Traces.Obstruction) continue

      for (dir in Direction.entries) {
        val nr = row + dir.dRow
        val nc = col + dir.dCol
        val mustConnect = dir in trace.connections
        val isOOB = nr < 0 || nr >= rows || nc < 0 || nc >= cols
        if (isOOB) {
          if (mustConnect) return false
          continue
        }

        val neighbor = grid[nr][nc]
        val opposite = dir.opposite()
        if (neighbor != Traces.Damaged) {
          val matches = (opposite in neighbor.connections) == mustConnect
          if (!matches) return false
          continue
        }

        val currentCandidates = candidates[nr][nc]
        val narrowed = currentCandidates.filter { candidate ->
          (opposite in candidate.connections) == mustConnect
        }
        if (narrowed.isEmpty()) return false

        if (narrowed.size < currentCandidates.size) {
          candidates[nr][nc] = narrowed
          if (narrowed.size == 1) {
            grid[nr][nc] = narrowed[0]
            if (!inQueue[nr][nc]) {
              inQueue[nr][nc] = true
              queue.addLast(nr to nc)
            }
          }
        }
      }
    }
    return true
  }

  private fun neighborConnectsBack(
    grid: Array<Array<Traces>>,
    row: Int,
    col: Int,
    dir: Direction,
    candidates: Array<Array<List<Traces>>>? = null
  ): Boolean {
    val nr = row + dir.dRow
    val nc = col + dir.dCol
    val isOOB = nr < 0 || nr >= grid.size || nc < 0 || nc >= grid[nr].size
    if (isOOB) return false

    val neighbor = grid[nr][nc]
    val opposite = dir.opposite()
    if (neighbor == Traces.Damaged) {
      return candidates != null && candidates[nr][nc].any { opposite in it.connections }
    }
    return neighbor != Traces.Obstruction && neighbor.connectsTo(opposite)
  }

  private fun prunePrematureLoops(
    grid: Array<Array<Traces>>,
    candidates: Array<Array<List<Traces>>>,
    queue: ArrayDeque<Pair<Int, Int>>,
    inQueue: Array<BooleanArray>
  ): PruneResult {
    val rows = grid.size
    val cols = grid[0].size
    val dsu = Dsu(rows, cols)
    var totalTraceTiles = 0

    for (row in 0 until rows) {
      for (col in 0 until cols) {
        val trace = grid[row][col]
        if (trace == Traces.Obstruction) continue
        totalTraceTiles++
        if (trace == Traces.Damaged) {
          dsu.markDamaged(row, col)
        }
      }
    }
    if (totalTraceTiles == 0) return PruneResult.NO_CHANGE

    for (row in 0 until rows) {
      for (col in 0 until cols) {
        val trace = grid[row][col]
        if (trace == Traces.Damaged || trace == Traces.Obstruction) continue

        for (dir in trace.connections) {
          if (!neighborConnectsBack(grid, row, col, dir, candidates)) {
            return PruneResult.CONTRADICTION
          }
          dsu.union(dsu[row, col], dsu[row + dir.dRow, col + dir.dCol])
        }
      }
    }

    for (row in 0 until rows) {
      for (col in 0 until cols) {
        if (grid[row][col] == Traces.Obstruction) continue
        val root = dsu[row, col]
        val isClosedSubtour = !dsu.hasDamaged(root) && dsu.componentSize(root) < totalTraceTiles
        if (isClosedSubtour) return PruneResult.CONTRADICTION
      }
    }

    var changed = false
    for (row in 0 until rows) {
      for (col in 0 until cols) {
        if (grid[row][col] != Traces.Damaged) continue

        val rIdx = dsu[row, col]
        val required = Direction.entries.filterTo(mutableSetOf()) { dir ->
          neighborConnectsBack(grid, row, col, dir)
        }

        val currentCandidates = candidates[row][col]
        val surviving = currentCandidates.filter { trace ->
          val dirs = trace.connections.toList()
          val d1 = dirs[0]
          val d2 = dirs[1]
          val r1 = dsu[row + d1.dRow, col + d1.dCol]
          val r2 = dsu[row + d2.dRow, col + d2.dCol]

          val closesPrematureLoop = when {
            d1 !in required && d2 !in required ->
              r1 == r2 && dsu.componentSize(r1) + 1 < totalTraceTiles
            d1 in required && d2 !in required ->
              r2 == rIdx && dsu.componentSize(rIdx) < totalTraceTiles
            d2 in required && d1 !in required ->
              r1 == rIdx && dsu.componentSize(rIdx) < totalTraceTiles
            else -> false
          }
          !closesPrematureLoop
        }

        if (surviving.isEmpty()) return PruneResult.CONTRADICTION
        if (surviving.size < currentCandidates.size) {
          changed = true
          candidates[row][col] = surviving
          if (surviving.size == 1) {
            grid[row][col] = surviving[0]
            if (!inQueue[row][col]) {
              inQueue[row][col] = true
              queue.addLast(row to col)
            }
          }
        }
      }
    }

    return if (changed) PruneResult.CHANGED else PruneResult.NO_CHANGE
  }

  private fun getForcedCellCandidate(
    grid: Array<Array<Traces>>
  ): Array<Array<List<Traces>>>? {
    val rows = grid.size
    if (rows == 0 || grid[0].isEmpty()) return emptyArray()
    val cols = grid[0].size

    val candidates = Array(rows) { r ->
      Array(cols) { c -> getTraceCandidate(grid, r, c) }
    }
    val queue = ArrayDeque<Pair<Int, Int>>()
    val inQueue = Array(rows) { BooleanArray(cols) }

    for (row in 0 until rows) {
      for (col in 0 until cols) {
        if (grid[row][col] == Traces.Damaged) {
          val cellCandidates = candidates[row][col]
          if (cellCandidates.isEmpty()) return null
          if (cellCandidates.size == 1) {
            grid[row][col] = cellCandidates[0]
            inQueue[row][col] = true
            queue.addLast(row to col)
          }
        }
      }
    }

    while (true) {
      if (!deduceNeighborConnections(grid, candidates, queue, inQueue)) return null
      val pruneResult = prunePrematureLoops(grid, candidates, queue, inQueue)
      if (pruneResult == PruneResult.CONTRADICTION) return null
      if (pruneResult == PruneResult.NO_CHANGE) break
    }
    return candidates
  }

  private fun getBestCandidate(
    grid: Array<Array<Traces>>,
    candidates: Array<Array<List<Traces>>>
  ): Triple<Int, Int, List<Traces>>? {
    var best: Triple<Int, Int, List<Traces>>? = null
    for (row in grid.indices) {
      for (col in grid[row].indices) {
        if (grid[row][col] != Traces.Damaged) continue
        val cellCandidates = candidates[row][col]
        if (best == null || cellCandidates.size < best.third.size) {
          best = Triple(row, col, cellCandidates)
          if (cellCandidates.size <= 1) return best
        }
      }
    }
    return best
  }

  private fun backtrackSolution(
    grid: Array<Array<Traces>>
  ): Array<Array<Traces>>? {
    val candidates = getForcedCellCandidate(grid) ?: return null
    val next = getBestCandidate(grid, candidates)
      ?: return if (isSingleClosedCircuit(grid)) grid else null

    val (row, col, cellCandidates) = next
    for (choice in cellCandidates) {
      val nextGrid = Array(grid.size) { r -> grid[r].clone() }
      nextGrid[row][col] = choice

      val solved = backtrackSolution(nextGrid)
      if (solved != null) return solved
    }
    return null
  }

  private fun isSingleClosedCircuit(grid: Array<Array<Traces>>): Boolean {
    if (grid.isEmpty()) return true
    val rows = grid.size
    val cols = grid[0].size
    var totalTraceTiles = 0
    var startRow = -1
    var startCol = -1

    for (row in 0 until rows) {
      for (col in 0 until cols) {
        val trace = grid[row][col]
        if (trace == Traces.Damaged) return false
        if (trace == Traces.Obstruction) continue

        totalTraceTiles++
        if (startRow == -1) {
          startRow = row
          startCol = col
        }
        for (dir in trace.connections) {
          if (!neighborConnectsBack(grid, row, col, dir)) {
            return false
          }
        }
      }
    }

    if (totalTraceTiles == 0) return true

    val visited = Array(rows) { BooleanArray(cols) }
    val queue = ArrayDeque<Pair<Int, Int>>()
    visited[startRow][startCol] = true
    queue.addLast(startRow to startCol)
    var visitedCount = 0

    while (queue.isNotEmpty()) {
      val (r, c) = queue.removeFirst()
      visitedCount++
      for (dir in grid[r][c].connections) {
        val nr = r + dir.dRow
        val nc = c + dir.dCol
        if (!visited[nr][nc]) {
          visited[nr][nc] = true
          queue.addLast(nr to nc)
        }
      }
    }

    return visitedCount == totalTraceTiles
  }

  fun isSingleClosedCircuit(board: List<List<Traces>>): Boolean =
    isSingleClosedCircuit(Array(board.size) { r -> board[r].toTypedArray() })

  fun solveCircuit(board: List<List<Traces>> = this.board): List<List<Traces>> {
    if (board.isEmpty()) return board
    val grid = Array(board.size) { r -> Array(board[r].size) { c -> board[r][c] } }
    val solved = backtrackSolution(grid)
      ?: error("Board has no valid single closed circuit")
    return solved.map { it.toList() }
  }

  override fun solvePart1(): Long {
    return calculateBoardPrintTime(board)
  }

  override fun solvePart2(): Long {
    return calculateBoardPrintTime(solveCircuit(board))
  }
}
