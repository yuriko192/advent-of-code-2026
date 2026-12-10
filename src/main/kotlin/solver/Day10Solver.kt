package org.example.solver

import java.util.PriorityQueue
import kotlin.math.abs

class Day10Solver : Solver("day10") {
  enum class Direction(val dRow: Int, val dCol: Int) {
    UP(-1, 0),
    DOWN(1, 0),
    LEFT(0, -1),
    RIGHT(0, 1)
  }

  enum class Tile(val symbol: Char) {
    Crystal('#'),
    Path('.'),
    Shelter('S');

    val isWalkable: Boolean
      get() = this != Crystal
  }

  data class Position(val row: Int, val col: Int)

  data class Maze(
    val map: List<List<Tile>>,
    val robots: List<Position>,
    val shelters: List<Position>
  ) {
    val rows: Int get() = map.size
    val cols: Int get() = if (map.isEmpty()) 0 else map[0].size

    operator fun get(pos: Position): Tile = map[pos.row][pos.col]

    fun inBounds(row: Int, col: Int): Boolean =
      row in 0 until rows && col in 0 until cols

    fun isWalkable(row: Int, col: Int): Boolean =
      inBounds(row, col) && map[row][col].isWalkable

    fun step(row: Int, col: Int, direction: Direction): Position {
      val nr = row + direction.dRow
      val nc = col + direction.dCol
      return if (isWalkable(nr, nc)) Position(nr, nc) else Position(row, col)
    }

    fun step(pos: Position, direction: Direction): Position =
      step(pos.row, pos.col, direction)
  }

  data class Assignment(
    val pairs: List<Pair<Position, Position>>,
    val totalMovement: Long
  )

  private data class SearchNode(
    val row: Int,
    val col: Int,
    val g: Int,
    val f: Int
  )

  private data class MazePlan(
    val assignment: Assignment,
    val goalDistMaps: List<IntArray>
  )

  private val planCache = HashMap<Maze, MazePlan?>()

  fun parseMaze(lines: List<String>): Maze {
    require(lines.isNotEmpty()) { "Maze must not be empty" }
    val width = lines.first().length
    require(width > 0) { "Maze rows must not be empty" }

    val robots = mutableListOf<Position>()
    val shelters = mutableListOf<Position>()

    val map = lines.mapIndexed { rowIndex, line ->
      require(line.length == width) {
        "Inconsistent row length at row $rowIndex: expected $width, got ${line.length}"
      }
      line.mapIndexed { colIndex, ch ->
        when (ch) {
          '#' -> Tile.Crystal
          '.' -> Tile.Path
          '@' -> {
            robots.add(Position(rowIndex, colIndex))
            Tile.Path
          }
          'S' -> {
            shelters.add(Position(rowIndex, colIndex))
            Tile.Shelter
          }
          else -> throw IllegalArgumentException(
            "Unknown maze character '$ch' at row $rowIndex, col $colIndex"
          )
        }
      }
    }

    return Maze(
      map = map,
      robots = robots,
      shelters = shelters
    )
  }

  fun parseMazes(lines: List<String> = inputLines): Array<Maze> {
    val mazes = mutableListOf<Maze>()
    val currentBlock = mutableListOf<String>()

    for (line in lines) {
      if (line.isBlank()) {
        if (currentBlock.isNotEmpty()) {
          mazes.add(parseMaze(currentBlock))
          currentBlock.clear()
        }
      } else {
        currentBlock.add(line)
      }
    }
    if (currentBlock.isNotEmpty()) {
      mazes.add(parseMaze(currentBlock))
    }

    return mazes.toTypedArray()
  }

  fun formatMaze(maze: Maze): List<String> {
    val robotSet = maze.robots.toSet()
    return maze.map.mapIndexed { rowIndex, row ->
      buildString(row.size) {
        for (colIndex in row.indices) {
          if (Position(rowIndex, colIndex) in robotSet) {
            append('@')
          } else {
            append(row[colIndex].symbol)
          }
        }
      }
    }
  }

  fun aStarPath(maze: Maze, start: Position, goal: Position): List<Position>? {
    if (!maze.isWalkable(start.row, start.col) || !maze.isWalkable(goal.row, goal.col)) {
      return null
    }
    if (start == goal) {
      return listOf(start)
    }

    val rows = maze.rows
    val cols = maze.cols
    val totalCells = rows * cols
    val gScore = IntArray(totalCells) { Int.MAX_VALUE }
    val parent = IntArray(totalCells) { -1 }
    val closed = BooleanArray(totalCells)

    fun index(row: Int, col: Int): Int = row * cols + col
    fun heuristic(row: Int, col: Int): Int = abs(row - goal.row) + abs(col - goal.col)

    val startIdx = index(start.row, start.col)
    gScore[startIdx] = 0

    val queue = PriorityQueue<SearchNode>(
      compareBy<SearchNode> { it.f }.thenBy { it.f - it.g }
    )
    queue.add(SearchNode(start.row, start.col, 0, heuristic(start.row, start.col)))

    while (queue.isNotEmpty()) {
      val current = queue.poll()
      val currentIdx = index(current.row, current.col)
      if (closed[currentIdx]) continue
      closed[currentIdx] = true

      if (current.row == goal.row && current.col == goal.col) {
        val path = ArrayList<Position>(current.g + 1)
        var traceIdx = currentIdx
        while (traceIdx != -1) {
          path.add(Position(traceIdx / cols, traceIdx % cols))
          traceIdx = parent[traceIdx]
        }
        path.reverse()
        return path
      }

      for (dir in Direction.entries) {
        val nr = current.row + dir.dRow
        val nc = current.col + dir.dCol
        if (!maze.isWalkable(nr, nc)) continue

        val nextIdx = index(nr, nc)
        if (closed[nextIdx]) continue

        val tentativeG = current.g + 1
        if (tentativeG < gScore[nextIdx]) {
          gScore[nextIdx] = tentativeG
          parent[nextIdx] = currentIdx
          val f = tentativeG + heuristic(nr, nc)
          queue.add(SearchNode(nr, nc, tentativeG, f))
        }
      }
    }

    return null
  }

  fun aStarDistance(maze: Maze, start: Position, goal: Position): Long? {
    return aStarPath(maze, start, goal)?.let { (it.size - 1).toLong() }
  }

  private fun distancesFromGoal(maze: Maze, goal: Position): IntArray {
    val rows = maze.rows
    val cols = maze.cols
    val dist = IntArray(rows * cols) { -1 }
    if (!maze.isWalkable(goal.row, goal.col)) return dist

    val queue = ArrayDeque<Int>()
    val startIdx = goal.row * cols + goal.col
    dist[startIdx] = 0
    queue.addLast(startIdx)

    while (queue.isNotEmpty()) {
      val idx = queue.removeFirst()
      val r = idx / cols
      val c = idx % cols
      val nextDist = dist[idx] + 1
      for (dir in Direction.entries) {
        val nr = r + dir.dRow
        val nc = c + dir.dCol
        if (!maze.isWalkable(nr, nc)) continue
        val nextIdx = nr * cols + nc
        if (dist[nextIdx] == -1) {
          dist[nextIdx] = nextDist
          queue.addLast(nextIdx)
        }
      }
    }
    return dist
  }

  private fun distancesFromShelters(maze: Maze): List<IntArray> =
    maze.shelters.map { shelter -> distancesFromGoal(maze, shelter) }

  private fun distanceMatrix(maze: Maze, shelterDistMaps: List<IntArray>): List<List<Long?>> {
    val cols = maze.cols
    return maze.robots.map { robot ->
      val robotIdx = robot.row * cols + robot.col
      shelterDistMaps.map { distMap ->
        val d = distMap[robotIdx]
        if (d < 0) null else d.toLong()
      }
    }
  }

  fun computeRobotShelterDistances(maze: Maze): List<List<Long?>> =
    distanceMatrix(maze, distancesFromShelters(maze))

  private fun buildMazePlan(maze: Maze): MazePlan? {
    synchronized(planCache) {
      if (maze in planCache) return planCache[maze]
    }

    val n = maze.robots.size
    val m = maze.shelters.size
    val plan = when {
      n == 0 -> MazePlan(Assignment(emptyList(), 0L), emptyList())
      n > m -> null
      else -> {
        val shelterDistMaps = distancesFromShelters(maze)
        val distances = distanceMatrix(maze, shelterDistMaps)
        var maxFiniteCost = 0L
        for (row in distances) {
          for (dist in row) {
            if (dist != null && dist > maxFiniteCost) {
              maxFiniteCost = dist
            }
          }
        }
        val inf = (maxFiniteCost + 1L) * n.toLong() + 1L

        val u = LongArray(n + 1)
        val v = LongArray(m + 1)
        val p = IntArray(m + 1)
        val way = IntArray(m + 1)

        for (i in 1..n) {
          p[0] = i
          var j0 = 0
          val minv = LongArray(m + 1) { Long.MAX_VALUE }
          val used = BooleanArray(m + 1)
          do {
            used[j0] = true
            val i0 = p[j0]
            var delta = Long.MAX_VALUE
            var j1 = 0
            for (j in 1..m) {
              if (!used[j]) {
                val edgeCost = distances[i0 - 1][j - 1] ?: inf
                val cur = edgeCost - u[i0] - v[j]
                if (cur < minv[j]) {
                  minv[j] = cur
                  way[j] = j0
                }
                if (minv[j] < delta) {
                  delta = minv[j]
                  j1 = j
                }
              }
            }
            for (j in 0..m) {
              if (used[j]) {
                u[p[j]] += delta
                v[j] -= delta
              } else {
                minv[j] -= delta
              }
            }
            j0 = j1
          } while (p[j0] != 0)
          do {
            val j1 = way[j0]
            p[j0] = p[j1]
            j0 = j1
          } while (j0 != 0)
        }

        val shelterForRobot = IntArray(n) { -1 }
        for (j in 1..m) {
          if (p[j] != 0) {
            shelterForRobot[p[j] - 1] = j - 1
          }
        }

        val pairs = ArrayList<Pair<Position, Position>>(n)
        val goalDistMaps = ArrayList<IntArray>(n)
        var totalMovement = 0L
        var valid = true
        for (r in 0 until n) {
          val s = shelterForRobot[r]
          val dist = if (s >= 0) distances[r][s] else null
          if (dist == null) {
            valid = false
            break
          }
          pairs.add(maze.robots[r] to maze.shelters[s])
          goalDistMaps.add(shelterDistMaps[s])
          totalMovement += dist
        }

        if (valid) MazePlan(Assignment(pairs, totalMovement), goalDistMaps) else null
      }
    }

    synchronized(planCache) {
      planCache[maze] = plan
    }
    return plan
  }

  fun findMinimumAssignment(maze: Maze): Assignment? =
    buildMazePlan(maze)?.assignment

  fun minTotalMovement(maze: Maze): Long =
    findMinimumAssignment(maze)?.totalMovement
      ?: error("No valid robot-to-shelter assignment exists for maze")

  private fun resolveBlockedSteps(current: IntArray, proposed: IntArray) {
    do {
      var changed = false
      for (i in current.indices) {
        if (proposed[i] == current[i]) continue
        for (j in current.indices) {
          if (i != j && proposed[j] == current[j] && proposed[i] == current[j]) {
            proposed[i] = current[i]
            changed = true
            break
          }
        }
      }
    } while (changed)
  }

  fun stepRobots(
    maze: Maze,
    positions: List<Position>,
    direction: Direction
  ): List<Position> {
    if (positions.isEmpty()) return emptyList()
    val cols = maze.cols
    val current = IntArray(positions.size) { i -> positions[i].row * cols + positions[i].col }
    val proposed = IntArray(positions.size) { i ->
      val next = maze.step(positions[i], direction)
      next.row * cols + next.col
    }
    resolveBlockedSteps(current, proposed)
    return proposed.map { idx -> Position(idx / cols, idx % cols) }
  }

  private class RobotState(val packed: IntArray) {
    private val hash: Int = packed.contentHashCode()

    override fun equals(other: Any?): Boolean =
      other is RobotState && packed.contentEquals(other.packed)

    override fun hashCode(): Int = hash
  }

  private class BroadcastNode(
    val state: RobotState,
    val g: Int,
    val f: Int,
    val sumH: Int
  )

  /** What became of one move tried from an expanded state in [solvePart2Moves]. */
  enum class MoveOutcome {
    /** The move reaches its state in fewer moves than before: queued. */
    QUEUED,

    /** The state was already reached in as few moves or fewer (this includes a move where no robot moves): dropped. */
    NOT_SHORTER,

    /** Some robot can no longer reach its shelter: dropped. */
    DEAD_END,
  }

  /**
   * Watches [solvePart2Moves] work, for visualizations. A state is each robot's cell (row * cols + col), robots in
   * assignment order. The arrays are the solver's own: read them, never change them.
   */
  interface Part2SearchObserver {
    /** [state] leaves the queue, reached in [g] moves, estimate [f]; [open] entries stay queued. */
    fun expand(state: IntArray, g: Int, f: Int, open: Int)

    /** Trying [direction] from the state last expanded gives [state]. */
    fun tryMove(direction: Direction, state: IntArray, outcome: MoveOutcome)
  }

  fun solvePart2Moves(maze: Maze, observer: Part2SearchObserver? = null): List<Direction> {
    if (maze.robots.isEmpty()) return emptyList()
    val plan = buildMazePlan(maze)
      ?: error("No valid robot-to-shelter assignment exists for maze")
    val assignment = plan.assignment
    val distMaps = plan.goalDistMaps

    val rows = maze.rows
    val cols = maze.cols
    val n = assignment.pairs.size
    val startState = RobotState(
      IntArray(n) { i ->
        val p = assignment.pairs[i].first
        p.row * cols + p.col
      }
    )
    val targetState = RobotState(
      IntArray(n) { i ->
        val p = assignment.pairs[i].second
        p.row * cols + p.col
      }
    )
    if (startState == targetState) return emptyList()

    val nextCell = Array(Direction.entries.size) { dirIdx ->
      val dir = Direction.entries[dirIdx]
      IntArray(rows * cols) { idx ->
        val next = maze.step(idx / cols, idx % cols, dir)
        next.row * cols + next.col
      }
    }

    fun heuristic(state: RobotState): Pair<Int, Int>? {
      var maxDist = 0
      var sumDist = 0
      for (i in 0 until n) {
        val d = distMaps[i][state.packed[i]]
        if (d < 0) return null
        if (d > maxDist) maxDist = d
        sumDist += d
      }
      return maxDist to sumDist
    }

    val (h0, sum0) = heuristic(startState)
      ?: error("Robot cannot reach its assigned shelter")

    val bestG = HashMap<RobotState, Int>()
    val parent = HashMap<RobotState, Pair<RobotState, Direction>>()
    val queue = PriorityQueue<BroadcastNode>(
      compareBy<BroadcastNode> { it.f }
        .thenBy { it.sumH }
        .thenBy { it.g }
    )

    bestG[startState] = 0
    queue.add(BroadcastNode(startState, 0, h0, sum0))

    while (queue.isNotEmpty()) {
      val current = queue.poll()
      val state = current.state
      if (current.g > (bestG[state] ?: Int.MAX_VALUE)) continue
      observer?.expand(state.packed, current.g, current.f, queue.size)

      if (state == targetState) {
        val moves = ArrayList<Direction>(current.g)
        var cursor = state
        while (cursor != startState) {
          val (prev, dir) = parent.getValue(cursor)
          moves.add(dir)
          cursor = prev
        }
        moves.reverse()
        return moves
      }

      val nextG = current.g + 1
      for (dirIdx in Direction.entries.indices) {
        val dir = Direction.entries[dirIdx]
        val transition = nextCell[dirIdx]
        val nextPacked = IntArray(n) { i -> transition[state.packed[i]] }
        resolveBlockedSteps(state.packed, nextPacked)
        val nextState = RobotState(nextPacked)

        val prevBest = bestG[nextState]
        if (prevBest != null && nextG >= prevBest) {
          observer?.tryMove(dir, nextPacked, MoveOutcome.NOT_SHORTER)
          continue
        }

        val estimate = heuristic(nextState)
        if (estimate == null) {
          observer?.tryMove(dir, nextPacked, MoveOutcome.DEAD_END)
          continue
        }
        val (h, sumH) = estimate
        bestG[nextState] = nextG
        parent[nextState] = state to dir
        queue.add(BroadcastNode(nextState, nextG, nextG + h, sumH))
        observer?.tryMove(dir, nextPacked, MoveOutcome.QUEUED)
      }
    }

    error("No valid move sequence reaches all shelters")
  }

  fun solvePart2Maze(maze: Maze): Long = solvePart2Moves(maze).size.toLong()

  val mazes: Array<Maze> = parseMazes(inputLines)

  private inline fun productOverMazes(metric: (Maze) -> Long): Long {
    if (mazes.isEmpty()) return 0L
    return mazes.fold(1L) { acc, maze -> acc * metric(maze) }
  }

  /*
  A* over every robot to every shelter, then do combination over all the solution to find the minimum movement
   */
  override fun solvePart1(): Long = productOverMazes(::minTotalMovement)

  /*
  use the solution from part 1 to find robot to shelter combination, then use A* again with all robot movements
  synchronized to find the solution
   */
  override fun solvePart2(): Long = productOverMazes(::solvePart2Maze)
}
