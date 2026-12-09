package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day3Solver

/**
 * Day 3 walk-through. Both parts scan every cell left to right, top to bottom, and highlight the trees.
 *
 * Part 1: on each tree, three pointers (right, down, diagonal) check side lengths 1, 2, 3, ...
 * When all three land on trees, the four corners are marked and the square is drawn.
 * The side stops growing once the square would leave the grid, which gives the same count as [Day3Solver.solvePart1].
 *
 * Part 2: on each tree, a single pointer walks forward through the cells after it, exactly like
 * [Day3Solver.solvePart2]. When the pointer hits a tree, the offset (dx, dy) is one side of a square,
 * and two checkers test the other two corners, rotated 90°. When both are trees the square is drawn.
 *
 * Playback pauses on the first square of each part and on the first tilted square of part 2.
 *
 * Part 2 has millions of pointer steps, so frames are not stored: each part keeps, per cell, the index of its
 * scan frame, and a frame is decoded from its index when it is rendered.
 */
class Day3Visualization(solver: Day3Solver) : Visualization {
  private val lines: List<String> = solver.inputLines.filter { it.isNotEmpty() }
  private val height = lines.size
  private val width = lines.maxOf { it.length }

  private val cellX: IntArray
  private val cellY: IntArray

  init {
    val xs = ArrayList<Int>()
    val ys = ArrayList<Int>()
    for (y in lines.indices) for (x in lines[y].indices) {
      xs += x
      ys += y
    }
    cellX = xs.toIntArray()
    cellY = ys.toIntArray()
  }

  private val cellCount = cellX.size
  private val treeCount = lines.sumOf { line -> line.count { it == '#' } }
  private val answer1 = solver.solvePart1()
  private val answer2 = solver.solvePart2()

  private fun isTree(x: Int, y: Int) = y in 0 until height && x in 0 until lines[y].length && lines[y][x] == '#'

  /**
   * One part's frames, by local index. Cell `c` has its scan frame at `cellFrame[c]`; when it is a tree,
   * its check frames follow, one per pointer step. Square `i` was found on frame `squareFrame[i]`,
   * with corners `squares[8i until 8i + 8]` as x, y pairs in drawing order.
   */
  private class Part(val cellFrame: IntArray, val squareFrame: IntArray, val squares: IntArray) {
    val frames get() = cellFrame.last()

    /** The cell whose scan or checks [local] belongs to. */
    fun cellOf(local: Int): Int {
      val i = cellFrame.binarySearch(local, 0, cellFrame.size - 1)
      return if (i >= 0) i else -i - 2
    }

    /** Squares found up to and including frame [local]. */
    fun squaresBy(local: Int): Int {
      val i = squareFrame.binarySearch(local)
      return if (i >= 0) i + 1 else -i - 1
    }
  }

  private class PartBuilder(cells: Int) {
    val cellFrame = IntArray(cells + 1)
    val squareFrame = ArrayList<Int>()
    val squares = ArrayList<Int>()

    fun square(frame: Int, vararg corners: Int) {
      squareFrame += frame
      corners.forEach { squares += it }
    }

    fun build() = Part(cellFrame, squareFrame.toIntArray(), squares.toIntArray())
  }

  /** Part 1 side lengths checked from the tree at ([x], [y]): until the square would leave the grid. */
  private fun part1Sides(x: Int, y: Int) = minOf(lines[y].length - 1 - x, height - 1 - y).coerceAtLeast(0)

  private val part1: Part = PartBuilder(cellCount).run {
    var frame = 0
    for (c in 0 until cellCount) {
      cellFrame[c] = frame++
      val x = cellX[c]
      val y = cellY[c]
      if (!isTree(x, y)) continue
      val sides = part1Sides(x, y)
      for (d in 1..sides) {
        if (isTree(x + d, y) && isTree(x, y + d) && isTree(x + d, y + d)) {
          square(frame + d - 1, x, y, x + d, y, x + d, y + d, x, y + d)
        }
      }
      frame += sides
    }
    cellFrame[cellCount] = frame
    build()
  }

  /** Part 2: per tree cell, the first index into [rowSteps]; the pointer's steps in each row it walks. */
  private val treeRowStart = IntArray(cellCount) { -1 }
  private val rowSteps: IntArray
  private val part2: Part

  init {
    val builder = PartBuilder(cellCount)
    val steps = ArrayList<Int>()
    var frame = 0
    for (c in 0 until cellCount) {
      builder.cellFrame[c] = frame++
      val x = cellX[c]
      val y = cellY[c]
      if (!isTree(x, y)) continue
      treeRowStart[c] = steps.size
      // Same loops and breaks as Day3Solver.solvePart2; every x2 visited is one pointer frame.
      for (y2 in y until height) {
        val dy = y2 - y
        val x3 = x - dy
        if (x3 < 0) break
        var rowCount = 0
        for (x2 in (x + 1) until lines[y2].length) {
          rowCount++
          frame++
          if (lines[y2][x2] != '#') continue
          val dx = x2 - x
          val y3 = y + dx
          val y4 = y2 + dx
          if (y4 >= height) break
          val x4 = x2 - dy
          if (isTree(x3, y3) && isTree(x4, y4)) builder.square(frame - 1, x, y, x2, y2, x4, y4, x3, y3)
        }
        steps += rowCount
      }
    }
    builder.cellFrame[cellCount] = frame
    rowSteps = steps.toIntArray()
    part2 = builder.build()
  }

  /** Part 2 pointer position for check [sub] (1-based) of the tree in cell [cell]. */
  private fun part2Pointer(cell: Int, sub: Int): Pair<Int, Int> {
    var row = treeRowStart[cell]
    var left = sub
    var y2 = cellY[cell]
    while (left > rowSteps[row]) {
      left -= rowSteps[row++]
      y2++
    }
    return cellX[cell] + left to y2
  }

  // ---------- frames ----------

  private sealed interface Frame {
    data object Intro : Frame

    /** Frame [local] of part [part]: the scan of [cell] when [sub] is 0, else its check number [sub]. */
    data class Step(val part: Int, val local: Int, val cell: Int, val sub: Int) : Frame
    data class Result(val part: Int) : Frame
  }

  private val part1Start = 1
  private val part1ResultStep = part1Start + part1.frames
  private val part2Start = part1ResultStep + 1
  private val part2ResultStep = part2Start + part2.frames

  override val frameCount: Int = part2ResultStep + 1

  private fun frameAt(step: Int): Frame = when {
    step == 0 -> Frame.Intro
    step < part1ResultStep -> stepOf(1, part1, step - part1Start)
    step == part1ResultStep -> Frame.Result(1)
    step < part2ResultStep -> stepOf(2, part2, step - part2Start)
    else -> Frame.Result(2)
  }

  private fun stepOf(partNo: Int, part: Part, local: Int): Frame.Step {
    val cell = part.cellOf(local)
    return Frame.Step(partNo, local, cell, local - part.cellFrame[cell])
  }

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · The grid", 0),
    VizPhase("2 · Part 1 · three pointers", part1Start),
    VizPhase("3 · Part 1 result", part1ResultStep),
    VizPhase("4 · Part 2 · one pointer, two checkers", part2Start),
    VizPhase("5 · Part 2 result", part2ResultStep),
  )

  /** Local index of part 2's first tilted square: its first side (dx, dy) has dy ≠ 0. -1 if there is none. */
  private val firstTilted: Int = part2.squareFrame.indices.firstOrNull { i -> part2.squares[8 * i + 3] != part2.squares[8 * i + 1] } ?: -1

  override val breaks: List<VizBreak> = buildList {
    part1.squareFrame.firstOrNull()?.let { add(VizBreak(part1Start + it, "Part 1 · first square found")) }
    part2.squareFrame.firstOrNull()?.takeIf { firstTilted != 0 }?.let { add(VizBreak(part2Start + it, "Part 2 · first square found")) }
    if (firstTilted >= 0) add(VizBreak(part2Start + part2.squareFrame[firstTilted], "Part 2 · first tilted square found"))
  }

  private val part1Playback = rampSchedule(
    first = part1Start,
    frames = part1.frames,
    durationMs = 20_000,
    firstDelayMs = 300,
    holdFrames = 0,
    minTickMs = 70,
  )

  private val part2Playback = rampSchedule(
    first = part2Start,
    frames = part2.frames,
    durationMs = 25_000,
    firstDelayMs = 300,
    holdFrames = 0,
    minTickMs = 70,
  )

  override fun playback(step: Int): VizTick = when (frameAt(step)) {
    Frame.Intro -> VizTick(step + 1, INTRO_HOLD_MS)
    is Frame.Result -> VizTick(step + 1, RESULT_HOLD_MS)
    is Frame.Step -> (part1Playback.tickFor(step) ?: part2Playback.tickFor(step)) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    val budget = if (playing) playback(step).delayMs else MANUAL_MS
    style { unsafe { +CSS } }
    when (val frame = frameAt(step)) {
      Frame.Intro -> {
        narrative {
          +"Count squares whose four corners are all trees ("
          code(classes = "text-emerald-300") { +"#" }
          +"). The grid is $width × $height with $treeCount trees. "
          +"Part 1 counts squares with straight sides; part 2 also counts tilted ones. "
          +"Both parts scan every cell, left to right, top to bottom."
        }
        stats(part = null, cell = null, squares = null)
        grid(Scene())
      }

      is Frame.Step -> when {
        frame.part == 1 -> part1Frame(frame, budget)
        // Paused on the first tilted square: walk through how its corners are found, slowly.
        !playing && firstTilted >= 0 && frame.local == part2.squareFrame[firstTilted] -> tiltDemo()
        else -> part2Frame(frame, budget)
      }

      is Frame.Result -> {
        val part = if (frame.part == 1) part1 else part2
        narrative {
          if (frame.part == 1) {
            +"Every cell is scanned. Part 1 found ${part.squareFrame.size} squares with straight sides."
          } else {
            +"Every cell is scanned again. Part 2 found ${part.squareFrame.size} squares, tilted ones included."
          }
        }
        stats(part = frame.part, cell = null, squares = part.squareFrame.size)
        grid(Scene(part = frame.part, squares = part.squareFrame.size))
        div(classes = "flex flex-wrap gap-3") {
          answer("solvePart1()", answer1)
          if (frame.part == 2) answer("solvePart2()", answer2)
        }
      }
    }
  }

  // ---------- part 1 ----------

  private fun FlowContent.part1Frame(frame: Frame.Step, budget: Long) {
    val x = cellX[frame.cell]
    val y = cellY[frame.cell]
    val found = part1.squaresBy(frame.local)
    val tree = isTree(x, y)
    val scene = Scene(part = 1, squares = found, cursor = x to y, budget = budget)

    if (frame.sub == 0) {
      narrative {
        +"Part 1 · cell ${pt(x, y)} "
        if (!tree) {
          +"is empty, so move on."
        } else {
          val sides = part1Sides(x, y)
          +"is a tree. "
          if (sides == 0) +"No square fits below and to the right of it."
          else +"Three pointers check it as the top-left corner, with sides 1 to $sides: right, down and diagonal."
        }
      }
    } else {
      val d = frame.sub
      val probes = listOf("right" to (x + d to y), "down" to (x to y + d), "diagonal" to (x + d to y + d))
      val isNew = found > 0 && part1.squareFrame[found - 1] == frame.local
      scene.candidate = listOf(x to y, x + d to y, x + d to y + d, x to y + d)
      scene.probes = probes.map { it.second }
      scene.newSquare = isNew
      narrative {
        +"Part 1 · tree ${pt(x, y)}, side $d: "
        probes.forEachIndexed { i, (name, p) ->
          if (i > 0) +", "
          +"$name ${pt(p.first, p.second)} "
          verdict(isTree(p.first, p.second))
        }
        +". "
        if (isNew) {
          span(classes = "text-emerald-300") { +"All three are trees: square #$found." }
        }
      }
    }
    stats(part = 1, cell = x to y, squares = found)
    grid(scene)
  }

  // ---------- part 2 ----------

  private fun FlowContent.part2Frame(frame: Frame.Step, budget: Long) {
    val x = cellX[frame.cell]
    val y = cellY[frame.cell]
    val found = part2.squaresBy(frame.local)
    val scene = Scene(part = 2, squares = found, cursor = x to y, budget = budget)

    if (frame.sub == 0) {
      narrative {
        +"Part 2 · cell ${pt(x, y)} "
        if (!isTree(x, y)) {
          +"is empty, so move on."
        } else {
          +"is a tree. One pointer walks forward through the cells after it. "
          +"Each tree it hits gives a side (dx, dy), and two checkers test the other two corners."
        }
      }
    } else {
      val (x2, y2) = part2Pointer(frame.cell, frame.sub)
      val dx = x2 - x
      val dy = y2 - y
      scene.pointer = x2 to y2
      narrative {
        +"Part 2 · tree ${pt(x, y)}: pointer at ${pt(x2, y2)} "
        when {
          !isTree(x2, y2) -> +"is empty."
          y2 + dx >= height -> {
            +"hits a tree, side ($dx, $dy). "
            +"The other corners would be below the grid, so the rest of this row is skipped."
          }
          else -> {
            val p3 = x - dy to y + dx
            val p4 = x2 - dy to y2 + dx
            val isNew = found > 0 && part2.squareFrame[found - 1] == frame.local
            scene.candidate = listOf(x to y, x2 to y2, p4, p3)
            scene.probes = listOf(p3, p4)
            scene.newSquare = isNew
            +"hits a tree, side ($dx, $dy). Checkers at ${pt(p3.first, p3.second)} "
            verdict(isTree(p3.first, p3.second))
            +" and ${pt(p4.first, p4.second)} "
            verdict(isTree(p4.first, p4.second))
            +". "
            if (isNew) span(classes = "text-sky-300") { +"Both are trees: square #$found." }
          }
        }
      }
    }
    stats(part = 2, cell = x to y, squares = found)
    grid(scene)
  }

  // ---------- part 2 · how a tilted square is formed ----------

  /**
   * The first tilted square, step by step, in a zoomed view: side A→B is (dx, dy); turned 90° around A it ends
   * on D; slid to B it ends on C; then the square closes. Stages run on the times in [TILT_STAGES].
   */
  private fun FlowContent.tiltDemo() {
    val sq = part2.squares
    val o = 8 * firstTilted
    val a = sq[o] to sq[o + 1]
    val b = sq[o + 2] to sq[o + 3]
    val c = sq[o + 4] to sq[o + 5]
    val d = sq[o + 6] to sq[o + 7]
    val dx = b.first - a.first
    val dy = b.second - a.second
    val found = firstTilted + 1
    val (side, turn, checkD, slide, checkC, close) = TILT_STAGES

    narrative {
      +"Part 2 · tree A ${pt(a.first, a.second)}: the pointer hits tree B ${pt(b.first, b.second)}. "
      span(classes = "text-amber-200") { +"This is the first tilted square. Here is how its other two corners are found." }
    }
    ol(classes = "list-decimal space-y-1 pl-5 text-sm text-slate-300") {
      fun step(at: Long, block: LI.() -> Unit) = li(classes = "d3-fade") {
        style = "--t:${at}ms;--d:500ms"
        block()
      }
      step(side.first) { +"Side A → B is (dx, dy) = ($dx, $dy): $dx right, $dy down." }
      step(turn.first) {
        +"Turn it 90° clockwise around A. (dx, dy) becomes (−dy, dx) = (${-dy}, $dx): $dx down, $dy left. "
        +"The two sides of a square meet at a right angle."
      }
      step(checkD.first) { +"From A, the turned side ends on D ${pt(d.first, d.second)}: "; verdict(isTree(d.first, d.second)) }
      step(slide.first) { +"The opposite side is parallel, so slide the turned side over to B." }
      step(checkC.first) { +"From B, it ends on C ${pt(c.first, c.second)}: "; verdict(isTree(c.first, c.second)) }
      step(close.first) {
        span(classes = "text-sky-300") { +"All four corners are trees: square #$found." }
        +" Press Play and the pointer walks on."
      }
    }
    stats(part = 2, cell = a, squares = found)
    tiltZoom(a, b, c, d)
    grid(
      Scene(part = 2, squares = found - 1, cursor = a).apply {
        pointer = b
        focus = listOf(a, b, c, d)
      },
    )
  }

  /**
   * The zoomed area around [corners] as x, y, width, height in cells. The margin grows with the square,
   * so labels outside it stay in view whatever the zoom.
   */
  private fun zoomBox(corners: List<Pair<Int, Int>>): IntArray {
    val span = maxOf(corners.maxOf { it.first } - corners.minOf { it.first }, corners.maxOf { it.second } - corners.minOf { it.second })
    val margin = 2 + span / 8
    val x = corners.minOf { it.first } - margin
    val y = corners.minOf { it.second } - margin
    return intArrayOf(x, y, corners.maxOf { it.first } + 1 + margin - x, corners.maxOf { it.second } + 1 + margin - y)
  }

  private fun FlowContent.tiltZoom(a: Pair<Int, Int>, b: Pair<Int, Int>, c: Pair<Int, Int>, d: Pair<Int, Int>) {
    val corners = listOf(a, b, c, d)
    val dx = b.first - a.first
    val dy = b.second - a.second
    val (minX, minY, w, h) = zoomBox(corners)
    // Sizes in screen pixels, converted to cells for a view about ZOOM_PX wide.
    val px = maxOf(w, h).toDouble() / ZOOM_PX
    val stroke = 2.5 * px
    val font = 13 * px
    val (side, turn, checkD, slide, checkC, close) = TILT_STAGES

    fun fadeIn(stage: Pair<Long, Long>) =
      """<animate attributeName="opacity" from="0" to="1" begin="${stage.first}ms" dur="${stage.second - stage.first}ms" fill="freeze"/>"""

    fun showAt(ms: Long) = """<set attributeName="opacity" to="1" begin="${ms}ms" fill="freeze"/>"""

    /** A side from cell [p] along legs [l1] then [l2]: the legs dashed, the side itself an arrow. */
    fun StringBuilder.sideArrow(p: Pair<Int, Int>, l1: Pair<Int, Int>, l2: Pair<Int, Int>, color: String, marker: String) {
      val x0 = p.first + .5
      val y0 = p.second + .5
      val x1 = x0 + l1.first
      val y1 = y0 + l1.second
      val x2 = x1 + l2.first
      val y2 = y1 + l2.second
      append("""<path d="M$x0 ${y0}L$x1 ${y1}L$x2 $y2" fill="none" stroke="$color" stroke-opacity=".6" stroke-width="${stroke * .7}" stroke-dasharray="${stroke * 2} ${stroke * 1.5}"/>""")
      append("""<line x1="$x0" y1="$y0" x2="$x2" y2="$y2" stroke="$color" stroke-width="$stroke" marker-end="url(#$marker)"/>""")
    }

    fun StringBuilder.label(x: Double, y: Double, text: String, color: String = "#cbd5e1") =
      append("""<text x="$x" y="$y" font-size="$font" fill="$color" text-anchor="middle" dominant-baseline="central" font-family="ui-monospace,monospace">$text</text>""")

    /** A corner: the cell filled and ringed, with its letter outside the square. */
    val mid = corners.sumOf { it.first + .5 } / 4 to corners.sumOf { it.second + .5 } / 4
    fun StringBuilder.corner(p: Pair<Int, Int>, name: String, color: String) {
      append("""<rect x="${p.first}" y="${p.second}" width="1" height="1" fill="$color" fill-opacity=".6"/>""")
      append("""<circle cx="${p.first + .5}" cy="${p.second + .5}" r=".75" fill="none" stroke="$color" stroke-width="$stroke"/>""")
      val vx = p.first + .5 - mid.first
      val vy = p.second + .5 - mid.second
      val len = kotlin.math.hypot(vx, vy).coerceAtLeast(1e-9)
      val off = .75 + stroke + font
      label(p.first + .5 + vx / len * off, p.second + .5 + vy / len * off, name, color)
    }

    fun checkColor(p: Pair<Int, Int>) = if (isTree(p.first, p.second)) EMERALD else ROSE

    val svg = buildString {
      append("""<svg viewBox="$minX $minY $w $h" style="width:100%;max-width:${ZOOM_PX}px;display:block" """)
      append("""class="rounded-md bg-slate-950" xmlns="http://www.w3.org/2000/svg">""")
      append("<defs>")
      for ((id, color) in listOf("d3-arrow-sky" to SKY, "d3-arrow-amber" to AMBER)) {
        append("""<marker id="$id" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="4" markerHeight="4" orient="auto">""")
        append("""<path d="M0 0L10 5L0 10z" fill="$color"/></marker>""")
      }
      append("</defs>")
      // Cell grid and trees.
      append("""<path d="""")
      for (gx in minX..minX + w) append("M$gx ${minY}v$h")
      for (gy in minY..minY + h) append("M$minX ${gy}h$w")
      append("""" stroke="#1e293b" stroke-width="${px}"/>""")
      append("""<path d="$treesPath" fill="#64748b"/>""")

      corner(a, "A", AMBER)
      corner(b, "B", SKY)

      // 1 · side A→B with its legs dx and dy.
      append("""<g opacity="0">${fadeIn(side)}""")
      sideArrow(a, dx to 0, 0 to dy, SKY, "d3-arrow-sky")
      label(a.first + .5 + dx / 2.0, a.second + .5 - 2.2 * font, "dx=$dx", SKY)
      label(b.first + .5 + 3 * font, a.second + .5 + dy / 2.0, "dy=$dy", SKY)
      append("</g>")

      // 2 · a copy turns 90° clockwise around A; its legs are relabeled once it lands.
      append("""<g opacity="0">${showAt(turn.first)}""")
      append("""<animateTransform attributeName="transform" type="rotate" from="0 ${a.first + .5} ${a.second + .5}" to="90 ${a.first + .5} ${a.second + .5}" begin="${turn.first}ms" dur="${turn.second - turn.first}ms" fill="freeze" calcMode="spline" keyTimes="0;1" keySplines=".4 0 .2 1"/>""")
      sideArrow(a, dx to 0, 0 to dy, AMBER, "d3-arrow-amber")
      append("</g>")
      append("""<g opacity="0">${fadeIn(turn.second to turn.second + 400)}""")
      label(a.first + .5 - 3 * font, a.second + .5 + dx / 2.0, "dx", AMBER)
      label(a.first + .5 - dy / 2.0, a.second + .5 + dx + 2.2 * font, "dy", AMBER)
      append("</g>")

      // 3 · checker on D.
      append("""<g opacity="0">${fadeIn(checkD)}""")
      corner(d, "D", checkColor(d))
      append("</g>")

      // 4 · the turned side slides from A to B.
      append("""<g opacity="0">${showAt(slide.first)}""")
      append("""<animateTransform attributeName="transform" type="translate" from="${-dx} ${-dy}" to="0 0" begin="${slide.first}ms" dur="${slide.second - slide.first}ms" fill="freeze" calcMode="spline" keyTimes="0;1" keySplines=".4 0 .2 1"/>""")
      sideArrow(b, 0 to dx, -dy to 0, AMBER, "d3-arrow-amber")
      append("</g>")

      // 5 · checker on C.
      append("""<g opacity="0">${fadeIn(checkC)}""")
      corner(c, "C", checkColor(c))
      append("</g>")

      // 6 · the square closes.
      append("""<g opacity="0">${fadeIn(close)}""")
      append("""<path d="${StringBuilder().polygon(corners)}" fill="$SKY" fill-opacity=".15" stroke="$SKY" stroke-width="${stroke * 1.2}" stroke-linejoin="round"/>""")
      append("</g>")
      append("</svg>")
    }
    div(classes = "overflow-x-auto") { unsafe { +svg } }
  }

  // ---------- grid ----------

  /**
   * What the grid shows: the first [squares] squares of [part] with their corners marked, the scan [cursor],
   * the part 2 [pointer], the [probes] being checked and the [candidate] square they would close.
   * [newSquare]: the candidate is the square just found. [focus]: cells framed as the zoomed area.
   * Animations fit in [budget] ms.
   */
  private class Scene(
    val part: Int? = null,
    val squares: Int = 0,
    val cursor: Pair<Int, Int>? = null,
    val budget: Long = 0,
  ) {
    var pointer: Pair<Int, Int>? = null
    var probes: List<Pair<Int, Int>> = emptyList()
    var candidate: List<Pair<Int, Int>>? = null
    var newSquare = false
    var focus: List<Pair<Int, Int>>? = null
  }

  /** All trees as one path of small squares; it never changes. */
  private val treesPath: String = buildString {
    for (c in 0 until cellCount) if (isTree(cellX[c], cellY[c])) cellSquare(cellX[c], cellY[c])
  }

  private fun FlowContent.grid(scene: Scene) {
    val part = scene.part?.let { if (it == 1) part1 else part2 }
    val accent = if (scene.part == 2) SKY else EMERALD
    val animate = scene.budget >= MIN_ANIM_MS
    val shown = if (scene.newSquare) scene.squares - 1 else scene.squares

    val svg = buildString {
      append("""<svg viewBox="-1.5 -1.5 ${width + 3} ${height + 3}" style="width:100%;max-width:52rem;display:block" """)
      append("""class="rounded-md bg-slate-950" xmlns="http://www.w3.org/2000/svg">""")
      scene.cursor?.let { (_, y) ->
        append("""<rect x="-1.5" y="$y" width="${width + 3}" height="1" fill="$AMBER" fill-opacity=".1"/>""")
      }
      append("""<path d="$treesPath" fill="#64748b"/>""")

      if (part != null && scene.squares > 0) {
        // Marked corners and the outlines of every square found so far.
        val corners = HashSet<Long>()
        val outlines = StringBuilder()
        for (i in 0 until shown) {
          val o = i * 8
          outlines.polygon((0 until 4).map { part.squares[o + 2 * it] to part.squares[o + 2 * it + 1] })
          for (k in 0 until 4) corners += part.squares[o + 2 * k].toLong() shl 32 or part.squares[o + 2 * k + 1].toLong()
        }
        val marked = StringBuilder()
        for (key in corners) marked.cellSquare((key shr 32).toInt(), key.toInt())
        append("""<path d="$outlines" fill="$accent" fill-opacity=".07" stroke="$accent" stroke-opacity=".7" stroke-width=".2" stroke-linejoin="round"/>""")
        append("""<path d="$marked" fill="$accent"/>""")
      }

      scene.candidate?.let { corners ->
        if (scene.newSquare) {
          val t = if (animate) anim(scene.budget * 55 / 100, scene.budget * 30 / 100, "d3-draw") else ""
          append("""<path d="${StringBuilder().polygon(corners)}" pathLength="1" fill="$AMBER" fill-opacity=".15" stroke="$AMBER" stroke-width=".4" stroke-linejoin="round"$t/>""")
          append("""<path d="${StringBuilder().apply { corners.forEach { (cx, cy) -> cellSquare(cx, cy) } }}" fill="$AMBER"/>""")
        } else {
          append("""<path d="${StringBuilder().polygon(corners)}" fill="none" stroke="$AMBER" stroke-opacity=".6" stroke-width=".2" stroke-dasharray=".6 .5"/>""")
        }
      }

      scene.focus?.let { cells ->
        val (x0, y0, fw, fh) = zoomBox(cells)
        append("""<rect x="$x0" y="$y0" width="$fw" height="$fh" fill="none" stroke="$AMBER" stroke-width=".3" stroke-dasharray="1 .6"/>""")
      }
      scene.cursor?.let { (x, y) -> ring(x, y, AMBER, "") }
      scene.pointer?.let { (x, y) -> ring(x, y, SKY, "") }
      scene.probes.forEachIndexed { i, (x, y) ->
        val color = if (isTree(x, y)) EMERALD else ROSE
        val t = if (animate) anim(scene.budget * (10 + 15 * i) / 100, scene.budget * 15 / 100, "d3-pop") else ""
        ring(x, y, color, t)
      }
      append("</svg>")
    }
    div(classes = "overflow-x-auto") { unsafe { +svg } }
    legend(scene.part)
  }

  /** A pointer: a ring around cell ([x], [y]) with the cell filled. */
  private fun StringBuilder.ring(x: Int, y: Int, color: String, extra: String) {
    append("""<g$extra><circle cx="$x.5" cy="$y.5" r="1.5" fill="none" stroke="$color" stroke-width=".35"/>""")
    append("""<rect x="$x" y="$y" width="1" height="1" fill="$color" fill-opacity=".6"/></g>""")
  }

  private fun StringBuilder.cellSquare(x: Int, y: Int) = append("M$x ${y}m.15 .15h.7v.7h-.7z")

  /** A closed path through the centers of [corners]. */
  private fun StringBuilder.polygon(corners: List<Pair<Int, Int>>) = apply {
    corners.forEachIndexed { i, (x, y) -> append(if (i == 0) "M" else "L").append("$x.5 $y.5") }
    append("Z")
  }

  private fun anim(delayMs: Long, durationMs: Long, cls: String) =
    """ class="$cls" style="--t:${delayMs}ms;--d:${durationMs.coerceAtLeast(80)}ms""""

  // ---------- building blocks ----------

  private fun FlowContent.narrative(block: P.() -> Unit) = p(classes = "text-sm text-slate-300 min-h-10", block = block)

  private fun FlowOrPhrasingContent.verdict(tree: Boolean) {
    if (tree) span(classes = "text-emerald-300") { +"✓ tree" } else span(classes = "text-rose-300") { +"✗ empty" }
  }

  private fun FlowContent.stats(part: Int?, cell: Pair<Int, Int>?, squares: Int?) {
    div(classes = "flex flex-wrap items-baseline gap-x-6 gap-y-1 font-mono text-xs text-slate-500") {
      span { +"grid $width × $height · $treeCount trees" }
      if (cell != null) span { +"cell "; span(classes = "text-amber-300") { +pt(cell.first, cell.second) } }
      if (squares != null) {
        span {
          +"part $part squares "
          span(classes = "text-base font-semibold " + if (part == 2) "text-sky-300" else "text-emerald-300") { +"$squares" }
        }
      }
    }
  }

  private fun FlowContent.legend(part: Int?) {
    div(classes = "flex flex-wrap gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      swatch("#64748b", "tree")
      swatch(AMBER, "scan cursor")
      if (part == 2) swatch(SKY, "pointer")
      swatch(EMERALD, "checked: tree")
      swatch(ROSE, "checked: empty")
      if (part != null) swatch(if (part == 2) SKY else EMERALD, "square found")
    }
  }

  private fun FlowContent.swatch(color: String, label: String) {
    span(classes = "flex items-center gap-1") {
      span(classes = "inline-block h-2.5 w-2.5 rounded-sm") { style = "background:$color" }
      +label
    }
  }

  private fun FlowContent.answer(name: String, value: Long) {
    div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
      span(classes = "text-slate-400") { +"$name = " }
      span(classes = "text-lg font-semibold text-emerald-300") { +"$value" }
    }
  }

  private fun pt(x: Int, y: Int) = "($x, $y)"

  private data class TiltStages(
    val side: Pair<Long, Long>,
    val turn: Pair<Long, Long>,
    val checkD: Pair<Long, Long>,
    val slide: Pair<Long, Long>,
    val checkC: Pair<Long, Long>,
    val close: Pair<Long, Long>,
  )

  private companion object {
    const val AMBER = "#fbbf24"
    const val EMERALD = "#34d399"
    const val SKY = "#38bdf8"
    const val ROSE = "#fb7185"

    const val INTRO_HOLD_MS = 2_500L
    const val RESULT_HOLD_MS = 3_500L

    /** Animation time when stepping by hand. */
    const val MANUAL_MS = 1_200L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /** Width the tilted-square zoom view is drawn for. */
    const val ZOOM_PX = 448

    /** Start and end (ms) of each stage of the tilted-square walk-through. */
    val TILT_STAGES = TiltStages(
      side = 0L to 1_200L,
      turn = 1_800L to 4_000L,
      checkD = 4_300L to 4_900L,
      slide = 5_600L to 7_600L,
      checkC = 7_900L to 8_500L,
      close = 9_200L to 10_400L,
    )

    /** Pointers pop in one after another; a found square draws its outline; walk-through steps fade in. */
    const val CSS = """
@keyframes d3-fade { from { opacity: 0; transform: translateY(4px); } to { opacity: 1; transform: none; } }
.d3-fade { animation: d3-fade var(--d) ease-out var(--t) both; }
@keyframes d3-pop { from { opacity: 0; transform: scale(2); } to { opacity: 1; transform: none; } }
.d3-pop { transform-box: fill-box; transform-origin: center; animation: d3-pop var(--d) ease-out var(--t) both; }
@keyframes d3-draw { from { stroke-dashoffset: 1; } to { stroke-dashoffset: 0; } }
.d3-draw { stroke-dasharray: 1; animation: d3-draw var(--d) ease-out var(--t) both; }
"""
  }
}
