package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day12Solver
import org.example.solver.Day12Solver.Direction
import org.example.solver.Day12Solver.Grid
import org.example.solver.Day12Solver.PortGraph
import org.example.solver.Day12Solver.PortRoom
import org.example.solver.Day12Solver.Room
import org.example.solver.Day12Solver.Tile
import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.log10
import kotlin.math.roundToLong

/**
 * Day 12 part 1, one algorithm step at a time, as [Day12Solver.RecursiveSolver.shortestPath] runs it:
 *
 * 1. Convert the input into rooms ([Day12Solver.parseRooms]).
 * 2. For every room's floor plan, find the fewest steps from each side to each other side: a 4×4 table
 *    ([Room.distanceCache], level 0).
 * 3. For every room's recurse map, substitute each cell with the table of the room it names.
 * 4. Run Dijkstra over that grid of tables, giving each room's table one level up.
 * 5. Repeat 3 and 4 with the new tables until no depth is left; the last round only needs [focus], west to east.
 *
 * With [exact] (part 2, [Day12Solver.RecursiveSolver.shortestPathExact]) no door is assumed to sit mid-side: every open
 * border tile is a port, an entry and exit point with its offset along its side. Step 2 then finds the steps between
 * every pair of ports, step 3 substitutes each cell with its room's ports and links neighbours only where offsets match,
 * and step 4 runs Dijkstra over every port of every cell.
 *
 * Room [focus] stands in for all rooms in the pictures; the viewer can switch it to any room at any step ([choice]).
 * The puzzle asks for room [ROOT].
 */
class Day12StepsVisualization(
  private val solver: Day12Solver,
  private val exact: Boolean,
  private val focus: Char = ROOT,
  shared: Levels? = null,
) : Visualization {

  /** The per-level tables of every room: the same whichever room is in focus, so focused copies share them. */
  class Levels(val mats: List<Map<Char, Array<LongArray>>>, val ports: List<Map<Char, PortRoom>>)

  override val choice: VizChoice get() = VizChoice("Focus room", rooms.keys.map { it.toString() }, focus.toString())

  override fun choose(option: String): Visualization =
    Day12StepsVisualization(solver, exact, option.single(), Levels(mats, ports))

  /** A room in the focus picker: its mundane map and its identifier. */
  override fun FlowContent.renderChoiceOption(option: String, compact: Boolean) {
    val name = option.singleOrNull()
    val path = name?.let { floorPaths[it] }
    val color = "color:hsl(${name?.let { (it.code * 137) % 360 } ?: 0},60%,72%)"
    val svg = path?.let {
      """<svg viewBox="0 0 $munCols $munRows" class="${if (compact) "h-5 w-5" else "h-16 w-16"} shrink-0 rounded-sm" """ +
        """shape-rendering="crispEdges" aria-hidden="true"><rect width="$munCols" height="$munRows" fill="#0f172a"/>""" +
        """<path d="$it" fill="#64748b"/></svg>"""
    }
    if (compact) {
      span(classes = "inline-flex items-center gap-1.5") {
        svg?.let { unsafe { +it } }
        span(classes = "font-mono text-sm font-semibold") { style = color; +option }
      }
    } else {
      span(classes = "flex flex-col items-center gap-1") {
        svg?.let { unsafe { +it } }
        span(classes = "font-mono text-xs") {
          style = color
          +option
          if (name == ROOT) span(classes = "text-slate-500") { +" · puzzle" }
        }
      }
    }
  }

  /** Each room's floor tiles as one SVG path, one rectangle per horizontal run, in tile units. */
  private val floorPaths: Map<Char, String> by lazy {
    rooms.mapValues { (_, room) ->
      buildString {
        for (r in 0 until munRows) {
          var c = 0
          while (c < munCols) {
            if (!room.mundane[r, c].isWalkable) { c++; continue }
            val start = c
            while (c < munCols && room.mundane[r, c].isWalkable) c++
            append("M$start ${r}h${c - start}v1h-${c - start}z")
          }
        }
      }
    }
  }

  private val rooms: Map<Char, Room> = solver.rooms
  private val root: Room = rooms[focus] ?: error("Day 12 visualization needs a room \"$focus\"")

  private val recRows = root.recurse.rows
  private val recCols = root.recurse.cols
  private val munRows = root.mundane.rows
  private val munCols = root.mundane.cols

  init {
    require(recRows > 0 && recCols > 0 && munRows > 0 && munCols > 0) { "Room \"$focus\" is empty" }
    require(rooms.values.all { it.mundane.rows == munRows && it.mundane.cols == munCols }) {
      "All floor plans must share one size"
    }
  }

  private val west = Direction.WEST
  private val east = Direction.EAST
  private val sides = Direction.entries

  // ---------- the algorithm ----------

  // ---------- original: 4×4 side tables ----------

  /** Per level k: every room's 4×4 side-to-side table, expanded k levels. Level 0 is step 2. */
  private val mats: List<Map<Char, Array<LongArray>>> = shared?.mats ?: if (exact) emptyList() else buildList {
    add(rooms.mapValues { it.value.distanceCache })
    repeat(DEPTH) {
      val prev = last()
      add(rooms.mapValues { (_, room) -> Day12Solver.borderDistanceMatrix(room.recurse) { c -> sub(prev, c) } })
    }
  }

  /** Step 2 for [focus]: per entry side, the searches to every other side. */
  private val step2: List<List<Pair<Direction, Search>>> = if (exact) emptyList() else sides.map { a ->
    sides.filter { it != a }.map { b -> b to search(root.mundane, a, b) { t -> if (t.isWalkable) OPEN else SHUT } }
  }

  // ---------- exact: port rooms ----------

  /** Per level k in 0 until [DEPTH]: every room as a port room, expanded k levels. Level 0 is step 2. */
  private val ports: List<Map<Char, PortRoom>> = shared?.ports ?: if (!exact) emptyList() else buildList {
    add(rooms.mapValues { Day12Solver.mundanePortRoom(it.value.mundane) })
    repeat(DEPTH - 1) {
      val prev = last()
      add(rooms.mapValues { (_, room) -> Day12Solver.combinePortRoom(room.recurse, prev) })
    }
  }

  /** [focus] as a port room at level [DEPTH]. */
  private val rootTop: PortRoom? = if (!exact) null else Day12Solver.combinePortRoom(root.recurse, ports.last())

  private fun portRoom(k: Int, name: Char = focus): PortRoom = if (k < DEPTH) ports[k].getValue(name) else rootTop!!

  // ---------- both ----------

  /** Step 4 of round i (1..[DEPTH]): [focus] west to east over its cells filled with level i-1 tables or port rooms. */
  private val rounds: List<Search> = (1..DEPTH).map { i ->
    if (exact) portSearch(ports[i - 1]) else search(root.recurse, west, east) { c -> sub(mats[i - 1], c) }
  }

  /**
   * One entry side's part of a round's step 4: per cell the cheapest cost the search from that edge reached it at
   * (-1: never), and the shortest path from that edge to every other exit, as (colour index, search).
   */
  private class SideRun(val side: Direction, val settled: LongArray, val paths: List<Pair<Int, Search>>)

  /**
   * Round i's step 4, one search per entry side in [ENTRY_ORDER]. The west → east path is [rounds]'s, drawn on its
   * own; the last round only needs it, so only the west search runs there.
   */
  private val sideRuns: List<List<SideRun>> = (1..DEPTH).map { i ->
    when {
      i == DEPTH -> listOf(SideRun(west, rounds[i - 1].settled, emptyList()))
      exact -> portRound(i)
      else -> ENTRY_ORDER.map { a ->
        val cost = { c: Char -> sub(mats[i - 1], c) }
        val reach = search(root.recurse, a, a.opposite(), full = true, cellCost = cost)
        val paths = sides.filter { b -> b != a && !(a == west && b == east) }.mapNotNull { b ->
          val run = search(root.recurse, a, b, cellCost = cost)
          check(run.cost == mats[i].getValue(focus)[a.ordinal][b.ordinal]) { "Round $i $a→$b: ${run.cost}" }
          if (run.cost < 0) null else pairColor(a, b) to run
        }
        SideRun(a, reach.settled, paths)
      }
    }
  }

  /** [focus]'s west → east cost at level [k]. */
  private fun levelCost(k: Int): Long =
    if (exact) portRoom(k).shortest(west, east) else mats[k].getValue(focus)[west.ordinal][east.ordinal]

  private val answer = levelCost(DEPTH)

  /** What the puzzle asks for: room [ROOT] at depth [DEPTH]. */
  private val puzzleAnswer: Long by lazy { if (exact) solver.solvePart2() else solver.solvePart1() }

  private val puzzleCall = if (exact) "solvePart2()" else "solvePart1()"

  init {
    step2.forEachIndexed { a, row ->
      row.forEach { (b, s) -> check(s.cost == mats[0].getValue(focus)[a][b.ordinal]) { "Step 2 ${sides[a]}→$b: ${s.cost}" } }
    }
    rounds.forEachIndexed { j, s -> check(s.cost == levelCost(j + 1)) { "Round ${j + 1}: ${s.cost}" } }
    if (focus == ROOT) check(answer == puzzleAnswer) { "Visualization result $answer differs from ${puzzleCall}" }
  }

  /** The input lines of [focus]'s block: header, recurse map, mundane map. */
  private val rawBlock: List<List<String>> = run {
    val lines = solver.inputLines
    val start = lines.indexOfFirst {
      it.trim().startsWith("Room") && runCatching { solver.parseIdentifier(it) }.getOrNull() == focus
    }
    if (start < 0) return@run emptyList()
    val end = (start + 1 until lines.size).firstOrNull { lines[it].trim().startsWith("Room") } ?: lines.size
    val groups = ArrayList<List<String>>()
    var cur = ArrayList<String>()
    for (line in lines.subList(start, end)) {
      if (line.isBlank()) {
        if (cur.isNotEmpty()) groups += cur
        cur = ArrayList()
      } else {
        cur += line
      }
    }
    if (cur.isNotEmpty()) groups += cur
    groups
  }

  // ---------- frames ----------

  private val s2Start = 2
  private val s2Summary = s2Start + sides.size
  private val roundStart = s2Summary + 1

  private fun subFrame(i: Int) = roundStart + 2 * (i - 1)
  private fun dijFrame(i: Int) = subFrame(i) + 1

  private val result = roundStart + 2 * DEPTH

  override val frameCount: Int = result + 1

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · Convert input", 0),
    VizPhase(if (exact) "2 · Port to port" else "2 · Side to side", s2Start),
    VizPhase("3 · Substitute", subFrame(1)),
    VizPhase("4 · Dijkstra", dijFrame(1)),
    VizPhase("5 · Repeat to depth 0", subFrame(minOf(2, DEPTH))),
    VizPhase("Result", result),
  ).distinctBy { it.start }

  override val breaks: List<VizBreak> = emptyList()

  private val breakSteps = breaks.map { it.step }.toSet()

  override fun playback(step: Int): VizTick = when {
    step in breakSteps -> VizTick(step + 1, RESUME_MS)
    step == 0 -> VizTick(step + 1, CONVERT_HOLD_MS)
    step < s2Start -> VizTick(step + 1, INTRO_MS)
    step < s2Summary -> VizTick(step + 1, SIDE_MS)
    step == s2Summary -> VizTick(step + 1, ALL_PATHS_HOLD_MS)
    step == result -> VizTick(step + 1, RESULT_MS)
    isDijFrame(step) && roundOf(step) < DEPTH -> VizTick(step + 1, if (roundOf(step) == 1) DIJ_FIRST_MS else DIJ_MS)
    step < subFrame(minOf(2, DEPTH)) -> VizTick(step + 1, FIRST_ROUND_MS)
    else -> VizTick(step + 1, ROUND_MS)
  }

  private fun isDijFrame(step: Int) = step in roundStart until result && (step - roundStart) % 2 == 1

  private fun roundOf(step: Int) = (step - roundStart) / 2 + 1

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    // Paused (stepping by hand, jumping, or switching room): the frame shows the state before its animation,
    // which the script reads from a negative span. Frames that never animate pass 0 and show their final state.
    val budget = if (playing && step in breakSteps) 0L else playback(step).delayMs
    val sign = if (playing) 1L else -1L
    val spanMs = sign * (if (budget >= MIN_ANIM_MS) (budget * 0.65).toLong().coerceAtMost(ANIM_MAX_MS) else 0L)

    /** Longer animations: most of the frame's time, at most [cap]. */
    fun long(cap: Long) = sign * (if (budget < MIN_ANIM_MS) 0L else (budget * 0.8).toLong().coerceAtMost(cap))
    when {
      step == 0 -> convert(long(CONVERT_MS))
      step == 1 -> parsed(long(GALLERY_MS))
      step < s2Summary && exact -> portToPort(sides[step - s2Start], long(SIDE_MS))
      step < s2Summary -> sideToSide(sides[step - s2Start], long(SIDE_MS))
      step == s2Summary -> step2Done(long(ALL_PATHS_MS))
      step == result -> done()
      (step - roundStart) % 2 == 0 -> substitute((step - roundStart) / 2 + 1, spanMs)
      else -> dijkstra(roundOf(step), if (roundOf(step) < DEPTH) long(DIJ_ANIM_MS) else spanMs)
    }
  }

  // ---------- step 1 ----------

  private fun FlowContent.convert(spanMs: Long) {
    narrative {
      stepTag(1)
      +"Convert the input. ${fmt(solver.inputLines.size)} lines hold ${rooms.size} room blocks. Each block is a "
      code { +"Room \"X\":" }
      +" header, a ${recRows}×$recCols "
      span(classes = "text-slate-100") { +"recurse map" }
      +" (which room fills each tile when you zoom in), and a ${munRows}×$munCols "
      span(classes = "text-slate-100") { +"mundane map" }
      +" ("
      code { +"#" }
      +" wall, "
      code { +"." }
      +" floor). Watch room $focus's block being read line by line: each letter lands in the room grid, each "
      code { +"#" }
      +" or "
      code { +"." }
      +" becomes a wall or floor tile."
    }
    val header = rawBlock.firstOrNull()?.firstOrNull()?.trim() ?: "Room \"$focus\":"
    board { canvas(spanMs, "m:'parse',hd:${js(header)}") }
  }

  private fun FlowContent.parsed(spanMs: Long) {
    narrative {
      stepTag(1)
      +"All ${rooms.size} rooms parsed. The walk crosses room "
      span(classes = "font-semibold text-amber-300") { +"$focus" }
      +" from west to east at depth $DEPTH: a maze ${fmt(side(DEPTH))} tiles a side. Too big to search, so the "
      +"next steps shrink every room to what it costs to cross."
      if (focus != ROOT) +" (The puzzle itself asks for room $ROOT; pick it under Focus room.)"
      if (exact) +" This variant assumes nothing about where doors sit: every open border tile counts."
    }
    board { canvas(spanMs, "m:'gallery',lb:[]") }
    statLine {
      span { +"rooms ${rooms.size}" }
      span { +"recurse map ${recRows}×$recCols" }
      span { +"mundane map ${munRows}×$munCols" }
      span { +"depth $DEPTH" }
    }
  }

  // ---------- step 2 ----------

  private fun FlowContent.sideToSide(a: Direction, spanMs: Long) {
    val row = step2[a.ordinal]
    narrative {
      stepTag(2)
      +"For every room's mundane map, find the fewest steps from each side to each other side. Room $focus, entering "
      +"from the "
      span(classes = "font-semibold") { style = "color:${SIDE_COLORS[a.ordinal]}"; +sideName(a) }
      +": Dijkstra starts on every open ${sideName(a)}-edge tile at cost 0 and walks tile by tile. "
      row.forEachIndexed { i, (b, s) ->
        span { style = "color:${SIDE_COLORS[b.ordinal]}"; +"${sideName(b)} ${costText(s.cost)}" }
        +if (i < row.size - 1) ", " else ". "
      }
      +"Leaving by the side you entered costs 0."
    }
    val paths = row.filter { it.second.cost >= 0 }.joinToString(",", "[", "]") { (b, s) -> "{c:${b.ordinal},pt:${pts(s)}}" }
    val tableData = "tt:${js("$focus's table, level 0")},tl:[${sides.joinToString(",") { js(sideName(it)) }}],tc:[0,1,2,3]," +
      "tb:${table(mats[0].getValue(focus))},fr:${a.ordinal + 1},hr:[${a.ordinal}],tf:${js("row = side entered|column = side left")}"
    board { canvas(spanMs, "m:'maze',ps:$paths,en:${a.ordinal},pd:[],$tableData") }
    legend(steps = false)
  }

  /** Exact step 2 for [focus]: BFS from each port on side [a] to every other port it reaches. */
  private fun FlowContent.portToPort(a: Direction, spanMs: Long) {
    val pr = portRoom(0)
    val raw = rawPorts(root)
    val mine = pr.portStart[a.ordinal] until pr.portStart[a.ordinal + 1]
    val paths = ArrayList<String>()
    var reached = 0
    for (i in mine) for (j in 0 until pr.portCount) {
      if (j == i || pr.dist[i][j] < 0) continue
      val (si, oi) = portAt(pr, i)
      val (sj, oj) = portAt(pr, j)
      val tiles = tilePath(root, portTile(si, oi), portTile(sj, oj)) ?: error("Step 2: no path from port $i to $j")
      check(tiles.size - 1L == pr.dist[i][j]) { "Step 2 port $i→$j: ${tiles.size - 1} vs ${pr.dist[i][j]}" }
      paths += "{c:${sj.ordinal},pt:${tilePoints(tiles, si, sj)}}"
      reached++
    }
    narrative {
      stepTag(2)
      +"Every open tile on a room's border is a "
      span(classes = "text-slate-100") { +"port" }
      +": an entry and exit point, wherever it sits along its side. For every room's mundane map, BFS from each "
      +"port gives the fewest steps to every other port; ports that reach no other port are dropped (✕). Room $focus "
      +"has ${raw.size} open border tiles, ${pr.portCount} kept as ports. On the "
      span(classes = "font-semibold") { style = "color:${SIDE_COLORS[a.ordinal]}"; +sideName(a) }
      +" side: "
      if (mine.isEmpty()) +"no ports, so nothing enters here."
      else +"${plural(mine.count(), "port")} at offset ${mine.joinToString(", ") { fmt(portAt(pr, it).second) }}, reaching ${plural(reached, "other port")}."
    }
    val shown = minOf(pr.portCount, TABLE_MAX)
    val tableData = "tt:${js("$focus's ports, level 0" + if (pr.portCount > shown) " (first $shown of ${pr.portCount})" else "")}," +
      "tl:[${(0 until shown).joinToString(",") { js(portLabel(pr, it)) }}]," +
      "tc:[${(0 until shown).joinToString(",") { "${portAt(pr, it).first.ordinal}" }}]," +
      "tb:[${(0 until shown).joinToString(",") { i -> (0 until shown).joinToString(",", "[", "]") { j -> "${pr.dist[i][j]}" } }}]," +
      "fr:${minOf(pr.portStart[a.ordinal + 1], shown)},hr:[${mine.filter { it < shown }.joinToString(",")}]," +
      "tf:${js("row = port entered|column = port left|label = side + offset")}"
    val dots = raw.joinToString(",", "[", "]") { (s, off, kept) -> "[${s.ordinal},$off,${if (kept) 1 else 0}]" }
    board { canvas(spanMs, "m:'maze',ps:${paths.joinToString(",", "[", "]")},en:${a.ordinal},pd:$dots,$tableData") }
    legend(steps = false)
  }

  private fun FlowContent.step2Done(spanMs: Long) {
    narrative {
      stepTag(2)
      if (exact) {
        +"Now every room at once: BFS from every port of each of the ${rooms.size} rooms. Drawn: the ports (✕ when "
        +"dropped) and one shortest path per pair of ports that connect. Each room is now a "
        span(classes = "text-slate-100") { +"level 0" }
        +" port room: its ports, their offsets, and the steps between every pair. Under each room: its port count "
        +"and west → east (W-E); — means unreachable."
      } else {
        +"Now every room at once: the same ${sides.size * sides.size} searches run for each of the ${rooms.size} rooms "
        +"(${fmt(rooms.size * sides.size * sides.size)} in all). Drawn: one shortest path per pair of sides that "
        +"connect. Each room now has a 4×4 table: the "
        span(classes = "text-slate-100") { +"level 0" }
        +" cost of crossing it. Under each room: west → east (W-E) and north → south (N-S); — means unreachable."
      }
    }
    val labels = rooms.values.joinToString(",", "[", "]") { r ->
      if (exact) {
        val pr = portRoom(0, r.name)
        js("${plural(pr.portCount, "port")}  W-E ${short(pr.shortest(west, east))}")
      } else {
        val m = mats[0].getValue(r.name)
        js("W-E ${short(m[west.ordinal][east.ordinal])}  N-S ${short(m[Direction.NORTH.ordinal][Direction.SOUTH.ordinal])}")
      }
    }
    val dots = if (!exact) "[]" else rooms.values.joinToString(",", "[", "]") { room ->
      rawPorts(room).joinToString(",", "[", "]") { (s, off, kept) -> "[${s.ordinal},$off,${if (kept) 1 else 0}]" }
    }
    board { canvas(spanMs, "m:'allpaths',lb:$labels,ap:$allPaths,apd:$dots") }
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      PAIRS.forEachIndexed { i, (a, b) -> swatch(PAIR_COLORS[i], "${sideName(sides[a])} – ${sideName(sides[b])}") }
      if (exact) swatch(PAIR_COLORS[PAIRS.size], "same side")
    }
  }

  /**
   * Step 2 for every room: per room (in `nm` order), one path per pair of sides (or, [exact], of ports) that connect, as
   * [colour index, first side, second side, tile indices from the first to the second].
   */
  private val allPaths: String = rooms.values.joinToString(",", "[", "]") { room ->
    if (exact) {
      val pr = portRoom(0, room.name)
      buildList {
        for (i in 0 until pr.portCount) for (j in i + 1 until pr.portCount) {
          if (pr.dist[i][j] < 0) continue
          val (si, oi) = portAt(pr, i)
          val (sj, oj) = portAt(pr, j)
          val tiles = tilePath(room, portTile(si, oi), portTile(sj, oj)) ?: error("Room ${room.name}: no path $i→$j")
          check(tiles.size - 1L == pr.dist[i][j]) { "Step 2 room ${room.name} port $i→$j" }
          add("[${pairColor(si, sj)},${si.ordinal},${sj.ordinal},${tiles.joinToString(",", "[", "]")}]")
        }
      }.joinToString(",", "[", "]")
    } else {
      PAIRS.mapIndexedNotNull { i, (a, b) ->
        val s = search(room.mundane, sides[a], sides[b]) { t -> if (t.isWalkable) OPEN else SHUT }
        check(s.cost == mats[0].getValue(room.name)[a][b]) { "Step 2 room ${room.name} ${sides[a]}→${sides[b]}: ${s.cost}" }
        if (s.cost < 0) null else "[$i,$a,$b,${s.cells.joinToString(",", "[", "]")}]"
      }.joinToString(",", "[", "]")
    }
  }

  // ---------- steps 3 and 4 ----------

  private fun FlowContent.substitute(i: Int, spanMs: Long) {
    val level = i - 1
    narrative {
      if (exact && i == 1) {
        stepTag(3)
        +"For every room's recurse map, substitute each cell with the level-0 port room of the room it names. Each "
        +"port keeps its offset along its side. A port links into the neighbouring cell only where that cell has a "
        +"port at the same offset on the facing side (green dot); a port facing a wall is a dead end (red); ports on "
        +"the grid's outer edge (amber ring) become the big room's ports. Lines join the ports a cell connects, "
        +"coloured by cost. Shown for $focus."
      } else if (exact) {
        stepTag(5)
        +"Repeat step 3 · depth left ${DEPTH - i + 1}. Substitute again, now with the level-$level port rooms the "
        +"last step 4 produced. Each cell now stands for a room expanded $level level${if (level == 1) "" else "s"}, "
        +"so port offsets run along a side ${fmt(side(level))} tiles long; links still need exactly equal offsets."
      } else if (i == 1) {
        stepTag(3)
        +"For every room's recurse map, substitute each cell with the level-0 table of the room it names. A cell is "
        +"no longer ${munRows}×$munCols tiles but one node with four sides: crossing from side a to side b costs "
        +"table[a][b], stepping into the next cell costs 1. Shown for $focus; lines join the sides a cell connects, "
        +"coloured by cost."
      } else {
        stepTag(5)
        +"Repeat step 3 · depth left ${DEPTH - i + 1}. Substitute again, now with the level-$level tables the last "
        +"step 4 produced. Same grid, but each cell now stands for a room expanded $level level${if (level == 1) "" else "s"}, "
        +"${fmt(side(level))} tiles a side."
      }
    }
    board { canvas(spanMs, roundData(i, "glyph", null)) }
    legend(steps = true)
    subList(level)
  }

  private fun FlowContent.dijkstra(i: Int, spanMs: Long) {
    val s = rounds[i - 1]
    val last = i == DEPTH
    narrative {
      if (i == 1) stepTag(4) else {
        stepTag(5)
        +"Repeat step 4 · "
      }
      if (exact && !last) {
        +"Dijkstra over every port of every cell (${fmt(s.nodes)} ports): crossing a cell between two of its ports "
        +"costs the port room's distance, a link to the neighbour's matching port costs 1. It runs from each edge in "
        +"turn (west, north, east, south): the lit cells show how far it reaches, then a path from each edge port to "
        +"every other one it connects to. $focus west → east: "
      } else if (exact) {
        +"Dijkstra over every port of every cell (${fmt(s.nodes)} ports): crossing a cell between two of its ports "
        +"costs the port room's distance, a link to the neighbour's matching port costs 1. Shown: starting from all "
        +"west-edge ports at cost 0. $focus west → east: "
      } else if (!last) {
        +"Dijkstra over states (cell, side entered), from each entry side in turn (west, north, east, south): start "
        +"on every cell of that edge at cost 0, always expand the cheapest state, cross its cell at table cost, step "
        +"into a neighbour for 1. The lit cells show how far it reaches, then the shortest path to every other side. "
        +"$focus west → east: "
      } else {
        +"Dijkstra over states (cell, side entered): start on every west-edge cell at cost 0, always expand the "
        +"cheapest state, cross its cell at table cost, step into a neighbour for 1, and stop once nothing left can "
        +"beat the best east exit. $focus west → east: "
      }
      span(classes = "font-semibold text-amber-300") { +costText(s.cost) }
      +". "
      if (last) {
        +"Depth left: 0. On the last round only $focus's west → east cost is needed, and that is the answer."
      } else if (exact) {
        +"Run from every port on the grid's outer edge, it gives the steps between all edge ports: they are the "
        +"ports of each room's level-$i port room (ports reaching no other are dropped). Depth left: ${DEPTH - i}."
      } else {
        +"The same search runs for all 16 side pairs of all ${rooms.size} rooms, giving the level-$i tables. "
        +"Depth left: ${DEPTH - i}."
      }
    }
    board { canvas(spanMs, roundData(i, "dijk", s)) }
    legend(steps = true)
    val runs = sideRuns[i - 1]
    val colours = runs.flatMap { run -> run.paths.map { it.first } }.distinct().sorted()
    if (!last) {
      div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
        span {
          +"Searched from: "
          runs.forEachIndexed { k, run ->
            span { style = "color:${SIDE_COLORS[run.side.ordinal]}"; +sideName(run.side) }
            +"${if (k < runs.size - 1) " → " else ""}"
          }
          +" (bar on the edge being searched). Paths, one per connected pair:"
        }
        colours.forEach { c ->
          swatch(PAIR_COLORS[c], if (c < PAIRS.size) "${sideName(sides[PAIRS[c].first])} – ${sideName(sides[PAIRS[c].second])}" else "same side")
        }
      }
    }
    if (!last) if (exact) portList(i) else matrix(i)
    statLine {
      span { +"round "; span(classes = "text-sky-300") { +"$i" }; +" / $DEPTH" }
      span { +"depth left ${DEPTH - i}" }
      if (exact) span { +"ports in graph ${fmt(s.nodes)}" }
      span { +"cells reached ${s.settled.count { it >= 0 }} / ${recRows * recCols}" }
      span { +"cells on path ${s.cells.size}" }
    }
  }

  private fun FlowContent.done() {
    narrative {
      +"Done: after step 2 and $DEPTH rounds of steps 3 and 4, depth left is 0. Crossing $focus from west to east "
      +"at depth $DEPTH takes "
      span(classes = "font-semibold text-amber-300") { +costText(answer) }
      +", found without ever building the ${fmt(side(DEPTH))}-tile-wide maze."
    }
    board { canvas(0L, roundData(DEPTH, "dijk", rounds.last())) }
    legend(steps = true)
    if (focus != ROOT) {
      p(classes = "text-sm text-slate-400") {
        +"This is room $focus. The puzzle asks for room $ROOT, whose answer is below; pick it under Focus room to watch it."
      }
      div(classes = "flex flex-wrap gap-3") {
        answer("room $focus west → east", costShort(answer))
        answer("$puzzleCall (room $ROOT)", fmt(puzzleAnswer))
      }
      return
    }
    if (exact) {
      val p1 = solver.solvePart1()
      p(classes = "text-sm text-slate-400") {
        if (p1 == answer) +"Same as the original algorithm: in this input every door lines up, so the mid-side shortcut was exact."
        else span(classes = "text-rose-300") { +"The original algorithm, assuming mid-side doors, gets ${fmt(p1)} instead." }
      }
      div(classes = "flex flex-wrap gap-3") { answer("solvePart2()", fmt(answer)) }
    } else {
      div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", fmt(answer)) }
    }
  }

  /** Canvas data for round [i]: [focus]'s cells filled with level i-1 tables, the ladder, and [s]'s search if any. */
  private fun roundData(i: Int, mode: String, s: Search?): String {
    val level = i - 1
    val known = if (s == null) level else i
    val ladder = (0..DEPTH).joinToString(",", "[", "]") { k ->
      val v = levelCost(k)
      if (k <= known && v >= 0) "$v" else "null"
    }
    // Per entry side: settle costs scaled to 0..1000 (only their order matters), and its paths.
    val runs = if (s == null) "[]" else sideRuns[i - 1].joinToString(",", "[", "]") { run ->
      val max = run.settled.maxOrNull()?.coerceAtLeast(1L) ?: 1L
      val v = run.settled.joinToString(",", "[", "]") { if (it < 0) "-1" else "${it * 1000 / max}" }
      "{s:${run.side.ordinal},v:$v,p:${run.paths.joinToString(",", "[", "]") { (c, p) -> "[$c,${pts(p)}]" }}}"
    }
    return "m:'$mode',gl:${glyphs[level]},lk:${if (exact) 1 else 0},a:$ladder,k:$known,dl:${DEPTH - (if (s == null) level else i)}," +
      "sd:$runs,pt:${s?.let(::pts) ?: "[]"},pc:${s?.cells?.joinToString(",", "[", "]") ?: "[]"}," +
      "sz:${(0..DEPTH).joinToString(",", "[", "]") { "'${fmt(side(it))}'" }}"
  }

  /**
   * Per level: each room (in `nm` order) as `{p: ports [side, fraction along it, offset], e: edges [port i, port j,
   * cost on a 0..1 log scale]}`, one edge per pair of ports it can be crossed between.
   */
  private val glyphs: List<String> = (0 until DEPTH).map { level -> if (exact) portGlyphs(level) else sideGlyphs(level) }

  private fun portGlyphs(level: Int): String {
    val rs = ports[level]
    val logs = rs.values.flatMap { pr ->
      (0 until pr.portCount).flatMap { i -> (0 until pr.portCount).filter { it != i }.map { j -> pr.dist[i][j] } }
    }.filter { it >= 0 }.map { log10(1.0 + it) }
    val lo = logs.minOrNull() ?: 0.0
    val hi = logs.maxOrNull() ?: 1.0
    return rooms.keys.joinToString(",", "[", "]") { name ->
      val pr = rs.getValue(name)
      val p = (0 until pr.portCount).joinToString(",", "[", "]") { i ->
        val (s, off) = portAt(pr, i)
        val len = if (s == Direction.NORTH || s == Direction.SOUTH) pr.width else pr.height
        "[${s.ordinal},${d((off + 0.5) / len)},$off]"
      }
      val e = buildList {
        for (i in 0 until pr.portCount) for (j in i + 1 until pr.portCount) {
          val c = listOf(pr.dist[i][j], pr.dist[j][i]).filter { it >= 0 }.minOrNull() ?: continue
          add("[$i,$j,${d(if (hi > lo) (log10(1.0 + c) - lo) / (hi - lo) else 0.5)}]")
        }
      }.joinToString(",", "[", "]")
      "{p:$p,e:$e}"
    }
  }

  private fun sideGlyphs(level: Int): String {
    val tables = mats[level]
    val logs = tables.values.flatMap { m ->
      sides.flatMap { a -> sides.filter { it != a }.map { b -> m[a.ordinal][b.ordinal] } }
    }.filter { it >= 0 }.map { log10(1.0 + it) }
    val lo = logs.minOrNull() ?: 0.0
    val hi = logs.maxOrNull() ?: 1.0
    return rooms.keys.joinToString(",", "[", "]") { name ->
      val m = tables.getValue(name)
      val e = buildList {
        for (a in sides) for (b in sides) {
          if (b.ordinal <= a.ordinal) continue
          val c = listOf(m[a.ordinal][b.ordinal], m[b.ordinal][a.ordinal]).filter { it >= 0 }.minOrNull() ?: continue
          val t = if (hi > lo) (log10(1.0 + c) - lo) / (hi - lo) else 0.5
          add("[${a.ordinal},${b.ordinal},${d(t)}]")
        }
      }.joinToString(",", "[", "]")
      "{p:[[0,.5,0],[1,.5,0],[2,.5,0],[3,.5,0]],e:$e}"
    }
  }

  // ---------- panels ----------

  private fun FlowContent.subList(level: Int) {
    val used = root.recurseMap.flatten().toSet()
    if (exact) {
      div(classes = "flex flex-wrap gap-x-4 gap-y-1 font-mono text-[11px] text-slate-500") {
        span(classes = "text-slate-400") { +"level-$level port rooms used by $focus (ports, west → east):" }
        for (name in rooms.keys.filter { it in used }) {
          val pr = portRoom(level, name)
          span {
            span(classes = "text-slate-300") { +"$name " }
            +"${pr.portCount}p ${costShort(pr.shortest(west, east))}"
          }
        }
      }
      return
    }
    div(classes = "flex flex-wrap gap-x-4 gap-y-1 font-mono text-[11px] text-slate-500") {
      span(classes = "text-slate-400") { +"level-$level tables used by $focus (↔ west → east, ↕ north → south):" }
      for (name in rooms.keys.filter { it in used }) {
        val m = mats[level].getValue(name)
        span {
          span(classes = "text-slate-300") { +"$name " }
          +"↔${costShort(m[west.ordinal][east.ordinal])} ↕${costShort(m[Direction.NORTH.ordinal][Direction.SOUTH.ordinal])}"
        }
      }
    }
  }

  private fun FlowContent.matrix(level: Int) {
    val m = mats[level].getValue(focus)
    div(classes = "flex flex-wrap items-start gap-4") {
      table(classes = "font-mono text-xs") {
        tr {
          th(classes = "px-2 text-left font-normal text-slate-600") { +"in \\ out" }
          sides.forEach { th(classes = "px-2 text-right font-normal text-slate-500") { +sideName(it) } }
        }
        for (a in sides) {
          tr {
            th(classes = "px-2 text-left font-normal text-slate-500") { +sideName(a) }
            for (b in sides) {
              val v = m[a.ordinal][b.ordinal]
              td(
                classes = "px-2 text-right " + when {
                  a == west && b == east -> "rounded bg-amber-400/15 text-amber-200"
                  v < 0 -> "text-slate-700"
                  else -> "text-slate-400"
                },
              ) { +if (v < 0) "—" else fmt(v) }
            }
          }
        }
      }
      p(classes = "max-w-xs text-xs text-slate-500") {
        +"$focus's new level-$level table. Every room gets one; the next step 3 substitutes these."
      }
    }
  }

  private fun FlowContent.portList(level: Int) {
    val pr = portRoom(level)
    div(classes = "space-y-0.5 font-mono text-xs text-slate-400") {
      div(classes = "text-slate-500") {
        +"$focus's new level-$level port room: ${plural(pr.portCount, "port")}, west → east ${costShort(pr.shortest(west, east))}. "
        +"Every room gets one; the next step 3 substitutes these."
      }
      for (s in sides) {
        val offs = pr.ports[s.ordinal]
        div {
          span(classes = "inline-block w-14") { style = "color:${SIDE_COLORS[s.ordinal]}"; +sideName(s) }
          +plural(offs.size, "port")
          if (offs.isNotEmpty()) {
            span(classes = "text-slate-600") { +" at " }
            +offs.take(TABLE_MAX).joinToString(", ") { fmt(it) }
            if (offs.size > TABLE_MAX) span(classes = "text-slate-600") { +" +${offs.size - TABLE_MAX} more" }
            span(classes = "text-slate-600") { +" of ${fmt(side(level))}" }
          }
        }
      }
    }
  }

  private fun FlowContent.legend(steps: Boolean) {
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      if (!steps) {
        swatch("#475569", "floor")
        swatch("#0f172a", "wall")
        sides.forEach { swatch(SIDE_COLORS[it.ordinal], "to ${sideName(it)}") }
        if (exact) span { +"dots: ports · ✕: dropped" }
      } else {
        span(classes = "inline-flex items-center gap-1.5") {
          span(classes = "inline-block h-2.5 w-10 rounded-sm") {
            style = "background:linear-gradient(90deg,hsl(170,75%,55%),hsl(95,75%,55%),hsl(20,75%,55%))"
          }
          +"cheap → costly crossing"
        }
        if (exact) {
          swatch("#34d399", "port linked to neighbour")
          swatch("#f43f5e", "port facing a wall")
          swatch("#fbbf24", "port on the outer edge")
        }
        swatch("rgba(52,211,153,.45)", "reached by Dijkstra")
        swatch("#fbbf24", "shortest path")
        span { +"right: $focus west → east per level, and the depth left" }
      }
    }
  }

  // ---------- canvas ----------

  private fun FlowContent.board(block: DIV.() -> Unit) =
    div(classes = "flex justify-center rounded-md bg-slate-950/60 p-2", block = block)

  /** A canvas drawn by [DRAW_JS]; [data] adds the frame's fields to the script's `o` object. */
  private fun FlowContent.canvas(spanMs: Long, data: String) {
    div(classes = "w-full max-w-full") {
      unsafe {
        +(
          """<canvas data-d12s="1" width="${CANVAS_W * SCALE}" height="${CANVAS_H * SCALE}" """ +
            """style="display:block;width:100%;max-width:${CANVAS_W}px;height:auto;margin:0 auto" role="img" """ +
            """aria-label="room maps and the algorithm's steps"></canvas>"""
          )
      }
      script {
        unsafe {
          +"(()=>{const o={w:$CANVAS_W,h:$CANVAS_H,ms:$spanMs,n:$DEPTH,root:${js(focus.toString())},"
          +"nm:${js(roomNames)},rm:$roomMaps,rec:${js(rootRecurse)},mr:$munRows,mc:$munCols,R:$recRows,C:$recCols,"
          +"$data};"
          +DRAW_JS
          +"})();"
        }
      }
    }
  }

  private val roomNames: String = rooms.keys.joinToString("")
  private val roomMaps: String = rooms.values.joinToString(",", "[", "]") { room ->
    "'" + room.mundaneMap.joinToString("") { row -> row.joinToString("") { if (it.isWalkable) "." else "#" } } + "'"
  }
  private val rootRecurse: String = root.recurseMap.joinToString("") { it.joinToString("") }

  private fun table(m: Array<LongArray>): String =
    m.joinToString(",", "[", "]") { row -> row.joinToString(",", "[", "]") { "$it" } }

  private fun pts(s: Search): String = s.points.joinToString(",", "[", "]") { (px, py) -> "${d(px)},${d(py)}" }

  private fun FlowContent.stepTag(n: Int) {
    span(classes = "mr-1 rounded bg-amber-400/15 px-1.5 py-0.5 font-mono text-xs text-amber-200") { +"Step $n" }
  }

  private fun FlowContent.swatch(color: String, label: String) {
    span(classes = "inline-flex items-center gap-1.5") {
      span(classes = "inline-block h-2.5 w-2.5 rounded-sm border border-slate-700") { style = "background:$color" }
      +label
    }
  }

  private fun FlowContent.narrative(block: P.() -> Unit) = p(classes = "text-sm text-slate-300 min-h-10", block = block)

  private fun FlowContent.statLine(block: DIV.() -> Unit) =
    div(classes = "flex flex-wrap items-baseline gap-x-6 gap-y-1 font-mono text-xs text-slate-500", block = block)

  private fun FlowContent.answer(name: String, value: String) {
    div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
      span(classes = "text-slate-400") { +"$name = " }
      span(classes = "text-lg font-semibold text-emerald-300") { +value }
    }
  }

  // ---------- search ----------

  /**
   * One run of [Day12Solver.borderDistances] from [Search.cost] (-1: none), with the path as a polyline in cell
   * units, the cells it crosses, and per cell the cheapest cost Dijkstra settled it at (-1: never).
   */
  private class Search(
    val cost: Long,
    val points: List<Pair<Double, Double>>,
    val cells: List<Int>,
    val settled: LongArray,
    val nodes: Int = 0,
  )

  /** Tiles a side at depth [k]. */
  private fun side(k: Int): Long {
    var s = munCols.toLong()
    repeat(k) { s *= recCols }
    return s
  }

  private fun <V> sub(map: Map<Char, V>, c: Char): V = map[c] ?: error("Unknown room identifier: '$c'")

  private fun sidePoint(r: Int, c: Int, s: Direction): Pair<Double, Double> = when (s) {
    Direction.NORTH -> c + 0.5 to r.toDouble()
    Direction.SOUTH -> c + 0.5 to r + 1.0
    Direction.WEST -> c.toDouble() to r + 0.5
    Direction.EAST -> c + 1.0 to r + 0.5
  }

  private fun onBorder(rows: Int, cols: Int, r: Int, c: Int, s: Direction) = when (s) {
    Direction.NORTH -> r == 0
    Direction.SOUTH -> r == rows - 1
    Direction.WEST -> c == 0
    Direction.EAST -> c == cols - 1
  }

  /**
   * [Day12Solver.borderDistances] from side [entry] to side [exit], remembering how each state was reached; [full]
   * keeps going after the best exit is found, to show everything the search can reach.
   */
  private fun <T> search(
    grid: Grid<T>,
    entry: Direction,
    exit: Direction,
    full: Boolean = false,
    cellCost: (T) -> Array<LongArray>,
  ): Search {
    val rows = grid.rows
    val cols = grid.cols
    fun idx(r: Int, c: Int, d: Direction) = ((r * cols + c) shl 2) or d.ordinal
    val best = LongArray(rows * cols * 4) { -1L }
    val parent = IntArray(rows * cols * 4) { -1 }
    val settled = LongArray(rows * cols) { -1L }
    val queue = PriorityQueue<Pair<Long, Int>>(compareBy { it.first })
    for (r in 0 until rows) for (c in 0 until cols) {
      if (!onBorder(rows, cols, r, c, entry)) continue
      best[idx(r, c, entry)] = 0L
      queue.add(0L to idx(r, c, entry))
    }
    var bestExit = -1L
    var exitState = -1
    while (queue.isNotEmpty()) {
      val (cost, s) = queue.poll()
      if (!full && bestExit != -1L && cost >= bestExit) break
      if (cost != best[s]) continue
      val cell = s shr 2
      if (settled[cell] == -1L) settled[cell] = cost
      val r = cell / cols
      val c = cell % cols
      val cross = cellCost(grid[r, c])[s and 3]
      for (out in sides) {
        val cc = cross[out.ordinal]
        if (cc == -1L) continue
        val ec = cost + cc
        if (out == exit && onBorder(rows, cols, r, c, exit) && (bestExit == -1L || ec < bestExit)) {
          bestExit = ec
          exitState = s
        }
        val nr = r + out.dRow
        val nc = c + out.dCol
        if (!grid.inBounds(nr, nc)) continue
        val ni = idx(nr, nc, out.opposite())
        if (best[ni] == -1L || ec + 1 < best[ni]) {
          best[ni] = ec + 1
          parent[ni] = s
          queue.add(ec + 1 to ni)
        }
      }
    }
    if (exitState < 0) return Search(-1L, emptyList(), emptyList(), settled)

    val states = generateSequence(exitState) { parent[it].takeIf { p -> p >= 0 } }.toList().asReversed()
    val points = ArrayList<Pair<Double, Double>>()
    val cells = ArrayList<Int>()
    states.forEachIndexed { i, s ->
      val cell = s shr 2
      val r = cell / cols
      val c = cell % cols
      cells += cell
      points += sidePoint(r, c, sides[s and 3])
      points += c + 0.5 to r + 0.5
      if (i == states.size - 1) points += sidePoint(r, c, exit)
    }
    return Search(bestExit, points, cells, settled)
  }

  /** Port [i] of [pr] as (side, offset along it). */
  private fun portAt(pr: PortRoom, i: Int): Pair<Direction, Long> {
    val s = sides.first { i < pr.portStart[it.ordinal + 1] }
    return s to pr.ports[s.ordinal][i - pr.portStart[s.ordinal]]
  }

  private fun portLabel(pr: PortRoom, i: Int): String {
    val (s, off) = portAt(pr, i)
    return "${sideName(s).first().uppercaseChar()}$off"
  }

  private fun pairColor(a: Direction, b: Direction): Int =
    PAIRS.indexOf(minOf(a.ordinal, b.ordinal) to maxOf(a.ordinal, b.ordinal)).takeIf { it >= 0 } ?: PAIRS.size

  /** The floor-plan tile of a level-0 port. */
  private fun portTile(s: Direction, off: Long): Pair<Int, Int> = when (s) {
    Direction.NORTH -> 0 to off.toInt()
    Direction.SOUTH -> munRows - 1 to off.toInt()
    Direction.WEST -> off.toInt() to 0
    Direction.EAST -> off.toInt() to munCols - 1
  }

  /** Every open border tile of [room] as (side, offset, kept as a port after pruning). */
  private fun rawPorts(room: Room): List<Triple<Direction, Long, Boolean>> {
    val pr = portRoom(0, room.name)
    return sides.flatMap { s ->
      val tiles = when (s) {
        Direction.NORTH -> (0 until munCols).map { 0 to it }
        Direction.SOUTH -> (0 until munCols).map { munRows - 1 to it }
        Direction.WEST -> (0 until munRows).map { it to 0 }
        Direction.EAST -> (0 until munRows).map { it to munCols - 1 }
      }
      tiles.filter { (r, c) -> room.mundane[r, c].isWalkable }.map { (r, c) ->
        val off = (if (s == Direction.NORTH || s == Direction.SOUTH) c else r).toLong()
        Triple(s, off, off in pr.ports[s.ordinal])
      }
    }
  }

  /** BFS on [room]'s floor plan from tile [from] to tile [to]: the tile indices along the way, or null. */
  private fun tilePath(room: Room, from: Pair<Int, Int>, to: Pair<Int, Int>): List<Int>? {
    val grid: Grid<Tile> = room.mundane
    val parent = IntArray(munRows * munCols) { -2 }
    val start = from.first * munCols + from.second
    val goal = to.first * munCols + to.second
    parent[start] = -1
    val queue = ArrayDeque(listOf(start))
    while (queue.isNotEmpty()) {
      val i = queue.removeFirst()
      if (i == goal) break
      for (dir in sides) {
        val nr = i / munCols + dir.dRow
        val nc = i % munCols + dir.dCol
        if (grid.getOrNull(nr, nc)?.isWalkable != true) continue
        val ni = nr * munCols + nc
        if (parent[ni] != -2) continue
        parent[ni] = i
        queue.addLast(ni)
      }
    }
    if (parent[goal] == -2) return null
    return generateSequence(goal) { parent[it].takeIf { p -> p >= 0 } }.toList().asReversed()
  }

  /** [tiles] as a polyline in tile units, from side [a] of the first tile to side [b] of the last. */
  private fun tilePoints(tiles: List<Int>, a: Direction, b: Direction): String {
    val pts = ArrayList<Pair<Double, Double>>()
    pts += sidePoint(tiles.first() / munCols, tiles.first() % munCols, a)
    tiles.forEach { pts += it % munCols + 0.5 to it / munCols + 0.5 }
    pts += sidePoint(tiles.last() / munCols, tiles.last() % munCols, b)
    return pts.joinToString(",", "[", "]") { (px, py) -> "${d(px)},${d(py)}" }
  }

  /**
   * [Day12Solver.PortGraph] over [focus]'s cells filled with [subRooms], from the west-edge ports to the cheapest
   * east-edge port, port by port. A cell's settle cost is the cheapest of its ports.
   */
  private fun portSearch(subRooms: Map<Char, PortRoom>): Search {
    val g = PortGraph(root.recurse, subRooms)
    val parent = IntArray(g.nodeCell.size) { -1 }
    val best = g.distancesFrom(g.borderNodes[west.ordinal], parent)
    val settled = LongArray(recRows * recCols) { -1L }
    best.forEachIndexed { node, v ->
      val cell = g.nodeCell[node]
      if (v >= 0 && (settled[cell] < 0 || v < settled[cell])) settled[cell] = v
    }
    val end = g.borderNodes[east.ordinal].filter { best[it] >= 0L }.minByOrNull { best[it] }
      ?: return Search(-1L, emptyList(), emptyList(), settled, g.nodeCell.size)

    val (points, cells) = trail(g, parent, end)
    return Search(best[end], points, cells, settled, g.nodeCell.size)
  }

  /** The path to [end] through [parent] links, as a polyline in cell units and the cells it crosses. */
  private fun trail(g: PortGraph, parent: IntArray, end: Int): Pair<List<Pair<Double, Double>>, List<Int>> {
    val nodes = generateSequence(end) { parent[it].takeIf { p -> p >= 0 } }.toList().asReversed()
    val points = ArrayList<Pair<Double, Double>>()
    val cells = ArrayList<Int>()
    nodes.forEachIndexed { i, node ->
      val cell = g.nodeCell[node]
      if (i > 0 && g.nodeCell[nodes[i - 1]] == cell) points += cell % recCols + 0.5 to cell / recCols + 0.5
      if (cells.lastOrNull() != cell) cells += cell
      points += portPoint(g, node)
    }
    return points to cells
  }

  /**
   * Exact step 4 of round [i], per entry side in [ENTRY_ORDER]: Dijkstra from all of that edge's ports shows how far
   * the search reaches; from each kept port on it, one path to every other port it connects to (at most [MAX_PAIRS]
   * per side), checked against the port room's distances.
   */
  private fun portRound(i: Int): List<SideRun> {
    val g = PortGraph(root.recurse, ports[i - 1])
    val pr = portRoom(i)
    val node = IntArray(pr.portCount) { k ->
      val (s, off) = portAt(pr, k)
      val at = g.borderOffsets[s.ordinal].indexOfFirst { it == off }
      check(at >= 0) { "Round $i: port $k is not on the edge" }
      g.borderNodes[s.ordinal][at]
    }
    return ENTRY_ORDER.map { a ->
      val reach = g.distancesFrom(g.borderNodes[a.ordinal])
      val settled = LongArray(recRows * recCols) { -1L }
      reach.forEachIndexed { n, v ->
        val cell = g.nodeCell[n]
        if (v >= 0 && (settled[cell] < 0 || v < settled[cell])) settled[cell] = v
      }
      val paths = ArrayList<Pair<Int, Search>>()
      for (k in pr.portStart[a.ordinal] until pr.portStart[a.ordinal + 1]) {
        if (paths.size >= MAX_PAIRS) break
        val parent = IntArray(g.nodeCell.size) { -1 }
        val best = g.distancesFrom(intArrayOf(node[k]), parent)
        for (l in 0 until pr.portCount) {
          if (l == k || pr.dist[k][l] < 0 || paths.size >= MAX_PAIRS) continue
          check(best[node[l]] == pr.dist[k][l]) { "Round $i port $k→$l: ${best[node[l]]} vs ${pr.dist[k][l]}" }
          val (points, cells) = trail(g, parent, node[l])
          paths += pairColor(a, portAt(pr, l).first) to Search(pr.dist[k][l], points, cells, LongArray(0))
        }
      }
      SideRun(a, settled, paths)
    }
  }

  private fun portPoint(g: PortGraph, node: Int): Pair<Double, Double> {
    val cell = g.nodeCell[node]
    val room = g.cellRooms[cell]
    val (s, off) = portAt(room, node - g.nodeBase[cell])
    val len = if (s == Direction.NORTH || s == Direction.SOUTH) room.width else room.height
    val f = (off + 0.5) / len
    val r = cell / recCols
    val c = cell % recCols
    return when (s) {
      Direction.NORTH -> c + f to r.toDouble()
      Direction.SOUTH -> c + f to r + 1.0
      Direction.WEST -> c.toDouble() to r + f
      Direction.EAST -> c + 1.0 to r + f
    }
  }

  private companion object {
    /** The room and depth [Day12Solver.solvePart1] and [Day12Solver.solvePart2] use. */
    const val ROOT = 'T'
    const val DEPTH = 9

    val OPEN: Array<LongArray> = Array(4) { LongArray(4) { 0L } }
    val SHUT: Array<LongArray> = Array(4) { LongArray(4) { -1L } }

    /** Unordered pairs of different sides, as enum ordinals, and their colours. */
    val PAIRS = listOf(0 to 1, 2 to 3, 0 to 2, 0 to 3, 1 to 2, 1 to 3)
    val PAIR_COLORS = listOf("#a78bfa", "#fbbf24", "#f472b6", "#38bdf8", "#34d399", "#fb923c", "#e2e8f0")

    /** Most paths drawn per entry side on one Dijkstra frame. */
    const val MAX_PAIRS = 60

    /** The order step 4 searches from each side: west first, as the walk itself, then clockwise. */
    val ENTRY_ORDER = listOf(Direction.WEST, Direction.NORTH, Direction.EAST, Direction.SOUTH)

    /** Most ports listed in a table or list. */
    const val TABLE_MAX = 10

    /** Per side (enum order north, south, west, east). */
    val SIDE_COLORS = listOf("#a78bfa", "#34d399", "#fbbf24", "#38bdf8")

    fun sideName(d: Direction) = d.name.lowercase()

    fun plural(k: Int, word: String) = "${fmt(k)} $word${if (k == 1) "" else "s"}"

    fun costText(v: Long) = if (v < 0) "unreachable" else "${fmt(v)} steps"

    fun costShort(v: Long) = if (v < 0) "—" else fmt(v)

    /** [v] in at most about 5 characters, for labels under small pictures. */
    fun short(v: Long): String = when {
      v < 0 -> "—"
      v < 10_000 -> "$v"
      else -> {
        val e = log10(v.toDouble()).toInt()
        val m = v / Math.pow(10.0, e.toDouble())
        String.format(Locale.ROOT, "%.1fe%d", m, e)
      }
    }

    fun d(x: Double): String = ((x * 1e4).roundToLong() / 1e4).toString()

    fun fmt(v: Long): String = String.format(Locale.ROOT, "%,d", v)

    fun fmt(v: Int): String = fmt(v.toLong())

    /** [s] as a single-quoted JS string literal, safe inside a script element. */
    fun js(s: String): String = buildString {
      append('\'')
      for (ch in s) when {
        ch == '\\' || ch == '\'' -> append('\\').append(ch)
        ch == '<' || ch.code < 0x20 || ch.code > 0x7e -> append("\\u").append(String.format(Locale.ROOT, "%04x", ch.code))
        else -> append(ch)
      }
      append('\'')
    }

    const val CANVAS_W = 880
    const val CANVAS_H = 620
    const val SCALE = 2

    const val INTRO_MS = 7_000L
    const val CONVERT_HOLD_MS = 11_000L
    const val CONVERT_MS = 8_000L
    const val GALLERY_MS = 3_500L
    const val ALL_PATHS_HOLD_MS = 7_500L
    const val ALL_PATHS_MS = 4_500L
    /** Each side's frame in step 2, animation included. */
    const val SIDE_MS = 1_000L
    const val FIRST_ROUND_MS = 6_000L

    /** A step-4 frame that searches from all four sides; the first one longer, to follow it. */
    const val DIJ_FIRST_MS = 12_000L
    const val DIJ_MS = 8_000L
    const val DIJ_ANIM_MS = 10_000L
    const val ROUND_MS = 3_500L
    const val RESULT_MS = 5_000L

    /** Pressing Play on a break: the frame was already shown, so move on after this. */
    const val RESUME_MS = 400L

    /** Frames shorter than this show their final state without animating; animations never last longer than [ANIM_MAX_MS]. */
    const val MIN_ANIM_MS = 200L
    const val ANIM_MAX_MS = 2_600L

    /**
     * Draws `o` on its canvas. "parse": the root's input block (header `hd`) read line by line, each character
     * flying into the letter grid or the floor plan. "gallery": every room's floor plan popping in, labelled with `lb`.
     * "allpaths": every room with step 2's paths `ap` drawn at once. "maze": the root's floor plan with step 2's paths `ps` from side `en`, and
     * its table `tb` filling up to row `row`. "glyph": the root's cells, each turning from its letter into its room's
     * connections `gl`. "dijk": the same cells lit in the order Dijkstra settles them (`sv`), then the path `pt`.
     * The last two show on the right the root's west → east cost per level (`a`) and the depth left (`dl`).
     * `ms` is the animation's length; negative when paused, which shows the state before it (u = 0); 0 for a still.
     * HTMX runs inline scripts in swapped content.
     */
    const val DRAW_JS = """
const cv=document.querySelector('#viz canvas[data-d12s]');if(!cv)return;
const x=cv.getContext('2d'),W=o.w,H=o.h;x.setTransform(cv.width/W,0,0,cv.height/H,0,0);
const AMB='#fbbf24',MUT='#64748b',GRN='#34d399',RED='#f43f5e',SC=['#a78bfa','#34d399','#fbbf24','#38bdf8'],SN=['north','south','west','east'];
const RM={},GL={};for(let i=0;i<o.nm.length;i++){RM[o.nm[i]]=o.rm[i];if(o.gl)GL[o.nm[i]]=o.gl[i];}
const hue=ch=>(ch.charCodeAt(0)*137)%360,heat=(t,a)=>'hsla('+(170-150*t)+',75%,55%,'+(a==null?1:a)+')';
const MONO=px=>px+'px ui-monospace,monospace';
function img(w,h,open){const c=document.createElement('canvas');c.width=w;c.height=h;const g=c.getContext('2d'),d=g.createImageData(w,h);
 for(let r=0;r<h;r++)for(let q=0;q<w;q++){const f=open(r,q),i=(r*w+q)*4;d.data[i]=f?71:15;d.data[i+1]=f?85:23;d.data[i+2]=f?105:42;d.data[i+3]=255;}
 g.putImageData(d,0,0);return c;}
const room=n=>img(o.mc,o.mr,(r,q)=>RM[n][r*o.mc+q]==='.');
const ease=u=>u<.5?2*u*u:1-Math.pow(-2*u+2,2)/2,clamp=v=>Math.max(0,Math.min(1,v));
const S=H-20,X0=10,Y0=10;
function sideMid(r,c,s){return s===0?[c+.5,r]:s===1?[c+.5,r+1]:s===2?[c,r+.5]:[c+1,r+.5];}
function polyline(P,u,col,lw){if(P.length<2)return null;const L=[0];for(let i=1;i<P.length;i++)L.push(L[i-1]+Math.hypot(P[i][0]-P[i-1][0],P[i][1]-P[i-1][1]));
 const tot=L[L.length-1]*u;let hx=P[0][0],hy=P[0][1];
 const run=()=>{x.beginPath();x.moveTo(P[0][0],P[0][1]);for(let i=1;i<P.length;i++){if(L[i]<=tot){x.lineTo(P[i][0],P[i][1]);hx=P[i][0];hy=P[i][1];}
  else{const t=(tot-L[i-1])/((L[i]-L[i-1])||1);hx=P[i-1][0]+(P[i][0]-P[i-1][0])*t;hy=P[i-1][1]+(P[i][1]-P[i-1][1])*t;x.lineTo(hx,hy);break;}}x.stroke();};
 x.lineJoin='round';x.lineCap='round';x.strokeStyle='rgba(2,6,23,.75)';x.lineWidth=lw+2.5;run();x.strokeStyle=col;x.lineWidth=lw;run();return [hx,hy];}
function dot(px,py,c,r){x.beginPath();x.arc(px,py,r,0,7);x.fillStyle=c;x.fill();x.strokeStyle='#020617';x.lineWidth=1.5;x.stroke();}
function parse(u){const mun=RM[o.root],lines=[o.hd,''];
 for(let r=0;r<o.R;r++)lines.push(o.rec.slice(r*o.C,(r+1)*o.C));lines.push('');
 for(let r=0;r<o.mr;r++)lines.push(mun.slice(r*o.mc,(r+1)*o.mc));
 const LH=Math.min(13,(H-50)/lines.length),FS=LH*.8,tx=22,ty=34;x.font=MONO(FS);const cw=x.measureText('M').width;
 const gx1=tx+cw*Math.max(o.C,o.mc)+46,s=Math.min((W-gx1-50)/2,H-120),gx2=gx1+s+36,gy=(H-s)/2+12,cs=s/o.C,ts=s/o.mc,tr=s/o.mr;
 const R0=2,M0=3+o.R,hdEnd=.07,recA=.07,recL=.43,munA=.52,munL=.43;
 // Row r's characters leave its text line one by one over the first half of its window and land by its end;
 // rows start L/n apart, so only one line is emptying at a time.
 const rowWin=(a,L,n,r)=>[a+r*L/n,L/n*1.6];
 const bw=cw*Math.max(o.C,o.mc,o.hd.length)+16;
 x.fillStyle='rgba(15,23,42,.6)';x.fillRect(tx-8,ty-LH,bw,LH*lines.length+10);
 const live=i=>{if(i===0)return u<hdEnd;const rec=i>=R0&&i<R0+o.R;if(!rec&&i<M0)return false;
  const [a,d]=rec?rowWin(recA,recL,o.R,i-R0):rowWin(munA,munL,o.mr,i-M0);return u>=a&&u<a+d*.5;};
 x.textAlign='left';x.font=MONO(FS);
 lines.forEach((ln,i)=>{const on=o.ms&&live(i);
  if(on){x.fillStyle='rgba(251,191,36,.14)';x.fillRect(tx-8,ty+(i-1)*LH+2,bw,LH);}
  if(i===0){x.fillStyle=on?'#fde68a':u>=hdEnd?'#334155':'#94a3b8';x.fillText(ln,tx,ty);return;}
  const rec=i>=R0&&i<R0+o.R;if(!rec&&i<M0)return;
  const n=rec?o.C:o.mc,[a,d]=rec?rowWin(recA,recL,o.R,i-R0):rowWin(munA,munL,o.mr,i-M0);
  x.fillStyle=on?'#fde68a':'#94a3b8';
  for(let c=0;c<n;c++)if(u<=a+c/n*d*.5)x.fillText(ln[c],tx+c*cw,ty+i*LH);});
 const ha=clamp(u/hdEnd);x.globalAlpha=ha;x.fillStyle=AMB;x.font='bold 20px ui-monospace,monospace';x.fillText('Room '+o.root,gx1,gy-40);x.globalAlpha=1;
 x.font=MONO(11);x.fillStyle=MUT;x.fillText('recurse map → room letters',gx1,gy-12);x.fillText('mundane map → floor plan',gx2,gy-12);
 x.fillStyle='#0b1220';x.fillRect(gx1,gy,s,s);x.fillRect(gx2,gy,s,s);
 x.strokeStyle='rgba(148,163,184,.25)';x.lineWidth=1;x.strokeRect(gx1,gy,s,s);x.strokeRect(gx2,gy,s,s);
 const fly=[];
 for(let r=0;r<o.R;r++){const [a,d]=rowWin(recA,recL,o.R,r);for(let c=0;c<o.C;c++){const st=a+c/o.C*d*.5,p=clamp((u-st)/(d*.5)),nm=o.rec[r*o.C+c];
  const ex=gx1+(c+.5)*cs,ey=gy+(r+.5)*s/o.R;
  if(p>=1){x.font=MONO(Math.max(8,Math.min(16,cs*.6)));x.textAlign='center';x.textBaseline='middle';x.fillStyle='hsl('+hue(nm)+',60%,72%)';x.fillText(nm,ex,ey);x.textBaseline='alphabetic';}
  else if(p>0)fly.push([nm,tx+(c+.5)*cw,ty+(R0+r)*LH-FS*.35,ex,ey,p,'hsl('+hue(nm)+',70%,72%)',Math.max(8,Math.min(16,cs*.6))]);}}
 for(let r=0;r<o.mr;r++){const [a,d]=rowWin(munA,munL,o.mr,r);for(let c=0;c<o.mc;c++){const st=a+c/o.mc*d*.5,p=clamp((u-st)/(d*.5)),ch=mun[r*o.mc+c];
  const ex=gx2+c*ts,ey=gy+r*tr;
  if(p>=1){x.fillStyle=ch==='.'?'#475569':'#0f172a';x.fillRect(ex,ey,ts+.5,tr+.5);}
  else if(p>0)fly.push([ch,tx+(c+.5)*cw,ty+(M0+r)*LH-FS*.35,ex+ts/2,ey+tr/2,p,ch==='.'?'#cbd5e1':'#64748b',Math.max(9,ts*.8)]);}}
 x.textAlign='center';x.textBaseline='middle';
 fly.forEach(([ch,sx,sy,ex,ey,p,col,fe])=>{const e=ease(p),px=sx+(ex-sx)*e,py=sy+(ey-sy)*e-Math.sin(p*Math.PI)*30;
  x.font=MONO(FS+(fe-FS)*e);x.globalAlpha=.4+.6*p;x.fillStyle=col;x.fillText(ch,px,py);x.globalAlpha=1;});
 x.textBaseline='alphabetic';x.textAlign='left';}
function layout(){const n=o.nm.length,cols=Math.max(1,Math.ceil(Math.sqrt(n*W/H))),rows=Math.ceil(n/cols),cw=(W-20)/cols,ch=(H-20)/rows,
  lab=o.lb.length?28:16,t=Math.max(8,Math.min(cw-14,ch-lab-10)),sc=t/Math.max(o.mc,o.mr);
 return o.nm.split('').map((nm,i)=>{const cx=10+(i%cols)*cw+cw/2,cy=10+Math.floor(i/cols)*ch,w=o.mc*sc,h=o.mr*sc;return {nm,i,x0:cx-w/2,y0:cy+4,w,h,cx,cy,sc};});}
function tile(L,nm,a){x.globalAlpha=a;x.imageSmoothingEnabled=false;x.drawImage(room(nm),L.x0,L.y0,L.w,L.h);
 if(nm===o.root){x.strokeStyle=AMB;x.lineWidth=2;x.strokeRect(L.x0-3,L.y0-3,L.w+6,L.h+6);}
 x.textAlign='center';x.font=MONO(11);x.fillStyle=nm===o.root?AMB:'hsl('+hue(nm)+',60%,70%)';x.fillText(nm,L.cx,L.y0+L.h+14);x.globalAlpha=1;}
function labels(L,a){if(!o.lb.length||a<=0)return;x.globalAlpha=a;x.textAlign='center';x.font=MONO(10);x.fillStyle='#94a3b8';x.fillText(o.lb[L.i],L.cx,L.y0+L.h+27);x.globalAlpha=1;}
function gallery(u){const n=o.nm.length;layout().forEach(L=>{const p=o.ms?clamp((u-L.i/n*.8)/.2):1;if(p<=0)return;
 const k=.7+.3*ease(p),w=L.w*k,h=L.h*k;tile({...L,x0:L.cx-w/2,y0:L.y0+(L.h-h)/2,w,h},L.nm,p);labels(L,p);});}
const PCOL=['#a78bfa','#fbbf24','#f472b6','#38bdf8','#34d399','#fb923c','#e2e8f0'];
function portDot(px,py,s,kept,r){if(kept){dot(px,py,SC[s],r);return;}x.strokeStyle='#94a3b8';x.lineWidth=1.2;x.beginPath();
 x.moveTo(px-r,py-r);x.lineTo(px+r,py+r);x.moveTo(px+r,py-r);x.lineTo(px-r,py+r);x.stroke();}
function portXY(s,off,ox,oy,ts){const [r,c]=s===0?[0,off]:s===1?[o.mr-1,off]:s===2?[off,0]:[off,o.mc-1],m=sideMid(r,c,s);return [ox+m[0]*ts,oy+m[1]*ts];}
function allpaths(u){const k=o.ms?ease(clamp(u/.85)):1;layout().forEach(L=>{tile(L,L.nm,1);const ts=L.w/o.mc;
 (o.ap[L.i]||[]).forEach(([pi,a,b,t])=>{if(!t.length)return;const pt=(i,sd)=>{const r=Math.floor(i/o.mc),c=i%o.mc,m=sideMid(r,c,sd);return [L.x0+m[0]*ts,L.y0+m[1]*ts];};
  const P=[pt(t[0],a)];t.forEach(i=>P.push([L.x0+(i%o.mc+.5)*ts,L.y0+(Math.floor(i/o.mc)+.5)*ts]));P.push(pt(t[t.length-1],b));
  x.save();x.globalAlpha=.9;polyline(P,k,PCOL[pi],Math.max(1.2,ts*.35));x.restore();});
 ((o.apd||[])[L.i]||[]).forEach(([s,off,kept])=>{const [px,py]=portXY(s,off,L.x0,L.y0,ts);portDot(px,py,s,kept,2.2);});
 labels(L,o.ms?clamp((u-.85)/.15):1);});}
function maze(u){const sc=S/Math.max(o.mc,o.mr),M=(px,py)=>[X0+px*sc,Y0+py*sc];
 x.imageSmoothingEnabled=false;x.drawImage(room(o.root),X0,Y0,o.mc*sc,o.mr*sc);
 const e=o.en,ew=6;x.fillStyle=SC[e];x.globalAlpha=.8;
 if(e===0)x.fillRect(X0,Y0-ew/2,o.mc*sc,ew);if(e===1)x.fillRect(X0,Y0+o.mr*sc-ew/2,o.mc*sc,ew);
 if(e===2)x.fillRect(X0-ew/2,Y0,ew,o.mr*sc);if(e===3)x.fillRect(X0+o.mc*sc-ew/2,Y0,ew,o.mr*sc);x.globalAlpha=1;
 o.ps.forEach(p=>{const P=[];for(let i=0;i<p.pt.length;i+=2)P.push(M(p.pt[i],p.pt[i+1]));const h=polyline(P,u,SC[p.c],4);
  if(h){dot(P[0][0],P[0][1],SC[e],5);if(u>=1)dot(P[P.length-1][0],P[P.length-1][1],SC[p.c],5);else dot(h[0],h[1],'#f8fafc',3.5);}});
 o.pd.forEach(([s,off,kept])=>{const [px,py]=portXY(s,off,X0,Y0,sc);portDot(px,py,s,kept,kept?4:5);});
 const n=o.tl.length,tx=S+40,ty=40,lw=n>4?34:44,cw=(W-tx-12-lw)/Math.max(1,n),rh=Math.min(26,(H-ty-110)/(n+1)),fs=n>6?9:11,hr=new Set(o.hr);
 x.font=MONO(11);x.fillStyle=MUT;x.textAlign='left';x.fillText(o.tt,tx,ty-14);x.font=MONO(fs);
 x.textAlign='right';for(let b=0;b<n;b++){x.fillStyle=SC[o.tc[b]];x.fillText(o.tl[b].slice(0,5),tx+lw+cw*(b+1),ty+8);}
 for(let a=0;a<n;a++){const y=ty+18+(a+1)*rh,cur=hr.has(a);if(cur){x.fillStyle='rgba(148,163,184,.12)';x.fillRect(tx-4,y-rh*.7,W-tx-8,rh-2);}
  x.textAlign='left';x.fillStyle=SC[o.tc[a]];x.fillText(o.tl[a].slice(0,5),tx,y);x.textAlign='right';
  for(let b=0;b<n;b++){const v=o.tb[a][b],todo=a>=o.fr||(cur&&u<=0);x.fillStyle=todo?'#334155':cur&&b!==a&&u<1?'#475569':v<0?'#334155':cur?'#f1f5f9':'#94a3b8';
   x.fillText(todo?'·':v<0?'—':v.toLocaleString('en-US'),tx+lw+cw*(b+1),y);}}
 x.textAlign='left';x.fillStyle=MUT;x.font=MONO(11);o.tf.split('|').forEach((t,i)=>x.fillText(t,tx,ty+18+(n+2)*rh+i*16));}
const DR=[-1,1,0,0],DC=[0,0,-1,1],OPP=[1,0,3,2],KEYS={};for(const nm in GL)KEYS[nm]=new Set(GL[nm].p.map(([s,f,k])=>s+':'+k));
function cells(u,sweep){const cs=S/Math.max(o.C,o.R),N=o.R*o.C,lw=Math.max(2,cs*.14);
 for(let r=0;r<o.R;r++)for(let c=0;c<o.C;c++){const i=r*o.C+c,nm=o.rec[i],px=X0+c*cs,py=Y0+r*cs,cx=px+cs/2,cy=py+cs/2;
  x.fillStyle='#0f172a';x.fillRect(px,py,cs,cs);x.strokeStyle='rgba(148,163,184,.14)';x.lineWidth=1;x.strokeRect(px,py,cs,cs);
  const g=clamp(sweep?(u*1.25*N-i)/(N*.08):1);
  if(g<1){x.globalAlpha=1-g;x.textAlign='center';x.textBaseline='middle';x.font=MONO(Math.max(8,Math.min(14,cs*.45)));
   x.fillStyle='hsl('+hue(nm)+',60%,72%)';x.fillText(nm,cx,cy);x.textBaseline='alphabetic';x.globalAlpha=1;}
  if(g>0){x.globalAlpha=g;const G=GL[nm]||{p:[],e:[]},m=G.p.map(([s,f])=>s===0?[px+f*cs,py]:s===1?[px+f*cs,py+cs]:s===2?[px,py+f*cs]:[px+cs,py+f*cs]);
   G.e.forEach(q=>{x.strokeStyle=heat(q[2]);x.lineWidth=lw;x.lineCap='round';x.beginPath();x.moveTo(m[q[0]][0],m[q[0]][1]);x.lineTo(cx,cy);x.lineTo(m[q[1]][0],m[q[1]][1]);x.stroke();});
   if(o.lk)G.p.forEach(([s,f,k],q)=>{const nr=r+DR[s],nc=c+DC[s],rd=Math.max(1.6,cs*.075);
    if(nr<0||nr>=o.R||nc<0||nc>=o.C){x.beginPath();x.arc(m[q][0],m[q][1],rd+.8,0,7);x.strokeStyle=AMB;x.lineWidth=1.5;x.stroke();return;}
    dot(m[q][0],m[q][1],KEYS[o.rec[nr*o.C+nc]].has(OPP[s]+':'+k)?GRN:RED,rd);});
   x.font=MONO(Math.max(7,cs*.26));x.textAlign='left';x.fillStyle='hsla('+hue(nm)+',60%,72%,.55)';x.fillText(nm,px+2,py+Math.max(7,cs*.26));x.globalAlpha=1;}}
 return cs;}
function dijk(u){const cs=cells(1,false),SD=o.sd||[],n=Math.max(1,SD.length),still=!o.ms||u>=1;
 // One slot per entry side: its search spreads over the first 55%, then its paths draw. Finished: west's reach, every path.
 const at=u*n,j=still?0:Math.min(n-1,Math.floor(at)),f=still?1:at-j,fe=clamp(f/.55),fp=clamp((f-.55)/.45);
 const run=SD[j];
 if(run){const thr=still?1000:1000*fe;run.v.forEach((v,i)=>{if(v<0||v>thr)return;const t=v/1000;
   x.fillStyle='hsla('+(160-110*t)+',70%,50%,.28)';x.fillRect(X0+(i%o.C)*cs,Y0+Math.floor(i/o.C)*cs,cs,cs);});
  if(!still){const e=run.s,w=o.C*cs,h=o.R*cs;x.fillStyle=SC[e];x.globalAlpha=.85;
   if(e===0)x.fillRect(X0,Y0-3,w,6);if(e===1)x.fillRect(X0,Y0+h-3,w,6);if(e===2)x.fillRect(X0-3,Y0,6,h);if(e===3)x.fillRect(X0+w-3,Y0,6,h);x.globalAlpha=1;}}
 SD.forEach((sd,k)=>{const prog=still||k<j?1:k===j?fp:0;if(prog<=0)return;
  // Nudged a little each, so paths sharing a corridor run side by side.
  sd.p.forEach(([c,q],m)=>{const sh=((k*3+m)%7-3)*Math.min(1.6,cs*.05),Q=[];for(let i=0;i<q.length;i+=2)Q.push([X0+q[i]*cs+sh,Y0+q[i+1]*cs+sh]);
   x.save();x.globalAlpha=still?.9:k<j?.45:.95;const h=polyline(Q,o.ms&&!still?ease(prog):1,PCOL[c],2.2);
   if(h&&Q.length){dot(Q[0][0],Q[0][1],PCOL[c],3);if(prog>=1)dot(Q[Q.length-1][0],Q[Q.length-1][1],PCOL[c],3);}x.restore();});});
 // West → east, the walk itself: drawn with the west search, kept on top.
 const mp=still||j>0?1:fp,pr=new Set(o.pc);
 if(mp>=1){x.strokeStyle='rgba(251,191,36,.7)';x.lineWidth=1.5;pr.forEach(i=>x.strokeRect(X0+(i%o.C)*cs+1,Y0+Math.floor(i/o.C)*cs+1,cs-2,cs-2));}
 const P=[];for(let i=0;i<o.pt.length;i+=2)P.push([X0+o.pt[i]*cs,Y0+o.pt[i+1]*cs]);
 if(P.length){const k=o.ms&&!still?ease(mp):1;if(k>0){const h=polyline(P,k,AMB,3.5);dot(P[0][0],P[0][1],GRN,5);if(k>=1)dot(P[P.length-1][0],P[P.length-1][1],RED,5);else if(h)dot(h[0],h[1],'#f8fafc',4);}}}
function ladder(){const L0=S+34,L1=W-10,top=96,rh=(H-top-10)/(o.n+1),lm=Math.log10(1+Math.max(10,...o.a.filter(v=>v!=null)));
 x.textAlign='left';x.fillStyle=MUT;x.font=MONO(11);x.fillText('depth left',L0,22);x.fillStyle='#f1f5f9';x.font='bold 40px ui-monospace,monospace';x.fillText(String(o.dl),L0,64);
 x.font=MONO(11);x.fillStyle=MUT;x.fillText(o.root+' west → east · level · side',L0,top-8);
 for(let k=0;k<=o.n;k++){const y=top+k*rh,v=o.a[k];
  if(k===o.k){x.fillStyle='rgba(148,163,184,.10)';x.fillRect(L0-6,y,L1-L0+12,rh-4);}
  x.textAlign='left';x.fillStyle=k===o.k?'#e2e8f0':MUT;x.fillText(k+' · '+o.sz[k],L0,y+13);
  if(v!=null){x.textAlign='right';x.fillStyle=AMB;x.fillText(v.toLocaleString('en-US'),L1,y+26);
   x.fillRect(L0,y+31,Math.max(1,Math.log10(1+v)/lm*(L1-L0)),5);}}}
const draw=u=>{x.clearRect(0,0,W,H);x.fillStyle='#0b1220';x.fillRect(0,0,W,H);x.font=MONO(11);
 if(o.m==='parse')parse(u);else if(o.m==='gallery')gallery(u);else if(o.m==='allpaths')allpaths(u);else if(o.m==='maze')maze(ease(u));
 else{if(o.m==='glyph')cells(u,!!o.ms);else dijk(u);ladder();}};
if(o.ms<0){draw(0);return;}
if(!o.ms){draw(1);return;}
const t0=performance.now();
const tick=now=>{if(!cv.isConnected)return;const u=Math.min(1,(now-t0)/o.ms);draw(u);if(u<1)requestAnimationFrame(tick);};
requestAnimationFrame(tick);
"""
  }
}
