package org.example.solver

import java.util.PriorityQueue
import kotlin.math.pow

class Day12Solver : Solver("day12") {
  enum class Direction(val dRow: Int, val dCol: Int) {
    NORTH(-1, 0),
    SOUTH(1, 0),
    WEST(0, -1),
    EAST(0, 1);

    fun opposite(): Direction = when (this) {
      NORTH -> SOUTH
      SOUTH -> NORTH
      WEST -> EAST
      EAST -> WEST
    }
  }

  enum class Tile(val symbol: Char) {
    WALL('#'),
    PATH('.');

    val isWalkable: Boolean
      get() = this == PATH

    companion object {
      fun fromChar(ch: Char): Tile =
        entries.firstOrNull { it.symbol == ch }
          ?: throw IllegalArgumentException("Unknown mundane map character: '$ch'")
    }
  }

  class Grid<T>(private val data: List<List<T>>) : List<List<T>> by data {
    val rows: Int get() = data.size
    val cols: Int get() = if (data.isEmpty()) 0 else data[0].size

    operator fun get(row: Int, col: Int): T = data[row][col]

    fun inBounds(row: Int, col: Int): Boolean =
      row in 0 until rows && col in 0 until cols

    fun getOrNull(row: Int, col: Int): T? =
      if (inBounds(row, col)) data[row][col] else null

    override fun equals(other: Any?): Boolean = data == other
    override fun hashCode(): Int = data.hashCode()
    override fun toString(): String = data.toString()
  }

  data class Room(
    val name: Char,
    val recurseMap: List<List<Char>>,
    val mundaneMap: List<List<Tile>>
  ) {
    val recurse: Grid<Char> = Grid(recurseMap)
    val mundane: Grid<Tile> = Grid(mundaneMap)

    val rows: Int get() = mundaneMap.size
    val cols: Int get() = if (mundaneMap.isEmpty()) 0 else mundaneMap[0].size

    val distanceCache: Array<LongArray> = borderDistanceMatrix(mundane) { tile ->
      val cost = if (tile.isWalkable) 0L else -1L
      Array(Direction.entries.size) { LongArray(Direction.entries.size) { cost } }
    }

    fun inBounds(row: Int, col: Int): Boolean =
      row in 0 until rows && col in 0 until cols

    fun isWalkable(row: Int, col: Int): Boolean =
      inBounds(row, col) && mundane[row, col].isWalkable

    fun recurseAt(row: Int, col: Int): Char = recurse[row, col]

    fun mundaneAt(row: Int, col: Int): Tile = mundane[row, col]

    fun walkableDistance(entry: Direction, exit: Direction): Long =
      distanceCache[entry.ordinal][exit.ordinal]

    fun format(): List<String> = buildList {
      add("Room \"$name\":")
      add("")
      recurseMap.forEach { row -> add(row.joinToString("")) }
      add("")
      mundaneMap.forEach { row -> add(row.joinToString("") { it.symbol.toString() }) }
    }
  }

  fun parseIdentifier(line: String): Char {
    val parts = line.trim().split(" ").filter { it.isNotEmpty() }
    val label = parts[1]
    return label.slice(1 until label.length - 2)[0]
  }

  fun parseRecurseMap(lines: List<String>): List<List<Char>> =
    lines.map { it.toList() }

  fun parseMundaneMap(lines: List<String>): List<List<Tile>> =
    lines.map { line -> line.map { Tile.fromChar(it) } }

  fun parseRoom(lines: List<String>): Room = parseRooms(lines).values.first()

  private fun skipBlankLines(lines: List<String>, startIndex: Int): Int {
    var index = startIndex
    while (index < lines.size && lines[index].isBlank()) index++
    return index
  }

  private fun getNextBlankLine(lines: List<String>, startIndex: Int): Int {
    var index = startIndex
    while (index < lines.size && lines[index].isNotBlank()) index++
    return index
  }

  fun parseRooms(lines: List<String> = inputLines): Map<Char, Room> {
    val rooms = LinkedHashMap<Char, Room>()
    var index = 0

    while (index < lines.size) {
      index = skipBlankLines(lines, index)
      if (index >= lines.size) break

      val identifier = parseIdentifier(lines[index++])

      val recurseStart = skipBlankLines(lines, index)
      index = getNextBlankLine(lines, recurseStart)
      val recurseMap = parseRecurseMap(lines.slice(recurseStart until index))

      val mundaneStart = skipBlankLines(lines, index)
      index = getNextBlankLine(lines, mundaneStart)
      val mundaneMap = parseMundaneMap(lines.slice(mundaneStart until index))

      rooms[identifier] = Room(identifier, recurseMap, mundaneMap)
    }

    return rooms
  }

  data class MapSize(val rows: Long, val cols: Long)

  class RecursiveSolver(val rooms: Map<Char, Room>) {
    fun mapSize(depth: Int): MapSize {
      require(depth >= 0) { "Depth must be non-negative: $depth" }
      require(rooms.isNotEmpty()) { "Rooms must not be empty" }

      val firstRoom = rooms.values.first()
      val rows = (firstRoom.mundane.rows * firstRoom.recurse.rows.toDouble().pow(depth)).toLong()
      val cols = (firstRoom.mundane.cols * firstRoom.recurse.cols.toDouble().pow(depth)).toLong()
      return MapSize(rows, cols)
    }

    fun identifierAt(startIdentifier: Char, positions: List<Pair<Int, Int>>): Char {
      var current = startIdentifier
      require(current in rooms) { "Unknown room identifier: '$current'" }

      for ((row, col) in positions) {
        val room = rooms[current]
          ?: throw IllegalArgumentException("Unknown room identifier: '$current'")
        require(room.inBounds(row, col)) {
          "Position ($row, $col) is out of bounds for room '$current' (${room.rows}x${room.cols})"
        }
        current = room.recurseAt(row, col)
      }

      return current
    }

    fun shortestPath(
      startIdentifier: Char,
      depth: Int,
      entry: Direction = Direction.WEST,
      exit: Direction = Direction.EAST
    ): Long {
      require(depth >= 0) { "Depth must be non-negative: $depth" }
      require(startIdentifier in rooms) { "Unknown room identifier: '$startIdentifier'" }

      if (depth == 0) {
        return rooms.getValue(startIdentifier).walkableDistance(entry, exit)
      }

      var currentDepthDistance = rooms.mapValues { (_, room) -> room.distanceCache }

      for (level in depth - 1 downTo 1) {
        val nextDepthDistance = HashMap<Char, Array<LongArray>>(rooms.size)
        for ((roomId, room) in rooms) {
          nextDepthDistance[roomId] = computeRecurseRoomDistance(room, currentDepthDistance)
        }
        currentDepthDistance = nextDepthDistance
      }

      val root = rooms.getValue(startIdentifier)
      return borderDistances(root.recurse, entry, exit, subRoomCost(currentDepthDistance))
    }

    /**
     * variant of [shortestPath] where the entry and exit may not be exactly in the middle of the grid
     */
    fun shortestPathExact(
      startIdentifier: Char,
      depth: Int,
      entry: Direction = Direction.WEST,
      exit: Direction = Direction.EAST
    ): Long {
      require(depth >= 0) { "Depth must be non-negative: $depth" }
      require(startIdentifier in rooms) { "Unknown room identifier: '$startIdentifier'" }

      var levelRooms: Map<Char, PortRoom> = rooms.mapValues { (_, room) -> mundanePortRoom(room.mundane) }

      if (depth == 0) {
        return levelRooms.getValue(startIdentifier).shortest(entry, exit)
      }

      for (level in 1 until depth) {
        val subRooms = levelRooms
        levelRooms = rooms.mapValues { (_, room) -> combinePortRoom(room.recurse, subRooms) }
      }

      val graph = PortGraph(rooms.getValue(startIdentifier).recurse, levelRooms)
      val best = graph.distancesFrom(graph.borderNodes[entry.ordinal])
      return graph.borderNodes[exit.ordinal]
        .map { best[it] }
        .filter { it >= 0L }
        .minOrNull() ?: -1L
    }

    private fun computeRecurseRoomDistance(
      room: Room,
      subDistances: Map<Char, Array<LongArray>>
    ): Array<LongArray> =
      borderDistanceMatrix(room.recurse, subRoomCost(subDistances))

    private fun subRoomCost(subDistances: Map<Char, Array<LongArray>>): (Char) -> Array<LongArray> = { subRoom ->
      subDistances[subRoom] ?: throw IllegalArgumentException("Unknown room identifier: '$subRoom'")
    }
  }

  class PortRoom(
    val height: Long,
    val width: Long,
    val ports: Array<LongArray>,
    val dist: Array<LongArray>
  ) {
    val portStart: IntArray = IntArray(Direction.entries.size + 1).also { start ->
      for (side in Direction.entries) start[side.ordinal + 1] = start[side.ordinal] + ports[side.ordinal].size
    }

    val portCount: Int get() = portStart[Direction.entries.size]

    fun portIndex(side: Direction, i: Int): Int = portStart[side.ordinal] + i

    fun shortest(entry: Direction, exit: Direction): Long {
      var bestCost = -1L
      for (from in portStart[entry.ordinal] until portStart[entry.ordinal + 1]) {
        for (to in portStart[exit.ordinal] until portStart[exit.ordinal + 1]) {
          val cost = dist[from][to]
          if (cost >= 0L && (bestCost == -1L || cost < bestCost)) bestCost = cost
        }
      }
      return bestCost
    }
  }

  class PortGraph(recurse: Grid<Char>, subRooms: Map<Char, PortRoom>) {
    val cellRooms: List<PortRoom>
    val nodeBase: IntArray
    val nodeCell: IntArray
    val link: IntArray

    val borderOffsets: Array<LongArray>
    val borderNodes: Array<IntArray>

    init {
      val rows = recurse.rows
      val cols = recurse.cols
      require(rows > 0 && cols > 0) { "Recurse map must not be empty" }

      cellRooms = List(rows * cols) { cell -> subRooms.getValue(recurse[cell / cols, cell % cols]) }
      val subHeight = cellRooms[0].height
      val subWidth = cellRooms[0].width
      require(cellRooms.all { it.height == subHeight && it.width == subWidth }) {
        "All sub-rooms of a recurse map must share one size"
      }

      nodeBase = IntArray(cellRooms.size + 1)
      for (cell in cellRooms.indices) nodeBase[cell + 1] = nodeBase[cell] + cellRooms[cell].portCount

      val nodeCount = nodeBase[cellRooms.size]
      nodeCell = IntArray(nodeCount)
      for (cell in cellRooms.indices) nodeCell.fill(cell, nodeBase[cell], nodeBase[cell + 1])

      link = IntArray(nodeCount) { -1 }
      for (cell in cellRooms.indices) {
        val row = cell / cols
        val col = cell % cols
        val room = cellRooms[cell]
        for (side in Direction.entries) {
          val nextRow = row + side.dRow
          val nextCol = col + side.dCol
          if (!recurse.inBounds(nextRow, nextCol)) continue

          val nextCell = nextRow * cols + nextCol
          val nextRoom = cellRooms[nextCell]
          val facing = side.opposite()
          val facingPorts = nextRoom.ports[facing.ordinal]
          room.ports[side.ordinal].forEachIndexed { i, offset ->
            val match = facingPorts.binarySearch(offset)
            if (match >= 0) {
              link[nodeBase[cell] + room.portIndex(side, i)] = nodeBase[nextCell] + nextRoom.portIndex(facing, match)
            }
          }
        }
      }

      borderOffsets = Array(Direction.entries.size) { LongArray(0) }
      borderNodes = Array(Direction.entries.size) { IntArray(0) }
      for (side in Direction.entries) {
        val offsets = ArrayList<Long>()
        val nodes = ArrayList<Int>()
        val subSide = alongSide(side, subHeight, subWidth)
        for ((row, col) in borderCoordinates(rows, cols, side)) {
          val cell = row * cols + col
          val room = cellRooms[cell]
          val cellOffset = alongSide(side, row.toLong(), col.toLong()) * subSide
          room.ports[side.ordinal].forEachIndexed { i, offset ->
            offsets.add(cellOffset + offset)
            nodes.add(nodeBase[cell] + room.portIndex(side, i))
          }
        }
        borderOffsets[side.ordinal] = offsets.toLongArray()
        borderNodes[side.ordinal] = nodes.toIntArray()
      }
    }

    /** Fewest steps from any of [sources] to every node; -1 if unreachable. [parent], if given, gets each node's predecessor. */
    fun distancesFrom(sources: IntArray, parent: IntArray? = null): LongArray {
      val best = LongArray(nodeCell.size) { -1L }
      val queue = PriorityQueue<NodeState>()
      for (source in sources) {
        best[source] = 0L
        queue.add(NodeState(0L, source))
      }

      fun relax(from: Int, node: Int, cost: Long) {
        if (best[node] == -1L || cost < best[node]) {
          best[node] = cost
          parent?.set(node, from)
          queue.add(NodeState(cost, node))
        }
      }

      while (queue.isNotEmpty()) {
        val (cost, node) = queue.poll()
        if (cost != best[node]) continue

        val cell = nodeCell[node]
        val base = nodeBase[cell]
        val local = node - base
        val crossCosts = cellRooms[cell].dist[local]
        for (other in crossCosts.indices) {
          val crossCost = crossCosts[other]
          if (other != local && crossCost >= 0L) relax(node, base + other, cost + crossCost)
        }

        val next = link[node]
        if (next >= 0) relax(node, next, cost + 1L)
      }

      return best
    }
  }

  companion object {
    private data class NodeState(val cost: Long, val node: Int) : Comparable<NodeState> {
      override fun compareTo(other: NodeState): Int = cost.compareTo(other.cost)
    }

    fun mundanePortRoom(grid: Grid<Tile>): PortRoom {
      val rows = grid.rows
      val cols = grid.cols
      val portCells = Direction.entries.map { side ->
        borderCoordinates(rows, cols, side).filter { (row, col) -> grid[row, col].isWalkable }
      }
      val ports = Array(Direction.entries.size) { sideIdx ->
        val side = Direction.entries[sideIdx]
        LongArray(portCells[sideIdx].size) { i ->
          val (row, col) = portCells[sideIdx][i]
          alongSide(side, row.toLong(), col.toLong())
        }
      }

      val allCells = portCells.flatten()
      val dist = Array(allCells.size) { from ->
        val steps = bfsSteps(grid, allCells[from])
        LongArray(allCells.size) { to ->
          val (row, col) = allCells[to]
          steps[row * cols + col]
        }
      }

      return prunePorts(rows.toLong(), cols.toLong(), ports, dist)
    }

    fun combinePortRoom(recurse: Grid<Char>, subRooms: Map<Char, PortRoom>): PortRoom {
      val graph = PortGraph(recurse, subRooms)
      val nodes = graph.borderNodes.flatMap { it.asIterable() }
      val dist = Array(nodes.size) { from ->
        val best = graph.distancesFrom(intArrayOf(nodes[from]))
        LongArray(nodes.size) { to -> best[nodes[to]] }
      }

      val sub = graph.cellRooms[0]
      return prunePorts(recurse.rows * sub.height, recurse.cols * sub.width, graph.borderOffsets, dist)
    }

    private fun prunePorts(height: Long, width: Long, ports: Array<LongArray>, dist: Array<LongArray>): PortRoom {
      val keep = BooleanArray(dist.size) { from ->
        dist[from].indices.any { to -> to != from && dist[from][to] >= 0L }
      }
      if (keep.all { it }) return PortRoom(height, width, ports, dist)

      val kept = keep.indices.filter { keep[it] }
      val keptPorts = Array(Direction.entries.size) { LongArray(0) }
      var flat = 0
      for (sideIdx in ports.indices) {
        val offsets = ArrayList<Long>()
        for (offset in ports[sideIdx]) {
          if (keep[flat++]) offsets.add(offset)
        }
        keptPorts[sideIdx] = offsets.toLongArray()
      }
      val keptDist = Array(kept.size) { i -> LongArray(kept.size) { j -> dist[kept[i]][kept[j]] } }
      return PortRoom(height, width, keptPorts, keptDist)
    }

    private fun bfsSteps(grid: Grid<Tile>, start: Pair<Int, Int>): LongArray {
      val cols = grid.cols
      val steps = LongArray(grid.rows * cols) { -1L }
      val queue = ArrayDeque<Int>()
      val startIdx = start.first * cols + start.second
      steps[startIdx] = 0L
      queue.addLast(startIdx)

      while (queue.isNotEmpty()) {
        val idx = queue.removeFirst()
        val row = idx / cols
        val col = idx % cols
        for (dir in Direction.entries) {
          val nextRow = row + dir.dRow
          val nextCol = col + dir.dCol
          if (grid.getOrNull(nextRow, nextCol)?.isWalkable != true) continue
          val nextIdx = nextRow * cols + nextCol
          if (steps[nextIdx] != -1L) continue
          steps[nextIdx] = steps[idx] + 1L
          queue.addLast(nextIdx)
        }
      }

      return steps
    }

    private fun alongSide(side: Direction, row: Long, col: Long): Long =
      when (side) {
        Direction.NORTH, Direction.SOUTH -> col
        Direction.WEST, Direction.EAST -> row
      }

    private data class TraversalState(
      val cost: Long,
      val row: Int,
      val col: Int,
      val entryDir: Direction
    ) : Comparable<TraversalState> {
      override fun compareTo(other: TraversalState): Int = cost.compareTo(other.cost)
    }

    fun <T> borderDistanceMatrix(grid: Grid<T>, cellCost: (T) -> Array<LongArray>): Array<LongArray> =
      Array(Direction.entries.size) { entryIdx ->
        LongArray(Direction.entries.size) { exitIdx ->
          borderDistances(grid, Direction.entries[entryIdx], Direction.entries[exitIdx], cellCost)
        }
      }

    // Djikstra based
    fun <T> borderDistances(
      grid: Grid<T>,
      entry: Direction,
      exit: Direction,
      cellCost: (T) -> Array<LongArray>
    ): Long {
      val rows = grid.rows
      val cols = grid.cols
      if (rows == 0 || cols == 0) return -1L

      var bestExitCost = -1L
      val best = LongArray(rows * cols * Direction.entries.size) { -1L }
      val queue = PriorityQueue<TraversalState>()

      for ((row, col) in borderCoordinates(rows, cols, entry)) {
        best[stateIndex(cols, row, col, entry)] = 0L
        queue.add(TraversalState(0L, row, col, entry))
      }

      while (queue.isNotEmpty()) {
        val (cost, row, col, entryDir) = queue.poll()
        if (bestExitCost != -1L && cost >= bestExitCost) break
        if (cost != best[stateIndex(cols, row, col, entryDir)]) continue

        val crossCosts = cellCost(grid[row, col])[entryDir.ordinal]

        for (exitDir in Direction.entries) {
          val crossCost = crossCosts[exitDir.ordinal]
          if (crossCost == -1L) continue

          val exitCost = cost + crossCost
          if (exitDir == exit && isOnBorder(rows, cols, row, col, exitDir)) {
            if (bestExitCost == -1L || exitCost < bestExitCost) {
              bestExitCost = exitCost
            }
          }

          val nextRow = row + exitDir.dRow
          val nextCol = col + exitDir.dCol
          if (!grid.inBounds(nextRow, nextCol)) continue

          val nextEntry = exitDir.opposite()
          val nextCost = exitCost + 1L
          val nextIdx = stateIndex(cols, nextRow, nextCol, nextEntry)
          if (best[nextIdx] == -1L || nextCost < best[nextIdx]) {
            best[nextIdx] = nextCost
            queue.add(TraversalState(nextCost, nextRow, nextCol, nextEntry))
          }
        }
      }

      return bestExitCost
    }

    private fun stateIndex(cols: Int, row: Int, col: Int, dir: Direction): Int =
      ((row * cols + col) shl 2) or dir.ordinal

    private fun borderCoordinates(rows: Int, cols: Int, direction: Direction): List<Pair<Int, Int>> =
      when (direction) {
        Direction.NORTH -> (0 until cols).map { col -> 0 to col }
        Direction.SOUTH -> (0 until cols).map { col -> (rows - 1) to col }
        Direction.WEST -> (0 until rows).map { row -> row to 0 }
        Direction.EAST -> (0 until rows).map { row -> row to (cols - 1) }
      }

    private fun isOnBorder(rows: Int, cols: Int, row: Int, col: Int, direction: Direction): Boolean =
      when (direction) {
        Direction.NORTH -> row == 0
        Direction.SOUTH -> row == rows - 1
        Direction.WEST -> col == 0
        Direction.EAST -> col == cols - 1
      }
  }

  val rooms: Map<Char, Room> = parseRooms(inputLines)
  val recursiveSolver: RecursiveSolver = RecursiveSolver(rooms)

  override fun solvePart1(): Long {
    return recursiveSolver.shortestPath('T', 9)
  }

  override fun solvePart2(): Long {
    return recursiveSolver.shortestPathExact('T', 9)
  }
}
