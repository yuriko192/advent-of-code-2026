package org.example.visualizer.viz

import kotlinx.html.*
import kotlin.random.Random
import org.example.solver.Day6Solver
import org.example.solver.Day6Solver.OrientedGrid

/**
 * Day 6 walk-through. The input is an undirected graph that is secretly a grid.
 * The graph is drawn with every node at a seeded random spot; only the grid part 2 builds is laid out as a grid.
 *
 * Part 1, like [Day6Solver.findCenter]: a search from every node, in input order, finds its eccentricity (the distance
 * to its farthest node). The center is the first node with the smallest one. A frame shows the search from one node
 * as a wave (left) and the eccentricities found so far, with the best node ringed (right).
 *
 * Part 2, like [Day6Solver.constructGrid] and [Day6Solver.orientGrid]: the four corners (two neighbours each), the
 * first corner, the nearer of the next two corners as the second, the path between them as the first line, then each
 * line below built from the one above. Nodes fly from the graph (left) into the grid (right). Then the grid rotates
 * and flips until the three anchor nodes sit at their targets after one shared offset.
 *
 * Playback pauses when the first corner, the second corner, the first line and the second line are picked.
 */
class Day6Visualization(private val solver: Day6Solver) : Visualization {
  private val graph = solver.parseGraph(solver.inputLines)

  /** Nodes in input order, the order [Day6Solver.findCenter] searches from them. */
  private val ids: LongArray = graph.keys.toLongArray()
  private val n = ids.size
  private val indexOf = HashMap<Long, Int>(n * 2).apply { ids.forEachIndexed { i, id -> put(id, i) } }
  private val adj = Array(n) { i -> graph.getValue(ids[i]).map { indexOf.getValue(it) }.toIntArray() }
  private val edgeCount = adj.sumOf { it.size } / 2

  init {
    require(n > 1) { "Day 6 visualization needs a graph with at least two nodes" }
  }

  /**
   * Breadth-first distances from [start]; -1 where unreachable.
   * [parent], if given, gets the node each node was first reached from, in the solver's visit order.
   */
  private fun bfs(start: Int, parent: IntArray? = null): IntArray {
    val dist = IntArray(n) { -1 }
    val queue = IntArray(n)
    var head = 0
    var tail = 0
    dist[start] = 0
    queue[tail++] = start
    while (head < tail) {
      val u = queue[head++]
      for (v in adj[u]) if (dist[v] < 0) {
        dist[v] = dist[u] + 1
        parent?.set(v, u)
        queue[tail++] = v
      }
    }
    return dist
  }

  // ---------- part 1: eccentricity of every node ----------

  private val ecc = IntArray(n) { bfs(it).max() }
  private val minEcc = ecc.min()
  private val maxEcc = ecc.max()

  /** Best node after searching from nodes 0..i: the first with the smallest eccentricity, like the solver. */
  private val bestBy = IntArray(n).also { best ->
    var b = 0
    for (i in 0 until n) {
      if (ecc[i] < ecc[b]) b = i
      best[i] = b
    }
  }
  private val center = bestBy[n - 1]
  private val answer1 = solver.solvePart1()

  init {
    check(ids[center] == answer1) { "Visualization center ${ids[center]} differs from solvePart1() = $answer1" }
  }

  // ---------- part 2: corners, lines, orientation ----------

  private val corners: List<Long> = solver.findCorners(graph)

  init {
    require(corners.size == 4) { "Expected 4 corners (nodes with 2 neighbours), found ${corners.size}" }
  }

  private val firstCorner = corners[0]
  private val pathA = solver.shortestPath(graph, corners[0], corners[1])
  private val pathB = solver.shortestPath(graph, corners[0], corners[2])
  private val firstLine = if (pathA.size - 1 <= pathB.size - 1) pathA else pathB
  private val secondCorner = firstLine.last()

  /** The grid as built, line by line: line 0 is [firstLine]. */
  private val base: Array<LongArray> = solver.constructGrid(graph)
  private val rows = base.size
  private val cols = base[0].size

  init {
    check(base[0].toList() == firstLine) { "First line differs from the solver's" }
    require(rows * cols == n) { "The grid is $rows × $cols but the graph has $n nodes" }
  }

  /** Every orientation [Day6Solver.orientGrid] tries, in order, and the shared offset if the anchors fit. */
  private val tries: List<OrientedGrid>
  private val offsets: List<Pair<Int, Int>?>

  init {
    val t = mutableListOf<OrientedGrid>()
    val o = mutableListOf<Pair<Int, Int>?>()
    var current = OrientedGrid(base)
    var rotations = 0
    var flipped = false
    while (true) {
      val offset = solver.findOffset(current)
      t += current
      o += offset
      if (offset != null) break
      if (rotations < 3) {
        current = current.rotate()
        rotations++
      } else {
        check(!flipped) { "Could not align the grid with any rotation or flip" }
        current = current.flip()
        flipped = true
        rotations = 0
      }
    }
    tries = t
    offsets = o
    val aligned = solver.orientGrid(base)
    check(aligned.grid.rotations == t.last().rotations && aligned.grid.flipped == t.last().flipped)
  }

  private val finalOffset = offsets.last()!!

  /** Where each node sits in an oriented grid. */
  private class Layout(val r: IntArray, val c: IntArray)

  private fun layoutOf(g: OrientedGrid): Layout {
    val r = IntArray(n)
    val c = IntArray(n)
    for (i in 0 until g.rows) for (j in 0 until g.cols) {
      val k = indexOf.getValue(g[i, j])
      r[k] = i
      c[k] = j
    }
    return Layout(r, c)
  }

  private val tryLayouts = tries.map(::layoutOf)

  /** The grid as it ends up, aligned to the anchors. */
  private val aligned = tryLayouts.last()

  /** The grid as built: each node's line is its row here. */
  private val built = tryLayouts.first()

  private val anchors = solver.anchors.map { (node, row, col) ->
    Anchor(node, indexOf[node] ?: error("Anchor node $node is not in the graph"), row, col)
  }

  private data class Anchor(val node: Long, val index: Int, val row: Int, val col: Int)

  private val target2026 = indexOf[TARGET_NODE]

  // ---------- frames ----------

  private val p1Start = 1
  private val p1Result = p1Start + n
  private val cornersFrame = p1Result + 1
  private val firstCornerFrame = cornersFrame + 1
  private val candidatesFrame = firstCornerFrame + 1
  private val secondCornerFrame = candidatesFrame + 1
  private val lineStart = secondCornerFrame + 1
  private val anchorsFrame = lineStart + rows
  private val orientStart = anchorsFrame + 1
  private val p2Result = orientStart + tries.size

  override val frameCount: Int = p2Result + 1

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · Graph", 0),
    VizPhase("2 · Part 1 · search from every node", p1Start),
    VizPhase("3 · Part 1 · center", p1Result),
    VizPhase("4 · Part 2 · corners", cornersFrame),
    VizPhase("5 · Part 2 · lines", lineStart),
    VizPhase("6 · Part 2 · rotate & flip", anchorsFrame),
    VizPhase("7 · Part 2 · result", p2Result),
  )

  override val breaks: List<VizBreak> = buildList {
    add(VizBreak(firstCornerFrame, "Part 2 · first corner picked: $firstCorner"))
    add(VizBreak(secondCornerFrame, "Part 2 · second corner picked: $secondCorner"))
    add(VizBreak(lineStart, "Part 2 · first line created ($cols nodes)"))
    if (rows > 1) add(VizBreak(lineStart + 1, "Part 2 · second line created"))
  }

  private val p1Playback = rampSchedule(p1Start, n, PART1_MS, PLAY1_FIRST_MS, 3, 80)
  private val linePlayback = rampSchedule(lineStart, rows, LINES_MS, LINE_FIRST_MS, 2, 220)

  /**
   * Playback arrives on a break paused, and the frame animates there. Pressing Play renders it again while playing:
   * that render must not animate a second time, and moves on soon.
   */
  private val breakSteps = breaks.map { it.step }.toSet()

  override fun playback(step: Int): VizTick = when (step) {
    in breakSteps -> VizTick(step + 1, RESUME_MS)
    0 -> VizTick(1, INTRO_HOLD_MS)
    p1Result -> VizTick(step + 1, RESULT_HOLD_MS)
    in cornersFrame until lineStart -> VizTick(step + 1, CORNER_MS)
    anchorsFrame -> VizTick(step + 1, INTRO_HOLD_MS)
    in orientStart until p2Result -> VizTick(step + 1, ORIENT_MS)
    else -> p1Playback.tickFor(step) ?: linePlayback.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    style { unsafe { +CSS } }
    fun anim(manual: Long) = when {
      playing && step in breakSteps -> Anim(0)
      playing -> Anim(playback(step).delayMs)
      else -> Anim(manual)
    }
    when {
      step == 0 -> intro()
      step < p1Result -> part1Frame(step - p1Start, anim(MANUAL1_MS), done = false)
      step == p1Result -> part1Frame(n - 1, anim(MANUAL1_MS), done = true)
      step == cornersFrame -> cornersFrame()
      step == firstCornerFrame -> firstCornerFrame()
      step == candidatesFrame -> candidatesFrame()
      step == secondCornerFrame -> secondCornerFrame()
      step < anchorsFrame -> lineFrame(step - lineStart, anim(MANUAL2_MS))
      step == anchorsFrame -> anchorsFrame()
      step < p2Result -> orientFrame(step - orientStart, anim(MANUAL2_MS))
      else -> part2Done()
    }
  }

  // ---------- intro ----------

  private fun FlowContent.intro() {
    narrative {
      +"The input is a graph of $n nodes and $edgeCount edges, each node drawn at a random spot. "
      +"Part 1 finds the center: the node whose farthest node is nearest. "
      +"Part 2 rebuilds the grid line by line and turns it until three anchor nodes land on their targets."
    }
    val svg = Canvas()
    svg.edges()
    for (v in 0 until n) {
      svg.graphNode(0, v, UNPLACED)
      svg.graphNode(1, v, EMPTY)
    }
    canvas(svg, "graph", "eccentricity (none yet)")
  }

  // ---------- part 1 ----------

  private fun FlowContent.part1Frame(i: Int, anim: Anim, done: Boolean) {
    val s = if (done) center else i
    val best = if (done) center else bestBy[i]
    val parent = IntArray(n) { -1 }
    val dist = bfs(s, parent)
    val far = ecc[s]
    val newBest = !done && best == i && (i == 0 || ecc[i] < ecc[bestBy[i - 1]])

    narrative {
      if (done) {
        +"Every node is searched. The smallest eccentricity is ${ecc[center]}, first reached at node "
        span(classes = "font-semibold text-amber-300") { +"${ids[center]}" }
        +": every other node is at most ${ecc[center]} steps from it. That node is the center."
      } else {
        +"Part 1 · search ${i + 1} of $n: breadth-first from node "
        span(classes = "font-semibold text-sky-300") { +"${ids[s]}" }
        +". Its farthest nodes are $far steps away (red path), so its eccentricity is $far. "
        if (newBest) span(classes = "text-amber-300") { +"New best: ${ids[s]} becomes the center so far." }
        else span(classes = "text-slate-400") { +"Not below the best so far (${ids[best]}, ${ecc[best]})." }
      }
    }

    val svg = Canvas()
    svg.edges()
    val reach = anim.at(.65)
    // Each tree edge lights up as the wave reaches the node at its far end.
    svg.treeEdges(dist, parent, far) { d -> anim.attrs("d6-show", anim.at(.05) + reach * d / far, anim.at(.12)) }
    for (v in 0 until n) {
      val d = dist[v]
      val wave = if (d < 0 || far == 0) "" else anim.attrs("d6-reach", anim.at(.05) + reach * d / far, anim.at(.12))
      svg.graphNode(0, v, if (d < 0) EMPTY else distColor(d), extra = wave)
      svg.graphNode(1, v, if (done || v <= i) eccColor(ecc[v]) else EMPTY)
    }
    // One path from the start to a farthest node: its length is the eccentricity.
    val farthest = (0 until n).firstOrNull { dist[it] == far && far > 0 }
    if (farthest != null) {
      val path = generateSequence(farthest) { parent[it].takeIf { p -> p >= 0 } }.toList()
      svg.polyline(path.map { svg.gx(0, it) to svg.gy(it) }, ROSE, extra = anim.attrs("d6-show", anim.at(.72), anim.at(.15)))
    }
    // Farthest nodes from the start, then the start, then the best node so far.
    for (v in 0 until n) if (dist[v] == far && far > 0) svg.ring(svg.gx(0, v), svg.gy(v), ROSE, 5.0, 1.0)
    svg.ring(svg.gx(0, s), svg.gy(s), WHITE, 5.6, 1.6)
    svg.label(svg.gx(0, s), svg.gy(s), "${ids[s]}", WHITE)
    if (!done) svg.ring(svg.gx(1, s), svg.gy(s), WHITE, 5.0, 1.2)
    svg.ring(svg.gx(1, best), svg.gy(best), AMBER, 6.4, 1.8)
    svg.label(svg.gx(1, best), svg.gy(best), "${ids[best]}", AMBER)
    canvas(svg, "search tree from ${ids[s]} (near → far)", "eccentricity of searched nodes (low = bright)")

    statLine {
      span { +"searched "; span(classes = "text-sky-300") { +"${if (done) n else i + 1}" }; +" / $n" }
      span { +"eccentricity of ${ids[s]} "; span(classes = "text-sky-300") { +"$far" } }
      span { +"best "; span(classes = "text-base font-semibold text-amber-300") { +"${ids[best]}" }; +" (${ecc[best]})" }
      span { +"range $minEcc – $maxEcc" }
    }
    if (done) div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", "$answer1") }
  }

  // ---------- part 2: corners ----------

  private fun FlowContent.cornersFrame() {
    narrative {
      +"Part 2 · rebuild the grid. A corner of a grid has exactly 2 neighbours: there are 4 such nodes, "
      +corners.joinToString(", ")
      +"."
    }
    val svg = buildCanvas(placedLines = 0)
    corners.forEach { svg.mark(it, AMBER, "$it") }
    canvas(svg, "graph · 4 corners", "grid (empty)")
  }

  private fun FlowContent.firstCornerFrame() {
    narrative {
      +"The first corner found, "
      span(classes = "font-semibold text-rose-300") { +"$firstCorner" }
      +", becomes the first corner: the grid's top-left node."
    }
    val svg = buildCanvas(placedLines = 0)
    corners.drop(1).forEach { svg.mark(it, AMBER, "$it") }
    svg.mark(firstCorner, ROSE, "1st · $firstCorner", big = true)
    canvas(svg, "graph · first corner", "grid (empty)")
  }

  private fun FlowContent.candidatesFrame() {
    val a = pathA.size - 1
    val b = pathB.size - 1
    narrative {
      +"Pick two more corners, ${corners[1]} and ${corners[2]}, and find the shortest path from the first corner to each: "
      span(classes = "text-sky-300") { +"${corners[1]} is $a steps" }
      +", "
      span(classes = "text-violet-300") { +"${corners[2]} is $b steps" }
      +" away. The nearer one is the next corner along the top edge; the farther one is across the grid."
    }
    val svg = buildCanvas(placedLines = 0)
    svg.path(pathA, SKY)
    svg.path(pathB, VIOLET)
    svg.mark(corners[3], AMBER, "${corners[3]}")
    svg.mark(corners[1], SKY, "${corners[1]} · $a")
    svg.mark(corners[2], VIOLET, "${corners[2]} · $b")
    svg.mark(firstCorner, ROSE, "1st · $firstCorner", big = true)
    canvas(svg, "graph · distance to two corners", "grid (empty)")
  }

  private fun FlowContent.secondCornerFrame() {
    val other = if (firstLine === pathA) corners[2] else corners[1]
    val tie = pathA.size == pathB.size
    narrative {
      span(classes = "font-semibold text-emerald-300") { +"$secondCorner" }
      +if (tie) " ties with $other and is checked first, so it becomes the second corner. "
      else " is nearer than $other, so it becomes the second corner. "
      +"The ${firstLine.size} nodes on the path between the two corners form the first line."
    }
    val svg = buildCanvas(placedLines = 0)
    svg.path(firstLine, EMERALD)
    svg.mark(other, AMBER, "$other")
    svg.mark(corners[3], AMBER, "${corners[3]}")
    svg.mark(secondCorner, EMERALD, "2nd · $secondCorner", big = true)
    svg.mark(firstCorner, ROSE, "1st · $firstCorner", big = true)
    canvas(svg, "graph · second corner", "grid (empty)")
  }

  // ---------- part 2: lines ----------

  private fun FlowContent.lineFrame(line: Int, anim: Anim) {
    narrative {
      if (line == 0) {
        +"Line 1: the path from "
        span(classes = "text-rose-300") { +"$firstCorner" }
        +" to "
        span(classes = "text-emerald-300") { +"$secondCorner" }
        +" is laid out left to right along the top of the grid."
      } else {
        val above = base[line - 1][0]
        +"Line ${line + 1}: the unplaced neighbour of $above starts the line ("
        span(classes = "font-semibold text-sky-300") { +"${base[line][0]}" }
        +"). Each next node is the unplaced node next to both the node above it and the node to its left."
        if (line == rows - 1) span(classes = "text-emerald-300") { +" Every node is placed: the grid is $rows × $cols." }
      }
    }
    val svg = buildCanvas(placedLines = line + 1, flyLine = line, anim = anim)
    if (line == 0) svg.path(firstLine, EMERALD, ghost = true)
    svg.mark(firstCorner, ROSE, "1st", inGrid = true)
    svg.mark(secondCorner, EMERALD, "2nd", inGrid = true)
    canvas(svg, "graph · placed nodes dim", "grid · line ${line + 1} of $rows")
    statLine {
      span { +"lines "; span(classes = "text-sky-300") { +"${line + 1}" }; +" / $rows" }
      span { +"placed "; span(classes = "text-sky-300") { +"${(line + 1) * cols}" }; +" / $n" }
    }
  }

  // ---------- part 2: orientation ----------

  private fun FlowContent.anchorsFrame() {
    narrative {
      +"The grid is built, but it may be turned or mirrored. Three anchor nodes must land on fixed spots: "
      +anchors.joinToString(", ") { "${it.node} at (${it.row}, ${it.col})" }
      +". They fit when one shared offset moves all three onto their spots. "
      +"Try each rotation, then flip and try each rotation again."
    }
    val svg = orientCanvas(0, Anim(0), ghosts = false)
    canvas(svg, "grid as built", "grid as built · anchors")
    anchorTable(0, showFit = false)
  }

  private fun FlowContent.orientFrame(k: Int, anim: Anim) {
    val g = tries[k]
    val fits = offsets[k] != null
    narrative {
      +"Try ${k + 1}: ${describe(g)}. "
      if (k > 0) +"${if (tries[k].flipped != tries[k - 1].flipped) "Flip" else "Rotate 90°"} from the last try. "
      +"Dashed rings show where anchors ${anchors[1].node} and ${anchors[2].node} must be, given where ${anchors[0].node} is "
      +"(no ring: that spot is off the grid). "
      if (fits) span(classes = "font-semibold text-emerald-300") { +"All three fit." }
      else span(classes = "text-rose-300") { +"They do not fit." }
    }
    val svg = orientCanvas(k, anim, ghosts = true)
    canvas(svg, "grid as built", "grid · ${describe(g)}")
    anchorTable(k, showFit = true)
  }

  private fun FlowContent.part2Done() {
    val (dr, dc) = finalOffset
    narrative {
      +"The grid fits after ${tries.size} ${if (tries.size == 1) "try" else "tries"} (${describe(tries.last())}), "
      +"with offset ($dr, $dc) from grid position to target position."
      if (target2026 != null) +" Node $TARGET_NODE is marked."
    }
    val svg = orientCanvas(tries.size - 1, Anim(0), ghosts = true)
    if (target2026 != null) svg.ring(svg.px(1, aligned.c[target2026]), svg.py(aligned.r[target2026]), WHITE, 6.4, 1.8)
    if (target2026 != null) svg.label(svg.px(1, aligned.c[target2026]), svg.py(aligned.r[target2026]), "$TARGET_NODE", WHITE)
    canvas(svg, "grid as built", "oriented grid")
    anchorTable(tries.size - 1, showFit = true)
    div(classes = "flex flex-wrap gap-3") {
      answer("solvePart1()", "$answer1")
      if (target2026 != null) {
        val r = aligned.r[target2026]
        val c = aligned.c[target2026]
        answer("node $TARGET_NODE location", "${r + dr},${c + dc}", note = "0-indexed in grid: $r,$c")
      }
    }
  }

  private fun describe(g: OrientedGrid) = buildString {
    append(if (g.rotations == 0) "no rotation" else "rotated ${g.rotations * 90}°")
    if (g.flipped) append(", flipped")
  }

  /** Each anchor's target, its spot in try [k] and the offset between them; matching offsets fit. */
  private fun FlowContent.anchorTable(k: Int, showFit: Boolean) {
    val layout = tryLayouts[k]
    val offs = anchors.map { (it.row - layout.r[it.index]) to (it.col - layout.c[it.index]) }
    div(classes = "flex flex-wrap gap-2 font-mono text-xs") {
      anchors.forEachIndexed { i, a ->
        val match = offs[i] == offs[0]
        val tone = when {
          !showFit -> "border-slate-700 bg-slate-900/60"
          match -> "border-emerald-700/60 bg-emerald-950/30"
          else -> "border-rose-800/60 bg-rose-950/30"
        }
        div(classes = "rounded-md border px-3 py-1.5 $tone") {
          span { style = "color:${ANCHOR_COLORS[i]}"; +"node ${a.node}" }
          span(classes = "text-slate-400") { +" needs (${a.row}, ${a.col}) · at (${layout.r[a.index]}, ${layout.c[a.index]})" }
          if (showFit) span(classes = if (match) "text-emerald-300" else "text-rose-300") {
            +" · offset (${offs[i].first}, ${offs[i].second})"
          }
        }
      }
    }
  }

  // ---------- drawing ----------

  private val size = maxOf(rows, cols)
  private val panel = size * CELL
  private val width = 2 * panel + GAP
  private val height = TOP + panel + 4

  /** Each node's random spot in a graph panel; the same seed every time, so frames agree. */
  private val randomX: IntArray
  private val randomY: IntArray

  init {
    val random = Random(LAYOUT_SEED)
    val margin = 8
    randomX = IntArray(n) { margin + random.nextInt(panel - 2 * margin) }
    randomY = IntArray(n) { TOP + margin + random.nextInt(panel - 2 * margin) }
  }

  /** Every edge between the random spots, as one SVG path for panel 0. */
  private val edgePath: String by lazy {
    buildString {
      for (u in 0 until n) for (v in adj[u]) if (u < v) {
        append("M${randomX[u]} ${randomY[u]}L${randomX[v]} ${randomY[v]}")
      }
    }
  }

  private fun lineColor(line: Int): String =
    if (line == 0) AMBER else "hsl(${195 + 85 * (line - 1) / maxOf(1, rows - 2)},70%,60%)"

  private fun distColor(d: Int): String {
    val f = d.toDouble() / maxOf(1, maxEcc)
    return "hsl(${(40 + 230 * f).toInt()},80%,${(62 - 20 * f).toInt()}%)"
  }

  private fun eccColor(e: Int): String {
    val f = (e - minEcc).toDouble() / maxOf(1, maxEcc - minEcc)
    return "hsl(${(150 + 50 * f).toInt()},${(75 - 40 * f).toInt()}%,${(58 - 36 * f).toInt()}%)"
  }

  /** The graph on the left, the grid on the right with its first [placedLines] lines built. */
  private fun buildCanvas(placedLines: Int, flyLine: Int = -1, anim: Anim = Anim(0)): Canvas {
    val svg = Canvas()
    svg.edges()
    for (v in 0 until n) {
      val line = built.r[v]
      val gx = svg.gx(0, v)
      val gy = svg.gy(v)
      svg.graphNode(0, v, if (line < placedLines) GHOST else UNPLACED)
      if (line >= placedLines) continue
      val x = svg.px(1, built.c[v])
      val y = svg.py(line)
      val fly = if (line == flyLine) {
        anim.attrs("d6-fly", anim.at(.05 + .45 * built.c[v] / maxOf(1, cols - 1)), anim.at(.4), gx - x, gy - y)
      } else ""
      svg.node(x, y, lineColor(line), extra = fly)
    }
    svg.placedLines = placedLines
    return svg
  }

  /**
   * The grid as built on the left, and on the right as try [k] turns it, moving from try k-1.
   * [ghosts] marks where anchors must go, when that spot is on the grid.
   */
  private fun orientCanvas(k: Int, anim: Anim, ghosts: Boolean): Canvas {
    val svg = Canvas()
    val layout = tryLayouts[k]
    val prev = tryLayouts.getOrNull(k - 1)
    fun move(v: Int) = if (prev == null) "" else {
      anim.attrs("d6-fly", anim.at(.05), anim.at(.5), svg.px(1, prev.c[v]) - svg.px(1, layout.c[v]), svg.py(prev.r[v]) - svg.py(layout.r[v]))
    }
    for (v in 0 until n) {
      // The grid as built stays on the left for comparison.
      svg.node(svg.px(0, built.c[v]), svg.py(built.r[v]), lineColor(built.r[v]), extra = """ opacity=".4"""")
      val x = svg.px(1, layout.c[v])
      val y = svg.py(layout.r[v])
      svg.node(x, y, lineColor(built.r[v]), extra = move(v))
    }
    val settle = if (prev == null) "" else anim.attrs("d6-show", anim.at(.6), anim.at(.15))
    val a0 = anchors[0]
    anchors.forEachIndexed { i, a ->
      val x = svg.px(1, layout.c[a.index])
      val y = svg.py(layout.r[a.index])
      val bx = svg.px(0, built.c[a.index])
      val by = svg.py(built.r[a.index])
      svg.node(bx, by, ANCHOR_COLORS[i], radius = 4.6)
      svg.label(bx, by, "${a.node}", ANCHOR_COLORS[i])
      svg.node(x, y, ANCHOR_COLORS[i], radius = 4.6, extra = move(a.index))
      svg.ring(x, y, WHITE, 6.2, 1.2, extra = settle)
      svg.label(x, y, "${a.node}", ANCHOR_COLORS[i], extra = settle)
      if (ghosts && i > 0) {
        // Where this anchor must be if anchor 0 stays put.
        val tr = layout.r[a0.index] + a.row - a0.row
        val tc = layout.c[a0.index] + a.col - a0.col
        if (tr in 0 until size && tc in 0 until size) {
          svg.ring(svg.px(1, tc), svg.py(tr), ANCHOR_COLORS[i], 7.0, 1.4, dashed = true, extra = settle)
        }
      }
    }
    return svg
  }

  /** An SVG of two panels, graph (0) and grid (1), one cell per node. */
  private inner class Canvas {
    val sb = StringBuilder(160_000)
    var placedLines = 0

    fun px(panelIndex: Int, c: Int) = panelIndex * (panel + GAP) + c * CELL + CELL / 2
    fun py(r: Int) = TOP + r * CELL + CELL / 2

    /** Where node [v] is drawn in graph panel [panelIndex]. */
    fun gx(panelIndex: Int, v: Int) = panelIndex * (panel + GAP) + randomX[v]
    fun gy(v: Int) = randomY[v]

    /** Node [v] at its random spot in graph panel [panelIndex]. */
    fun graphNode(panelIndex: Int, v: Int, fill: String, extra: String = "") =
      node(gx(panelIndex, v), gy(v), fill, GRAPH_RADIUS, extra)

    /** The graph's edges, faint, in panel 0. */
    /**
     * The search tree in panel 0: the edge each node was reached through, one path per distance, colored like the
     * nodes at that distance. [extra] gives the attributes of the edges into distance d.
     */
    fun treeEdges(dist: IntArray, parent: IntArray, far: Int, extra: (Int) -> String) {
      if (far <= 0) return
      val levels = Array(far + 1) { StringBuilder() }
      for (v in 0 until n) {
        val u = parent[v]
        if (u < 0) continue
        levels[dist[v]].append("M${randomX[u]} ${randomY[u]}L${randomX[v]} ${randomY[v]}")
      }
      for (d in 1..far) {
        if (levels[d].isEmpty()) continue
        sb.append(
          """<path d="${levels[d]}" fill="none" stroke="${distColor(d)}" stroke-width=".6" stroke-opacity=".45" """ +
            """stroke-linecap="round"${extra(d)}/>""",
        )
      }
    }

    fun edges() {
      sb.append("""<path d="$edgePath" fill="none" stroke="#94a3b8" stroke-opacity=".09" stroke-width=".6"/>""")
    }

    fun node(x: Int, y: Int, fill: String, radius: Double = 3.6, extra: String = "") {
      sb.append("""<circle cx="$x" cy="$y" r="$radius" fill="$fill"$extra/>""")
    }

    fun ring(x: Int, y: Int, color: String, radius: Double, stroke: Double, dashed: Boolean = false, extra: String = "") {
      val dash = if (dashed) """ stroke-dasharray="2 1.6"""" else ""
      sb.append("""<circle cx="$x" cy="$y" r="$radius" fill="none" stroke="$color" stroke-width="$stroke"$dash$extra/>""")
    }

    fun label(x: Int, y: Int, text: String, color: String, extra: String = "") {
      val ly = if (y - 8 < 6) y + 14 else y - 8
      val anchor = when {
        x < 30 -> "start"
        x > width - 30 -> "end"
        else -> "middle"
      }
      sb.append(
        """<text x="$x" y="$ly" font-size="9" font-family="ui-monospace,monospace" text-anchor="$anchor" fill="$color" """ +
          """stroke="#0f172a" stroke-width="3" paint-order="stroke"$extra>$text</text>""",
      )
    }

    /** Rings [node] in the graph, and in the grid once its line is placed ([inGrid]). */
    fun mark(node: Long, color: String, text: String, big: Boolean = false, inGrid: Boolean = false) {
      val v = indexOf.getValue(node)
      val radius = if (big) 6.8 else 5.6
      ring(gx(0, v), gy(v), color, radius, if (big) 2.0 else 1.4)
      label(gx(0, v), gy(v), text, color)
      if (inGrid && built.r[v] < placedLines) {
        ring(px(1, built.c[v]), py(built.r[v]), color, radius, 1.6)
        label(px(1, built.c[v]), py(built.r[v]), text, color)
      }
    }

    /** A bright line through [points]. */
    fun polyline(points: List<Pair<Int, Int>>, color: String, extra: String = "") {
      val p = points.joinToString(" ") { "${it.first},${it.second}" }
      sb.append(
        """<polyline points="$p" fill="none" stroke="$color" stroke-width="1.6" stroke-linecap="round" """ +
          """stroke-linejoin="round" opacity=".9"$extra/>""",
      )
    }

    /** [nodes] as a line through the graph. */
    fun path(nodes: List<Long>, color: String, ghost: Boolean = false) {
      val points = nodes.joinToString(" ") {
        val v = indexOf.getValue(it)
        "${gx(0, v)},${gy(v)}"
      }
      val opacity = if (ghost) ".35" else ".85"
      sb.append(
        """<polyline points="$points" fill="none" stroke="$color" stroke-width="2.4" stroke-linecap="round" """ +
          """stroke-linejoin="round" opacity="$opacity"/>""",
      )
    }

    fun render() =
      """<svg viewBox="0 0 $width $height" class="h-auto w-full" style="max-height:72vh" role="img">$sb</svg>"""
  }

  private fun FlowContent.canvas(svg: Canvas, left: String, right: String) {
    div(classes = "space-y-1") {
      div(classes = "grid grid-cols-2 gap-4 text-[11px] uppercase tracking-wider text-slate-500") {
        span { +left }
        span { +right }
      }
      div(classes = "rounded-md bg-slate-950/60 p-2") { unsafe { +svg.render() } }
    }
  }

  // ---------- building blocks ----------

  /** Animation timing for a frame on screen for [budget] ms; frames under [MIN_ANIM_MS] do not animate. */
  private class Anim(val budget: Long) {
    val on = budget >= MIN_ANIM_MS
    fun at(fraction: Double): Long = (budget * fraction).toLong()

    /** class and style attributes for an SVG element, or nothing if this frame does not animate. */
    fun attrs(cls: String, t: Long, d: Long, fx: Int = 0, fy: Int = 0): String {
      if (!on) return ""
      val move = if (fx != 0 || fy != 0) ";--fx:${fx}px;--fy:${fy}px" else ""
      return """ class="$cls" style="--t:${t}ms;--d:${d.coerceAtLeast(80)}ms$move""""
    }
  }

  private fun FlowContent.narrative(block: P.() -> Unit) = p(classes = "text-sm text-slate-300 min-h-10", block = block)

  private fun FlowContent.statLine(block: DIV.() -> Unit) =
    div(classes = "flex flex-wrap items-baseline gap-x-6 gap-y-1 font-mono text-xs text-slate-500", block = block)

  private fun FlowContent.answer(name: String, value: String, note: String? = null) {
    div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
      span(classes = "text-slate-400") { +"$name = " }
      span(classes = "text-lg font-semibold text-emerald-300") { +value }
      if (note != null) span(classes = "ml-2 text-xs text-slate-500") { +note }
    }
  }

  private companion object {
    /** Part 2 reports where this node lands. */
    const val TARGET_NODE = 2026L

    const val CELL = 10
    const val GRAPH_RADIUS = 2.6
    const val LAYOUT_SEED = 6
    const val GAP = 30
    const val TOP = 6

    const val UNPLACED = "#64748b"
    const val GHOST = "#1e293b"
    const val EMPTY = "#1e293b"
    const val WHITE = "#f8fafc"
    const val AMBER = "#fbbf24"
    const val ROSE = "#fb7185"
    const val EMERALD = "#34d399"
    const val SKY = "#38bdf8"
    const val VIOLET = "#a78bfa"
    val ANCHOR_COLORS = listOf("#f472b6", "#facc15", "#2dd4bf")

    const val INTRO_HOLD_MS = 3_000L
    const val RESULT_HOLD_MS = 3_500L
    const val CORNER_MS = 2_400L
    const val ORIENT_MS = 2_000L

    /** Pressing Play on a break: the frame was already shown, so move on after this. */
    const val RESUME_MS = 400L

    /** Frame time when stepping by hand. */
    const val MANUAL1_MS = 1_800L
    const val MANUAL2_MS = 2_000L

    /** Part 1 searches take about this, starting slow and speeding up; so do the lines of part 2. */
    const val PART1_MS = 12_000L
    const val PLAY1_FIRST_MS = 1_800L
    const val LINES_MS = 9_000L
    const val LINE_FIRST_MS = 2_000L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /**
     * Search waves turn nodes from grey to their distance color; placed nodes fly from the graph into the grid and
     * turning grids move every node from its old spot. Keyframes without an end use the element's own value.
     */
    const val CSS = """
@keyframes d6-reach { from { fill: #334155; } }
.d6-reach { animation: d6-reach var(--d) ease-out var(--t) both; }
@keyframes d6-fly { from { transform: translate(var(--fx), var(--fy)); } }
.d6-fly { animation: d6-fly var(--d) ease-in-out var(--t) both; }
@keyframes d6-show { from { opacity: 0; } }
.d6-show { animation: d6-show var(--d) ease-out var(--t) both; }
"""
  }
}
