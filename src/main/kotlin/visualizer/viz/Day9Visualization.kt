package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day9Solver
import org.example.solver.Day9Solver.PruneResult
import org.example.solver.Day9Solver.Traces
import kotlin.math.ln

/**
 * Day 9 walk-through. The input is a board of circuit traces; damaged cells (`.`) lost their shape.
 * The board is drawn on a canvas, one cell per tile, because a full board is too many shapes for an SVG per frame.
 *
 * Part 1, like [Day9Solver.fixDamagedCells]: passes over the board, row by row. A damaged cell whose neighbours allow
 * exactly one shape gets it at once, so later cells in the same pass already see it. One frame per pass, until a pass
 * fills nothing; the last pass also shows the print time of the repaired board.
 *
 * Part 2, like [Day9Solver.solveCircuit]: the same search as the solver, recorded step by step. Every damaged cell keeps
 * a list of shapes; neighbour deduction and loop pruning shrink the lists until they stop changing, and a guess
 * (with backtracking) is made only when nothing is forced. Then the circuit is walked once around, with its print time.
 *
 * Playback pauses on the first guess and the first dead end.
 */
class Day9Visualization(private val solver: Day9Solver) : Visualization {
  private val raw: List<List<Traces>> = solver.parseGrid(solver.inputLines)

  init {
    require(raw.isNotEmpty() && raw[0].isNotEmpty()) { "Day 9 visualization needs a non-empty board" }
  }

  private val rows = raw.size
  private val cols = raw[0].size
  private val n = rows * cols
  private val obstructions = raw.sumOf { row -> row.count { it == Traces.Obstruction } }
  private val traceCells = n - obstructions
  private val damagedAtStart = raw.sumOf { row -> row.count { it == Traces.Damaged } }

  /**
   * One board state. [grid] holds each cell's symbol. [tags] says where a filled cell's shape came from
   * ([ORIGINAL], a part 1 pass letter, [PROPAGATED] or [GUESSED]); a damaged cell's tag is its number of shapes left.
   * [fresh] cells were filled in this step, in the order the solver filled them; [narrowed] cells lost shapes but
   * are still damaged.
   */
  private class Frame(
    val grid: String,
    val tags: String,
    val fresh: IntArray,
    val narrowed: IntArray,
    val damaged: Int,
  )

  private fun copyOf(grid: Array<Array<Traces>>) = Array(grid.size) { grid[it].clone() }

  /** Damaged cells get their shape count from [count], filled cells their tag from [tags]. */
  private fun frameOf(
    grid: Array<Array<Traces>>,
    tags: CharArray,
    count: (Int, Int) -> Int,
    fresh: IntArray = IntArray(0),
    narrowed: IntArray = IntArray(0),
  ): Frame {
    val g = CharArray(n)
    val t = CharArray(n)
    var damaged = 0
    for (r in 0 until rows) for (c in 0 until cols) {
      val i = r * cols + c
      val trace = grid[r][c]
      g[i] = trace.symbol
      t[i] = if (trace == Traces.Damaged) {
        damaged++
        '0' + count(r, c).coerceIn(0, 9)
      } else {
        tags[i]
      }
    }
    return Frame(String(g), String(t), fresh, narrowed, damaged)
  }

  private fun localCount(grid: Array<Array<Traces>>) = { r: Int, c: Int -> solver.getTraceCandidate(grid, r, c).size }

  // ---------- part 1: repair passes ----------

  private val inputFrame: Frame
  private val passFrames: List<Frame>
  private val repaired: Array<Array<Traces>>

  init {
    val grid = Array(rows) { r -> raw[r].toTypedArray() }
    val tags = CharArray(n) { ORIGINAL }
    inputFrame = frameOf(grid, tags, localCount(grid))
    val frames = mutableListOf<Frame>()
    while (true) {
      val fresh = ArrayList<Int>()
      for (r in 0 until rows) for (c in 0 until cols) {
        if (grid[r][c] != Traces.Damaged) continue
        val candidates = solver.getTraceCandidate(grid, r, c)
        if (candidates.size == 1) {
          grid[r][c] = candidates[0]
          tags[r * cols + c] = passTag(frames.size)
          fresh += r * cols + c
        }
      }
      if (fresh.isEmpty()) break
      frames += frameOf(grid, tags, localCount(grid), fresh.toIntArray())
    }
    passFrames = frames
    repaired = grid
    check(grid.map { it.toList() } == solver.board) { "Repaired board differs from the solver's" }
  }

  private val passes = passFrames.size
  private val answer1 = solver.solvePart1()

  init {
    check(solver.calculateBoardPrintTime(solver.board) == answer1)
  }

  /** Tags of the repaired board, the start of part 2. */
  private val repairedTags: CharArray = CharArray(n).also { tags ->
    val last = passFrames.lastOrNull() ?: inputFrame
    for (i in 0 until n) tags[i] = last.tags[i]
  }

  // ---------- part 2: the search ----------

  private enum class Kind { SEED, DEDUCE, PRUNE, GUESS, CHECK }

  /**
   * One recorded step of the search. [ok] is false where the step ran into a contradiction (or, for [Kind.CHECK],
   * the filled board is not one loop). [round] counts deduce/prune rounds within one search node.
   */
  private class Event(
    val kind: Kind,
    val frame: Frame,
    val depth: Int,
    val round: Int = 0,
    val ok: Boolean = true,
    val prune: PruneResult? = null,
    val cell: Int = -1,
    val options: List<Traces> = emptyList(),
    val choice: Int = 0,
  )

  /** Replays [Day9Solver.solveCircuit] step by step: the same calls, in the same order, with a frame after each. */
  private inner class Recorder {
    val events = ArrayList<Event>()
    var steps = 0
    var nodes = 0
    var guesses = 0
    var deadEnds = 0
    var rounds = 0

    /** Tags of the solved board. */
    var solvedTags: CharArray? = null

    private fun record(event: () -> Event) {
      steps++
      if (events.size < MAX_EVENTS) events += event()
    }

    fun search(grid: Array<Array<Traces>>, tags: CharArray, depth: Int): Array<Array<Traces>>? {
      nodes++
      val candidates = forced(grid, tags, depth)
      if (candidates == null) {
        deadEnds++
        return null
      }
      val next = solver.getBestCandidate(grid, candidates)
      if (next == null) {
        val single = solver.isSingleClosedCircuit(grid)
        record { Event(Kind.CHECK, frameOf(grid, tags, { _, _ -> 0 }), depth, ok = single) }
        if (!single) deadEnds++
        if (single) solvedTags = tags
        return if (single) grid else null
      }
      val (row, col, options) = next
      val cell = row * cols + col
      for ((k, choice) in options.withIndex()) {
        guesses++
        val nextGrid = copyOf(grid)
        nextGrid[row][col] = choice
        val nextTags = tags.copyOf()
        nextTags[cell] = GUESSED
        record {
          val counts = { r: Int, c: Int -> candidates[r][c].size }
          Event(Kind.GUESS, frameOf(nextGrid, nextTags, counts, intArrayOf(cell)), depth, cell = cell, options = options, choice = k)
        }
        search(nextGrid, nextTags, depth + 1)?.let { return it }
      }
      return null
    }

    /** Like the solver's getForcedCellCandidate; null on a contradiction. */
    private fun forced(grid: Array<Array<Traces>>, tags: CharArray, depth: Int): Array<Array<List<Traces>>>? {
      val candidates = Array(rows) { r -> Array(cols) { c -> solver.getTraceCandidate(grid, r, c) } }
      val counts = { r: Int, c: Int -> candidates[r][c].size }
      val queue = ArrayDeque<Pair<Int, Int>>()
      val inQueue = Array(rows) { BooleanArray(cols) }

      val seeded = ArrayList<Int>()
      var stuck = false
      for (row in 0 until rows) for (col in 0 until cols) {
        if (stuck || grid[row][col] != Traces.Damaged) continue
        val cellCandidates = candidates[row][col]
        if (cellCandidates.isEmpty()) stuck = true
        if (cellCandidates.size == 1) {
          grid[row][col] = cellCandidates[0]
          tags[row * cols + col] = PROPAGATED
          inQueue[row][col] = true
          queue.addLast(row to col)
          seeded += row * cols + col
        }
      }
      record { Event(Kind.SEED, frameOf(grid, tags, counts, seeded.toIntArray()), depth, ok = !stuck) }
      if (stuck) return null

      var round = 0
      while (true) {
        round++
        rounds++
        var before = countsOf(grid, candidates)
        val deduced = solver.deduceNeighborConnections(grid, candidates, queue, inQueue)
        var (fresh, narrowed) = diff(before, grid, candidates, tags)
        // A round that starts with nothing queued deduces nothing; only its pruning is worth a frame.
        if (!deduced || fresh.isNotEmpty() || narrowed.isNotEmpty()) {
          record { Event(Kind.DEDUCE, frameOf(grid, tags, counts, fresh, narrowed), depth, round, ok = deduced) }
        }
        if (!deduced) return null

        before = countsOf(grid, candidates)
        val pruned = solver.prunePrematureLoops(grid, candidates, queue, inQueue)
        diff(before, grid, candidates, tags).let { fresh = it.first; narrowed = it.second }
        record {
          Event(
            Kind.PRUNE, frameOf(grid, tags, counts, fresh, narrowed), depth, round,
            ok = pruned != PruneResult.CONTRADICTION, prune = pruned,
          )
        }
        if (pruned == PruneResult.CONTRADICTION) return null
        if (pruned == PruneResult.NO_CHANGE) return candidates
      }
    }

    /** Shapes left per cell: -1 for filled cells. */
    private fun countsOf(grid: Array<Array<Traces>>, candidates: Array<Array<List<Traces>>>) =
      IntArray(n) { i -> if (grid[i / cols][i % cols] == Traces.Damaged) candidates[i / cols][i % cols].size else -1 }

    /** Cells filled since [before] (tagged [PROPAGATED]), in row-major order, and cells that only lost shapes. */
    private fun diff(
      before: IntArray,
      grid: Array<Array<Traces>>,
      candidates: Array<Array<List<Traces>>>,
      tags: CharArray,
    ): Pair<IntArray, IntArray> {
      val fresh = ArrayList<Int>()
      val narrowed = ArrayList<Int>()
      for (i in 0 until n) {
        if (before[i] < 0) continue
        val r = i / cols
        val c = i % cols
        when {
          grid[r][c] != Traces.Damaged -> {
            tags[i] = PROPAGATED
            fresh += i
          }
          candidates[r][c].size < before[i] -> narrowed += i
        }
      }
      return fresh.toIntArray() to narrowed.toIntArray()
    }
  }

  private val recorder = Recorder()
  private val solved: Array<Array<Traces>>? = recorder.search(copyOf(repaired), repairedTags.copyOf(), 0)
  private val events: List<Event> = recorder.events

  private val answer2: Long? = solved?.let { grid ->
    val time = solver.calculateBoardPrintTime(grid.map { it.toList() })
    check(time == solver.solvePart2()) { "Visualization print time $time differs from solvePart2()" }
    time
  }

  /** The solved board, all its traces tagged by where they came from. */
  private val solvedFrame: Frame? = solved?.let { grid -> frameOf(grid, recorder.solvedTags!!, { _, _ -> 0 }) }

  // ---------- frames ----------

  private val p1Start = 1

  /** The last repair pass, which also shows part 1's print time; with no pass, a frame of its own. */
  private val p1End = p1Start + maxOf(passes, 1) - 1
  private val p2Start = p1End + 1

  /** The circuit with part 2's print time, or the dead end if there is none. */
  private val circuitFrame = p2Start + events.size

  override val frameCount: Int = circuitFrame + 1

  override val phases: List<VizPhase> = buildList {
    add(VizPhase("1 · Board", 0))
    add(VizPhase(if (passes > 0) "2 · Part 1 · repair passes" else "2 · Part 1 · print time", p1Start))
    if (events.isNotEmpty()) add(VizPhase("3 · Part 2 · propagate & search", p2Start))
    add(VizPhase(if (solved != null) "4 · Part 2 · circuit & print time" else "4 · Part 2 · no circuit", circuitFrame))
  }

  override val breaks: List<VizBreak> = buildList {
    val firstGuess = events.indexOfFirst { it.kind == Kind.GUESS }
    val firstDead = events.indexOfFirst { !it.ok }
    if (firstGuess >= 0) add(VizBreak(p2Start + firstGuess, "Part 2 · nothing is forced: first guess"))
    if (firstDead >= 0) add(VizBreak(p2Start + firstDead, "Part 2 · first dead end: back up and try the next shape"))
  }.sortedBy { it.step }

  private val breakSteps = breaks.map { it.step }.toSet()

  private val passPlayback = rampSchedule(p1Start, passes, PASSES_MS, STEP_FIRST_MS, 2, MIN_TICK_MS)
  private val searchPlayback = rampSchedule(p2Start, events.size, SEARCH_MS, STEP_FIRST_MS, 2, MIN_TICK_MS)

  override fun playback(step: Int): VizTick = when (step) {
    in breakSteps -> VizTick(step + 1, RESUME_MS)
    0 -> VizTick(1, INTRO_HOLD_MS)
    p1End -> VizTick(step + 1, RESULT_HOLD_MS)
    else -> passPlayback.tickFor(step) ?: searchPlayback.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    fun budget(manual: Long) = when {
      playing && step in breakSteps -> 0L
      playing -> playback(step).delayMs
      else -> manual
    }
    when {
      step == 0 -> intro()
      passes == 0 && step == p1End -> part1Done()
      step <= p1End -> passFrame(step - p1Start, budget(MANUAL_MS))
      step < circuitFrame -> searchFrame(step - p2Start, budget(MANUAL_MS))
      solved != null -> circuit(budget(LOOP_MS))
      else -> part2Done()
    }
  }

  // ---------- intro ----------

  private fun FlowContent.intro() {
    narrative {
      +"The board is $rows × $cols cells: $traceCells trace cells and $obstructions obstructions ("
      code { +"#" }
      +"). "
      span(classes = "text-rose-300") { +"$damagedAtStart cells are damaged" }
      +": their shape is lost. Part 1 fills every damaged cell whose neighbours allow only one shape. "
      +"Part 2 fills the rest so that the traces form one closed circuit through every trace cell."
    }
    board(inputFrame, "step", 0)
    legend(showPasses = false)
    statLine {
      span { +"cells "; span(classes = "text-sky-300") { +"$n" } }
      span { +"traces "; span(classes = "text-sky-300") { +"${traceCells - damagedAtStart}" } }
      span { +"damaged "; span(classes = "text-rose-300") { +"$damagedAtStart" } }
      span { +"obstructions $obstructions" }
    }
  }

  // ---------- part 1 ----------

  private fun FlowContent.passFrame(k: Int, budgetMs: Long) {
    val f = passFrames[k]
    val left = f.damaged
    narrative {
      if (k == 0) {
        +"Part 1 · pass 1. For each damaged cell, row by row: a neighbour whose trace points at it "
        span(classes = "text-slate-100") { +"must" }
        +" be joined; a damaged neighbour "
        span(classes = "text-slate-100") { +"may" }
        +" be; an obstruction, the edge or a trace pointing away rules that side out. "
        +"If exactly one shape fits, the cell gets it at once, so later cells in the same pass already see it. "
      } else {
        +"Part 1 · pass ${k + 1}: the shapes filled so far give more damaged cells a single fit. "
      }
      span(classes = "font-semibold text-amber-300") { +"${f.fresh.size} filled" }
      +", $left still damaged."
      if (k == passes - 1) span(classes = "text-emerald-300") { +" The next pass fills nothing, so part 1 stops here." }
    }
    board(f, "step", budgetMs)
    passBars(k)
    legend(showPasses = true)
    statLine {
      span { +"pass "; span(classes = "text-sky-300") { +"${k + 1}" }; +" / $passes" }
      span { +"filled "; span(classes = "text-amber-300") { +"${f.fresh.size}" } }
      span { +"repaired "; span(classes = "text-sky-300") { +"${damagedAtStart - left}" }; +" / $damagedAtStart" }
      span { +"damaged "; span(classes = "text-rose-300") { +"$left" } }
    }
    if (k == passes - 1) printTime1()
  }

  /** Cells filled per pass, on a log scale; pass [current] highlighted. */
  private fun FlowContent.passBars(current: Int) {
    val max = passFrames.maxOf { it.fresh.size }
    div(classes = "flex h-12 items-end gap-1") {
      passFrames.forEachIndexed { k, f ->
        val h = 8 + 92 * ln(1.0 + f.fresh.size) / ln(1.0 + max)
        val tone = when {
          k == current -> "bg-amber-400"
          k < current -> "bg-sky-700"
          else -> "bg-slate-800"
        }
        div(classes = "flex-1 rounded-sm $tone") {
          style = "height:${"%.1f".format(java.util.Locale.ROOT, h)}%"
          title = "pass ${k + 1}: ${f.fresh.size} filled"
        }
      }
    }
  }

  /** Part 1's only frame when no pass fills anything. */
  private fun FlowContent.part1Done() {
    board(inputFrame, "step", 0)
    legend(showPasses = false)
    printTime1()
  }

  /** Part 1's print time, shown under its last pass. */
  private fun FlowContent.printTime1() {
    val last = passFrames.lastOrNull() ?: inputFrame
    p(classes = "text-sm text-slate-300") {
      +"Part 1 · print time. After $passes ${if (passes == 1) "pass" else "passes"}, ${damagedAtStart - last.damaged} damaged cells are repaired and "
      span(classes = "text-rose-300") { +"${last.damaged} stay damaged" }
      +" (they count 0). Each cell counts its base time × (1 + row + 1000 × column), so a column weighs 1000 rows."
    }
    printTable(solver.board)
    div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", "$answer1") }
  }

  /** Each shape's count, base time and share of the print time of [board]. */
  private fun FlowContent.printTable(board: List<List<Traces>>) {
    val totals = Traces.entries.associateWith { 0L }.toMutableMap()
    val counts = Traces.entries.associateWith { 0 }.toMutableMap()
    for (r in board.indices) for (c in board[r].indices) {
      val t = board[r][c]
      counts[t] = counts.getValue(t) + 1
      totals[t] = totals.getValue(t) + t.basePrintTime * (1L + r + 1000L * c)
    }
    table(classes = "w-full max-w-xl font-mono text-xs") {
      thead {
        tr(classes = "text-left text-slate-500") {
          th { +"shape" }
          th(classes = "text-right") { +"cells" }
          th(classes = "text-right") { +"base" }
          th(classes = "text-right") { +"Σ base × (1 + row + 1000·col)" }
        }
      }
      tbody(classes = "text-slate-300") {
        for (t in Traces.entries) {
          if (counts.getValue(t) == 0) continue
          tr {
            td(classes = "text-amber-200") { +"${t.symbol}" }
            td(classes = "text-right") { +"${counts.getValue(t)}" }
            td(classes = "text-right text-slate-500") { +"${t.basePrintTime}" }
            td(classes = "text-right") { +"${totals.getValue(t)}" }
          }
        }
      }
    }
  }

  // ---------- part 2 ----------

  private fun FlowContent.searchFrame(k: Int, budgetMs: Long) {
    val e = events[k]
    val f = e.frame
    val where = if (e.depth > 0) " (guess depth ${e.depth})" else ""
    narrative {
      when (e.kind) {
        Kind.SEED -> {
          if (e.depth == 0) {
            +"Part 2 · the traces must form one closed circuit. Each of the ${f.damaged + f.fresh.size} damaged cells gets "
            +"the list of shapes its neighbours allow (brighter red = more shapes left). "
          } else {
            +"After the guess$where, every damaged cell's list is rebuilt from its neighbours. "
          }
          if (f.fresh.isNotEmpty()) span(classes = "text-amber-300") { +"${f.fresh.size} cells have one shape and are filled." }
          else +"No list has a single shape yet."
          if (!e.ok) span(classes = "text-rose-300") { +" A cell has no shape at all: dead end." }
        }
        Kind.DEDUCE -> {
          +"Round ${e.round} · neighbour deduction$where: each newly filled cell tells its damaged neighbours whether they "
          +"must join it. Shapes that disagree are dropped; a cell left with one shape is filled and tells its own neighbours. "
          counts(f)
          if (!e.ok) span(classes = "text-rose-300") { +" A cell has no shape left: dead end." }
        }
        Kind.PRUNE -> {
          +"Round ${e.round} · loop pruning$where: joined traces form chains (union–find). A shape that would close a chain "
          +"into a loop that misses some cells is dropped. "
          counts(f)
          when (e.prune) {
            PruneResult.CONTRADICTION ->
              span(classes = "text-rose-300") { +" A closed loop already misses some cells, or a cell has no shape: dead end." }
            PruneResult.NO_CHANGE ->
              if (f.damaged == 0) span(classes = "text-emerald-300") { +" Nothing changes, and no cell is damaged." }
              else span(classes = "text-sky-300") { +" Nothing changes: a guess is needed." }
            else -> span(classes = "text-slate-400") { +" Something changed: another round." }
          }
        }
        Kind.GUESS -> {
          val options = e.options.joinToString(" ") { "${it.symbol}" }
          +"No cell is forced. Cell (${e.cell / cols}, ${e.cell % cols}) has the fewest shapes left ($options). "
          span(classes = "text-pink-300") {
            +"Guess ${e.options[e.choice].symbol} (${e.choice + 1} of ${e.options.size}), depth ${e.depth + 1}."
          }
          if (e.choice > 0) +" The previous shape led to a dead end."
        }
        Kind.CHECK -> {
          +"Every cell is filled$where. "
          if (e.ok) span(classes = "text-emerald-300") { +"The traces form one closed circuit through all $traceCells trace cells." }
          else span(classes = "text-rose-300") { +"The traces do not form one closed circuit: dead end." }
        }
      }
    }
    board(f, "step", budgetMs)
    legend(showPasses = passes > 0)
    statLine {
      span { +"step "; span(classes = "text-sky-300") { +"${k + 1}" }; +" / ${events.size}" }
      span { +"damaged "; span(classes = "text-rose-300") { +"${f.damaged}" } }
      span { +"depth ${e.depth}" }
      if (recorder.guesses > 0) span { +"guesses ${recorder.guesses} · dead ends ${recorder.deadEnds}" }
    }
    if (k == events.size - 1 && recorder.steps > events.size) {
      p(classes = "text-xs text-slate-500") { +"The search took ${recorder.steps} steps; the first ${events.size} are shown." }
    }
  }

  private fun P.counts(f: Frame) {
    span(classes = "text-amber-300") { +"${f.fresh.size} filled" }
    +", "
    span(classes = "text-sky-300") { +"${f.narrowed.size} narrowed" }
    +", ${f.damaged} still damaged."
  }

  private fun FlowContent.circuit(budgetMs: Long) {
    narrative {
      +"The circuit, walked once around from its first cell: one loop through all $traceCells trace cells. "
      +"Found in ${recorder.rounds} rounds of deduction and pruning"
      +if (recorder.guesses == 0) ", with no guess." else ", ${recorder.guesses} guesses and ${recorder.deadEnds} dead ends."
    }
    board(solvedFrame!!, "loop", budgetMs)
    p(classes = "text-sm text-slate-300") {
      +"Part 2 · print time of the circuit, with the same weights as part 1. The ${damagedAtStart - (passFrames.lastOrNull() ?: inputFrame).damaged}"
      +" cells part 1 repaired plus the rest, filled by the search, now count too."
    }
    printTable(solved!!.map { it.toList() })
    div(classes = "flex flex-wrap gap-3") {
      answer("solvePart1()", "$answer1")
      answer("solvePart2()", "$answer2")
    }
  }

  private fun FlowContent.part2Done() {
    narrative { span(classes = "text-rose-300") { +"No shape choice turns this board into a single closed circuit." } }
    events.lastOrNull()?.let { board(it.frame, "step", 0) }
  }

  // ---------- drawing ----------

  /** Pixels per cell, so a board is drawn about [BOARD_PX] wide. */
  private val cellPx = (BOARD_PX / maxOf(rows, cols)).coerceIn(3, 18)

  /**
   * [f] on a canvas. [mode] "step" draws the board and then fills [Frame.fresh] cells one by one over [budgetMs];
   * "loop" walks the circuit over [budgetMs]; "done" draws the walked circuit at once.
   */
  private fun FlowContent.board(f: Frame, mode: String, budgetMs: Long) {
    div(classes = "flex justify-center rounded-md bg-slate-950/60 p-2") {
      unsafe {
        +(
          """<canvas data-d9 width="${cols * cellPx * SCALE}" height="${rows * cellPx * SCALE}" """ +
            """style="width:${cols * cellPx}px;max-width:100%;height:auto;max-height:72vh" role="img"></canvas>"""
          )
      }
    }
    script {
      unsafe {
        +"(()=>{const o={r:$rows,c:$cols,g:'${f.grid}',t:'${f.tags}',f:[${f.fresh.joinToString(",")}],"
        +"n:[${f.narrowed.joinToString(",")}],p:${maxOf(1, passes)},m:'$mode',ms:${if (budgetMs >= MIN_ANIM_MS) budgetMs else 0}};"
        +DRAW_JS
        +"})();"
      }
    }
  }

  private fun FlowContent.legend(showPasses: Boolean) {
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      swatch("#475569", "input trace")
      if (showPasses) {
        span(classes = "inline-flex items-center gap-1.5") {
          span(classes = "inline-block h-2.5 w-6 rounded-sm") {
            style = "background:linear-gradient(90deg,hsl(195,70%,60%),hsl(280,70%,60%))"
          }
          +"repaired, pass 1 → last"
        }
      }
      swatch("#34d399", "filled by part 2")
      swatch("#f472b6", "guessed")
      swatch("#fbbf24", "filled this step")
      span(classes = "inline-flex items-center gap-1.5") {
        span(classes = "inline-block h-2.5 w-2.5 rounded-sm border border-sky-400") {}
        +"lost shapes this step"
      }
      span(classes = "inline-flex items-center gap-1.5") {
        span(classes = "inline-block h-2.5 w-6 rounded-sm") {
          style = "background:linear-gradient(90deg,rgba(244,63,94,.26),rgba(244,63,94,.6))"
        }
        +"damaged, 2 → 6 shapes left"
      }
      swatch("#1e293b", "obstruction")
    }
  }

  private fun FlowContent.swatch(color: String, label: String) {
    span(classes = "inline-flex items-center gap-1.5") {
      span(classes = "inline-block h-2.5 w-2.5 rounded-sm") { style = "background:$color" }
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

  private companion object {
    const val ORIGINAL = 'o'
    const val PROPAGATED = 'p'
    const val GUESSED = 'g'

    /** Part 1 pass k (from 0) tags its cells with a letter; passes past Z share it. */
    fun passTag(k: Int): Char = 'A' + k.coerceAtMost(25)

    /** Search steps kept as frames; a longer search still runs to the end. */
    const val MAX_EVENTS = 300

    const val BOARD_PX = 840
    const val SCALE = 2

    const val INTRO_HOLD_MS = 3_000L
    const val RESULT_HOLD_MS = 4_000L
    const val STEP_FIRST_MS = 2_200L
    const val PASSES_MS = 14_000L
    const val SEARCH_MS = 16_000L
    const val MIN_TICK_MS = 150L

    /** The circuit walk, playing or stepped to by hand. */
    const val LOOP_MS = 7_000L

    /** Pressing Play on a break: the frame was already shown, so move on after this. */
    const val RESUME_MS = 400L

    /** Frame time when stepping by hand. */
    const val MANUAL_MS = 1_500L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /**
     * Draws `o` on the frame's canvas. Each trace is a polyline from one edge through the cell's center to the other.
     * "step": fresh cells start as damaged and are filled in order, in amber; narrowed cells get a sky outline.
     * "loop"/"done": the circuit, colored around the loop by its walk order. HTMX runs inline scripts in swapped content.
     */
    const val DRAW_JS = """
const cv=document.querySelector('#viz canvas[data-d9]');if(!cv)return;
const x=cv.getContext('2d'),C=o.c,R=o.r,s=cv.width/C,lw=Math.max(1,s*.36);
const D={'|':[0,-1,0,1],'-':[-1,0,1,0],'F':[0,1,1,0],'7':[0,1,-1,0],'L':[0,-1,1,0],'J':[0,-1,-1,0]};
const P=Math.max(1,o.p-1);
const tone=t=>t==='p'?'#34d399':t==='g'?'#f472b6':(t>='A'&&t<='Z')?'hsl('+(195+85*Math.min(1,(t.charCodeAt(0)-65)/P))+',70%,60%)':'#475569';
x.lineJoin='round';x.lineCap='butt';
const bg=(X,Y,c)=>{x.fillStyle='#020617';x.fillRect(X,Y,s,s);if(c){x.fillStyle=c;x.fillRect(X,Y,s,s);}};
function trace(i,color,w,glow){const ch=o.g[i],X=(i%C)*s,Y=Math.floor(i/C)*s,d=D[ch];
 bg(X,Y,glow);
 if(ch==='#'){x.fillStyle='#1e293b';x.fillRect(X+s*.12,Y+s*.12,s*.76,s*.76);return;}
 if(!d){damaged(i);return;}
 const m=s/2;x.strokeStyle=color;x.lineWidth=w;x.beginPath();
 x.moveTo(X+m+d[0]*m,Y+m+d[1]*m);x.lineTo(X+m,Y+m);x.lineTo(X+m+d[2]*m,Y+m+d[3]*m);x.stroke();}
function damaged(i,k){const X=(i%C)*s,Y=Math.floor(i/C)*s;k=k===undefined?+o.t[i]:k;bg(X,Y);
 x.fillStyle=k===0?'#e11d48':'rgba(244,63,94,'+Math.min(.7,.12+.08*k)+')';x.fillRect(X+s*.08,Y+s*.08,s*.84,s*.84);}
let seq=[];const fresh=new Set(o.f);
if(o.m==='step'){
 for(let i=0;i<R*C;i++){if(fresh.has(i))damaged(i,4);else trace(i,tone(o.t[i]),lw);}
 x.strokeStyle='#38bdf8';x.lineWidth=Math.max(1,s*.14);
 for(const i of o.n)x.strokeRect((i%C)*s+s*.1,Math.floor(i/C)*s+s*.1,s*.8,s*.8);
 seq=o.f;
}else{
 for(let i=0;i<R*C;i++)trace(i,'#1e293b',lw);
 const st=[...o.g].findIndex(ch=>D[ch]);
 if(st>=0){let prev=-1,cur=st;
  for(let guard=0;guard<R*C;guard++){seq.push(cur);const d=D[o.g[cur]],r=Math.floor(cur/C),c=cur%C;let nx=-1;
   for(let j=0;j<4;j+=2){const nr=r+d[j+1],nc=c+d[j];if(nr<0||nr>=R||nc<0||nc>=C)continue;const v=nr*C+nc;if(v!==prev){nx=v;break;}}
   if(nx<0||nx===st)break;prev=cur;cur=nx;}}
}
const L=seq.length;
const show=k=>{const i=seq[k];if(o.m==='step')trace(i,'#fbbf24',lw*1.15,'rgba(251,191,36,.22)');
 else trace(i,'hsl('+Math.round(360*k/L)+',75%,62%)',lw*1.25);};
let k=0;const upto=e=>{for(;k<e;k++)show(k);};
if(!o.ms||!L){upto(L);return;}
const t0=performance.now(),span=o.ms*(o.m==='step'?.7:.9);
const tick=now=>{if(!cv.isConnected)return;const u=Math.min(1,(now-t0)/span);upto(Math.ceil(u*L));if(u<1)requestAnimationFrame(tick);};
requestAnimationFrame(tick);
"""
  }
}
