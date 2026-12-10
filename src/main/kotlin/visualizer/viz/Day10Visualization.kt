package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day10Solver
import org.example.solver.Day10Solver.Direction
import org.example.solver.Day10Solver.Maze
import org.example.solver.Day10Solver.Position

/**
 * Day 10 walk-through. The input holds several mazes; each has robots (`@`), shelters (`S`) and crystals (`#`).
 * Each maze is drawn on a canvas, one cell per tile.
 *
 * Part 1, like [Day10Solver.findMinimumAssignment]: per maze, a BFS from every shelter gives each robot's distance to
 * every shelter; the Hungarian algorithm then gives every robot its own shelter with the least total distance.
 * The answer is the product of the totals.
 *
 * Part 2, like [Day10Solver.solvePart2Moves]: one command moves every robot the same way. A robot facing a crystal
 * stays put, and so does a robot facing another robot that stays put: robots never share a cell. The shortest command sequence that leaves each robot on its part 1 shelter is replayed move by move.
 * The answer is the product of the sequence lengths.
 *
 * Each maze's part 2 first shows the search that finds the sequence ([Day10Search]: A* expansions, rollbacks
 * included), then the sequence itself.
 *
 * Playback pauses on the first rollback of the search and on the first move where a robot is blocked.
 */
class Day10Visualization(private val solver: Day10Solver) : Visualization {

  /** One maze, with everything both parts need about it. */
  private inner class MazeRun(val index: Int, val maze: Maze) {
    val rows = maze.rows
    val cols = maze.cols
    val cells = rows * cols
    val n = maze.robots.size
    val m = maze.shelters.size
    val open = maze.map.sumOf { row -> row.count { it.isWalkable } }

    fun idx(p: Position) = p.row * cols + p.col

    /** Tiles row by row: `#`, `.` or `S` (robots stand on `.`). */
    val grid: String = buildString(cells) { for (row in maze.map) for (t in row) append(t.symbol) }

    /** Robot r's distance to shelter s, or null if it cannot get there. */
    val distances: List<List<Long?>> = solver.computeRobotShelterDistances(maze)

    val assignment = solver.findMinimumAssignment(maze)
      ?: error("Maze ${index + 1} has no robot-to-shelter assignment")

    init {
      check(assignment.pairs.map { it.first } == maze.robots) { "Assignment is not in robot order" }
    }

    /** Index in [Maze.shelters] of robot r's shelter. */
    val shelterOf: IntArray = IntArray(n) { r -> maze.shelters.indexOf(assignment.pairs[r].second) }
    val total = assignment.totalMovement

    /** Each robot in turn takes the nearest free shelter; null if that strands a robot. */
    val greedy: Long? = run {
      val used = BooleanArray(m)
      var sum = 0L
      for (r in 0 until n) {
        var best = -1
        var bestDist = Long.MAX_VALUE
        for (s in 0 until m) {
          val d = distances[r][s] ?: continue
          if (!used[s] && d < bestDist) {
            best = s
            bestDist = d
          }
        }
        if (best < 0) return@run null
        used[best] = true
        sum += bestDist
      }
      sum
    }

    val paths: List<IntArray> = assignment.pairs.map { (from, to) ->
      (solver.aStarPath(maze, from, to) ?: error("Maze ${index + 1}: no path from $from to $to")).map(::idx).toIntArray()
    }

    /** Distance from each cell to its nearest shelter (-1 for crystals and cut-off cells), and that shelter's index. */
    val nearest = IntArray(cells) { -1 }
    val nearDist: IntArray = bfs(maze, maze.shelters, nearest)
    val farthest = nearDist.maxOrNull()?.coerceAtLeast(0) ?: 0

    /** Per robot, every cell's distance to that robot's shelter. */
    val goalDist: List<IntArray> = shelterOf.map { bfs(maze, listOf(maze.shelters[it]), null) }

    val targets: IntArray = IntArray(n) { r -> idx(assignment.pairs[r].second) }

    /** Part 2 needs at least this many moves: the farthest robot's distance to its shelter. */
    val bound: Int = (0 until n).maxOfOrNull { r -> goalDist[r][idx(maze.robots[r])] } ?: 0

    val hues: List<Int> = List(n) { (HUE_START + it * 360 / maxOf(1, n)) % 360 }

    /** The part 2 search, recorded as it runs; it gives the moves. */
    val search = Day10Search(solver, maze, index, solver.mazes.size, targets, hues)
    val moves: List<Direction> = search.moves

    /** Robot cells before the first move and after each move. */
    val states: List<IntArray> = buildList {
      var cur = maze.robots
      add(cur.map(::idx).toIntArray())
      for (d in moves) {
        cur = solver.stepRobots(maze, cur, d)
        add(cur.map(::idx).toIntArray())
      }
    }

    init {
      check(states.last().contentEquals(targets)) { "Maze ${index + 1}: moves do not end on the shelters" }
    }

    /** Robots that did not move on move [t] (from 1). */
    fun blocked(t: Int): List<Int> = (0 until n).filter { states[t][it] == states[t - 1][it] }

    /** The robot that robot [r], blocked on move [t], ran into; null if a crystal stopped it. */
    fun blocker(t: Int, r: Int): Int? {
      val from = states[t - 1][r]
      val next = maze.step(from / cols, from % cols, moves[t - 1]).let(::idx)
      if (next == from) return null
      return (0 until n).firstOrNull { it != r && states[t - 1][it] == next }
    }

    /** Robot r's cells over moves 0..[t], without repeats from waiting. */
    fun trail(r: Int, t: Int): IntArray {
      val out = ArrayList<Int>()
      for (k in 0..t) if (out.isEmpty() || out.last() != states[k][r]) out += states[k][r]
      return out.toIntArray()
    }

    /** Hue of the robot sent to each shelter, -1 if none. */
    val shelterHues: List<Int> = List(m) { s -> shelterOf.indexOf(s).let { r -> if (r < 0) -1 else hues[r] } }
  }

  /** Multi-source BFS over walkable cells. Writes the source index reaching each cell into [owner] if given. */
  private fun bfs(maze: Maze, sources: List<Position>, owner: IntArray?): IntArray {
    val cols = maze.cols
    val dist = IntArray(maze.rows * cols) { -1 }
    val queue = ArrayDeque<Int>()
    sources.forEachIndexed { k, p ->
      val i = p.row * cols + p.col
      if (maze.isWalkable(p.row, p.col) && dist[i] < 0) {
        dist[i] = 0
        owner?.set(i, k)
        queue.addLast(i)
      }
    }
    while (queue.isNotEmpty()) {
      val i = queue.removeFirst()
      for (d in Direction.entries) {
        val nr = i / cols + d.dRow
        val nc = i % cols + d.dCol
        if (!maze.isWalkable(nr, nc)) continue
        val j = nr * cols + nc
        if (dist[j] < 0) {
          dist[j] = dist[i] + 1
          owner?.set(j, owner[i])
          queue.addLast(j)
        }
      }
    }
    return dist
  }

  private val runs: List<MazeRun> = solver.mazes.mapIndexed { k, maze -> MazeRun(k, maze) }

  init {
    require(runs.isNotEmpty()) { "Day 10 visualization needs at least one maze" }
  }

  private val mazeCount = runs.size
  private val answer1: Long = runs.fold(1L) { acc, r -> acc * r.total }
  private val answer2: Long = runs.fold(1L) { acc, r -> acc * r.moves.size }

  init {
    check(answer1 == solver.solvePart1()) { "Visualization total $answer1 differs from solvePart1()" }
  }

  // ---------- frames ----------

  private val p1Start = 1
  private fun floodStep(k: Int) = p1Start + 2 * k
  private fun pathsStep(k: Int) = p1Start + 2 * k + 1
  private val p1Result = p1Start + 2 * mazeCount

  /**
   * First part 2 frame of each maze, then the frame after the last maze. A maze's part 2 is its search
   * ([Day10Search.frames] frames, ending on the goal), then the solution: before any move, and after each move.
   */
  private val p2Starts: IntArray = IntArray(mazeCount + 1).also { starts ->
    starts[0] = p1Result + 1
    for (k in 0 until mazeCount) starts[k + 1] = starts[k] + runs[k].search.frames + runs[k].moves.size + 1
  }
  private val p2Result = p2Starts[mazeCount]

  /** First solution frame of maze [k], before any move. */
  private fun solutionStep(k: Int) = p2Starts[k] + runs[k].search.frames

  /** Part 2 frame [step] as (maze, search frame or null, moves made so far or null). */
  private data class P2Frame(val k: Int, val search: Int?, val t: Int?)

  private fun locate(step: Int): P2Frame {
    val k = (0 until mazeCount).last { p2Starts[it] <= step }
    val i = step - p2Starts[k]
    val frames = runs[k].search.frames
    return if (i < frames) P2Frame(k, i, null) else P2Frame(k, null, i - frames)
  }

  override val frameCount: Int = p2Result + 1

  override val phases: List<VizPhase> = buildList {
    add(VizPhase("1 · Mazes", 0))
    add(VizPhase("2 · Part 1 · BFS & assignment", p1Start))
    add(VizPhase("3 · Part 1 · product", p1Result))
    for (k in 0 until mazeCount) add(VizPhase("${4 + k} · Part 2 · maze ${k + 1}", p2Starts[k]))
    add(VizPhase("${4 + mazeCount} · Part 2 · product", p2Result))
  }

  override val breaks: List<VizBreak> = buildList {
    for (k in 0 until mazeCount) {
      val i = runs[k].search.firstRollbackFrame ?: continue
      add(VizBreak(p2Starts[k] + i, "Part 2 · first rollback: A* drops the line it was on and resumes from an earlier state"))
      break
    }
    for (k in 0 until mazeCount) {
      val run = runs[k]
      val t = (1..run.moves.size).firstOrNull { run.blocked(it).isNotEmpty() } ?: continue
      add(VizBreak(solutionStep(k) + t, "Part 2 · a robot is blocked and stays put: crystals and other robots let robots wait"))
      break
    }
  }.sortedBy { it.step }

  private val breakSteps = breaks.map { it.step }.toSet()

  private val searchPlayback = (0 until mazeCount).map { k ->
    val frames = runs[k].search.frames - 1
    if (frames <= 1) return@map java.util.TreeMap<Int, VizTick>()
    rampSchedule(p2Starts[k], frames, (frames * SEARCH_PACE_MS).coerceIn(SEARCH_MIN_MS, SEARCH_MAX_MS), SEARCH_FIRST_MS, 3, MIN_TICK_MS)
  }

  private val movePlayback = (0 until mazeCount).map { k ->
    val moves = runs[k].moves.size
    if (moves <= 1) return@map java.util.TreeMap<Int, VizTick>()
    rampSchedule(solutionStep(k) + 1, moves - 1, (moves * MOVE_PACE_MS).coerceIn(MOVE_MIN_MS, MOVE_MAX_MS), MOVE_FIRST_MS, 2, MIN_TICK_MS)
  }

  override fun playback(step: Int): VizTick {
    if (step in breakSteps) return VizTick(step + 1, RESUME_MS)
    return when {
      step == 0 -> VizTick(1, INTRO_HOLD_MS)
      step < p1Result -> VizTick(step + 1, if ((step - p1Start) % 2 == 0) FLOOD_MS else PATHS_MS)
      step == p1Result -> VizTick(step + 1, RESULT_HOLD_MS)
      step < p2Result -> {
        val (k, i, t) = locate(step)
        when {
          i == 0 -> VizTick(step + 1, MAZE_INTRO_MS)
          i == runs[k].search.frames - 1 -> VizTick(step + 1, GOAL_HOLD_MS)
          i != null -> searchPlayback[k].tickFor(step) ?: super.playback(step)
          t == 0 -> VizTick(step + 1, SOLUTION_INTRO_MS)
          t == runs[k].moves.size -> VizTick(step + 1, MAZE_DONE_MS)
          else -> movePlayback[k].tickFor(step) ?: super.playback(step)
        }
      }
      else -> super.playback(step)
    }
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    fun budget(manual: Long) = when {
      playing && step in breakSteps -> 0L
      playing -> playback(step).delayMs
      else -> manual
    }
    when {
      step == 0 -> intro()
      step < p1Result -> {
        val k = (step - p1Start) / 2
        if ((step - p1Start) % 2 == 0) flood(runs[k], budget(FLOOD_MS)) else assignment(runs[k], budget(PATHS_MS))
      }
      step == p1Result -> part1Done()
      step < p2Result -> {
        val (k, i, t) = locate(step)
        if (i != null) with(runs[k].search) { frame(i) } else moveFrame(runs[k], t!!, budget(MANUAL_MS))
      }
      else -> part2Done()
    }
  }

  // ---------- intro ----------

  private fun FlowContent.intro() {
    narrative {
      +"The input holds $mazeCount ${if (mazeCount == 1) "maze" else "mazes"}. Each has robots ("
      code { +"@" }
      +") and shelters ("
      code { +"S" }
      +"); crystals ("
      code { +"#" }
      +") block the way. "
      span(classes = "text-slate-100") { +"Part 1" }
      +": send every robot to a shelter of its own with the fewest steps in total. "
      span(classes = "text-slate-100") { +"Part 2" }
      +": one command moves all robots the same way; a robot facing a crystal, or a robot that cannot move, stays put, "
      +"so robots never share a cell. Find the fewest commands "
      +"that leave each robot on its part 1 shelter. Each answer is the product over the mazes."
    }
    div(classes = "flex flex-wrap items-start justify-center gap-3 rounded-md bg-slate-950/60 p-2") {
      for (run in runs) {
        div(classes = "space-y-1") {
          mazeCanvas("intro${run.index}", run, INTRO_PX, "static", 0, "R:${ints(run.states[0])}")
          div(classes = "font-mono text-[11px] text-slate-500") {
            +"maze ${run.index + 1} · ${run.rows}×${run.cols} · ${run.n} robots · ${run.m} shelters"
          }
        }
      }
    }
    legend(targets = false, blocked = false)
  }

  // ---------- part 1 ----------

  private fun FlowContent.flood(run: MazeRun, budgetMs: Long) {
    narrative {
      +"Part 1 · maze ${run.index + 1} of $mazeCount. A BFS from each of the ${run.m} shelters gives its distance to every "
      +"open cell, and so every robot's distance to every shelter. Here each cell takes the color of its nearest shelter, "
      +"darker the farther it is (the color of the robot that shelter will get in the end)."
    }
    board {
      mazeCanvas(
        "m${run.index}", run, BOARD_PX, "flood", anim(budgetMs, 0.8),
        "R:${ints(run.states[0])},d:${ints(run.nearDist)},n:${ints(run.nearest)},SH:${run.shelterHues},mx:${run.farthest}",
      )
    }
    legend(targets = false, blocked = false)
    statLine {
      span { +"maze "; span(classes = "text-sky-300") { +"${run.index + 1}" }; +" / $mazeCount" }
      span { +"open cells ${run.open}" }
      span { +"BFS runs ${run.m}" }
      span { +"farthest cell from any shelter "; span(classes = "text-sky-300") { +"${run.farthest}" } }
    }
  }

  private fun FlowContent.assignment(run: MazeRun, budgetMs: Long) {
    narrative {
      +"Part 1 · maze ${run.index + 1}. The Hungarian algorithm gives each of the ${run.n} robots its own shelter so that "
      +"the distances add up to the least: "
      span(classes = "font-semibold text-amber-300") { +"${run.total} steps" }
      +"."
      when (val g = run.greedy) {
        null -> +" Taking the nearest free shelter robot by robot would strand a robot."
        run.total -> +" Here taking the nearest free shelter robot by robot happens to do as well."
        else -> span(classes = "text-slate-400") {
          +" Taking the nearest free shelter robot by robot would cost $g, ${g - run.total} more."
        }
      }
    }
    board {
      mazeCanvas(
        "m${run.index}", run, BOARD_PX, "paths", anim(budgetMs, 0.85),
        "T:${ints(run.targets)},p:[${run.paths.joinToString(",") { ints(it) }}]",
      )
    }
    legend(targets = true, blocked = false)
    distanceTable(run)
    statLine {
      span { +"maze "; span(classes = "text-sky-300") { +"${run.index + 1}" }; +" / $mazeCount" }
      span { +"total "; span(classes = "text-amber-300") { +"${run.total}" } }
      span { +"running product "; span(classes = "text-sky-300") { +"${runs.take(run.index + 1).fold(1L) { a, r -> a * r.total }}" } }
    }
  }

  /** Robot × shelter distances, each robot's assigned shelter highlighted in its color. */
  private fun FlowContent.distanceTable(run: MazeRun) {
    div(classes = "overflow-x-auto") {
      table(classes = "font-mono text-xs") {
        thead {
          tr(classes = "text-slate-500") {
            th(classes = "px-1.5 text-left") { +"robot \\ shelter" }
            for (s in 0 until run.m) th(classes = "px-1.5 text-right") {
              title = "row ${run.maze.shelters[s].row}, col ${run.maze.shelters[s].col}"
              +"S${s + 1}"
            }
          }
        }
        tbody(classes = "text-slate-400") {
          for (r in 0 until run.n) {
            tr {
              td(classes = "px-1.5") {
                robotDot(run.hues[r])
                +" @${r + 1}"
              }
              for (s in 0 until run.m) {
                val d = run.distances[r][s]
                val chosen = run.shelterOf[r] == s
                td(classes = "px-1.5 text-right" + if (chosen) " font-semibold text-slate-950" else "") {
                  if (chosen) style = "background:${hsl(run.hues[r])}"
                  +(d?.toString() ?: "—")
                }
              }
            }
          }
        }
      }
    }
  }

  private fun FlowContent.part1Done() {
    narrative {
      +"Part 1 · the least total steps of every maze, multiplied together."
    }
    resultTable(
      listOf("maze", "robots", "least total steps"),
      runs.map { listOf("${it.index + 1}", "${it.n}", "${it.total}") },
      runs.joinToString(" × ") { "${it.total}" } + " = $answer1",
    )
    div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", "$answer1") }
  }

  // ---------- part 2 ----------

  private fun FlowContent.moveFrame(run: MazeRun, t: Int, budgetMs: Long) {
    val total = run.moves.size
    val now = run.states[t]
    val left = IntArray(run.n) { r -> run.goalDist[r][now[r]] }
    val home = left.count { it == 0 }
    val blocked = if (t > 0) run.blocked(t) else emptyList()
    narrative {
      if (t == 0) {
        +"Part 2 · maze ${run.index + 1}, the solution. The search took ${run.search.expansions} expansions and "
        +"${run.search.rollbacks} rollbacks to find it. The farthest robot alone needs ${run.bound} moves; "
        span(classes = "font-semibold text-amber-300") { +"the shortest sequence has $total" }
        +", played out here move by move."
      } else {
        val d = run.moves[t - 1]
        +"Move $t / $total: "
        span(classes = "font-semibold text-amber-300") { +"${arrow(d)} ${d.name}" }
        +". "
        if (blocked.isEmpty()) {
          +"Every robot moves. "
        } else {
          span(classes = "text-rose-300") {
            +blocked.joinToString("; ") { r ->
              "@${r + 1} " + when (val by = run.blocker(t, r)) {
                null -> "faces a crystal"
                else -> "runs into @${by + 1}"
              }
            }
            +" and ${if (blocked.size == 1) "stays" else "stay"} put"
          }
          +"; ${run.n - blocked.size} ${if (run.n - blocked.size == 1) "moves" else "move"}. "
        }
        if (t == total) span(classes = "text-emerald-300") { +"Every robot is on its shelter." }
        else +"$home of ${run.n} on their shelter; the farthest is ${left.max()} steps away."
      }
    }
    val prev = if (t > 0) run.states[t - 1] else now
    board {
      mazeCanvas(
        "m${run.index}", run, BOARD_PX, "move", anim(budgetMs, 0.6).coerceAtMost(SLIDE_MAX_MS),
        "R:${ints(now)},P:${ints(prev)},T:${ints(run.targets)},B:${ints(IntArray(run.n) { if (it in blocked) 1 else 0 })}," +
          "tr:[${(0 until run.n).joinToString(",") { ints(run.trail(it, t)) }}]",
      )
    }
    moveStrip(run, t)
    div(classes = "flex flex-wrap gap-x-3 gap-y-1 font-mono text-xs text-slate-400") {
      for (r in 0 until run.n) {
        span(classes = "inline-flex items-center gap-1" + if (r in blocked) " text-rose-300" else "") {
          title = "robot @${r + 1}: ${left[r]} steps from its shelter"
          robotDot(run.hues[r])
          +if (left[r] == 0) "✓" else "${left[r]}"
        }
      }
    }
    legend(targets = true, blocked = true)
    statLine {
      span { +"move "; span(classes = "text-sky-300") { +"$t" }; +" / $total" }
      span { +"lower bound ${run.bound}" }
      span { +"extra moves ${total - run.bound}" }
      span { +"on shelter "; span(classes = "text-emerald-300") { +"$home" }; +" / ${run.n}" }
    }
  }

  /** The whole command sequence, moves made so far bright and the latest one highlighted. */
  private fun FlowContent.moveStrip(run: MazeRun, t: Int) {
    if (run.moves.isEmpty()) return
    div(classes = "flex flex-wrap font-mono text-xs leading-4") {
      run.moves.forEachIndexed { j, d ->
        span(
          classes = "px-px " + when {
            j == t - 1 -> "rounded-sm bg-amber-400/30 text-amber-200"
            j < t -> "text-slate-300"
            else -> "text-slate-700"
          },
        ) { +arrow(d) }
      }
    }
  }

  private fun FlowContent.part2Done() {
    narrative {
      +"Part 2 · the fewest commands of every maze, multiplied together. The lower bound is the farthest robot's distance "
      +"to its shelter; the extra moves are spent getting robots past crystals and each other, or letting them wait against one."
    }
    resultTable(
      listOf("maze", "robots", "expansions", "rollbacks", "lower bound", "moves"),
      runs.map {
        listOf("${it.index + 1}", "${it.n}", "${it.search.expansions}", "${it.search.rollbacks}", "${it.bound}", "${it.moves.size}")
      },
      runs.joinToString(" × ") { "${it.moves.size}" } + " = $answer2",
    )
    div(classes = "flex flex-wrap gap-3") {
      answer("solvePart1()", "$answer1")
      answer("solvePart2()", "$answer2")
    }
  }

  // ---------- drawing ----------

  private fun FlowContent.board(block: DIV.() -> Unit) =
    div(classes = "flex justify-center rounded-md bg-slate-950/60 p-2", block = block)

  /**
   * [run] on a canvas about [targetPx] wide. [mode] picks what [DRAW_JS] draws: "static", "flood", "paths" or "move";
   * [data] adds that mode's fields to the script's `o` object. The animation lasts [spanMs] (0: final state at once).
   */
  private fun FlowContent.mazeCanvas(id: String, run: MazeRun, targetPx: Int, mode: String, spanMs: Long, data: String) {
    val cell = (targetPx / maxOf(run.rows, run.cols)).coerceIn(3, 26)
    div(classes = "max-w-full") {
      unsafe {
        +(
          """<canvas data-d10="$id" width="${run.cols * cell * SCALE}" height="${run.rows * cell * SCALE}" """ +
            """style="display:block;width:${run.cols * cell}px;max-width:100%;height:auto;max-height:72vh" role="img" """ +
            """aria-label="maze ${run.index + 1}"></canvas>"""
          )
      }
      script {
        unsafe {
          +"(()=>{const o={id:'$id',r:${run.rows},c:${run.cols},g:'${run.grid}',H:${run.hues},m:'$mode',ms:$spanMs,$data};"
          +DRAW_JS
          +"})();"
        }
      }
    }
  }

  private fun anim(budgetMs: Long, share: Double): Long =
    if (budgetMs >= MIN_ANIM_MS) (budgetMs * share).toLong() else 0L

  private fun ints(a: IntArray) = a.joinToString(",", "[", "]")

  private fun FlowContent.resultTable(headers: List<String>, rows: List<List<String>>, product: String) {
    table(classes = "font-mono text-xs") {
      thead {
        tr(classes = "text-slate-500") {
          headers.forEach { th(classes = "px-3 text-right") { +it } }
        }
      }
      tbody(classes = "text-slate-300") {
        for (row in rows) tr {
          row.forEachIndexed { i, v ->
            td(classes = "px-3 text-right" + if (i == row.lastIndex) " text-amber-200" else "") { +v }
          }
        }
      }
    }
    p(classes = "break-all font-mono text-xs text-slate-400") { +product }
  }

  private fun FlowContent.legend(targets: Boolean, blocked: Boolean) {
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      swatch("#334155", "crystal")
      swatch("#fbbf24", "shelter")
      span(classes = "inline-flex items-center gap-1.5") {
        span(classes = "inline-block h-2.5 w-2.5 rounded-full") { style = "background:${hsl(HUE_START)}" }
        +"robot (one color each)"
      }
      if (targets) {
        span(classes = "inline-flex items-center gap-1.5") {
          span(classes = "inline-block h-2.5 w-2.5 rounded-sm border-2") { style = "border-color:${hsl(HUE_START)}" }
          +"its shelter"
        }
      }
      if (blocked) {
        span(classes = "inline-flex items-center gap-1.5") {
          span(classes = "inline-block h-2.5 w-2.5 rounded-full border-2 border-rose-500") {}
          +"stayed put this move"
        }
      }
    }
  }

  private fun FlowContent.swatch(color: String, label: String) {
    span(classes = "inline-flex items-center gap-1.5") {
      span(classes = "inline-block h-2.5 w-2.5 rounded-sm") { style = "background:$color" }
      +label
    }
  }

  private fun FlowOrPhrasingContent.robotDot(hue: Int) {
    span(classes = "inline-block h-2 w-2 rounded-full") { style = "background:${hsl(hue)}" }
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
    const val HUE_START = 190

    fun hsl(hue: Int) = "hsl($hue,80%,62%)"

    fun arrow(d: Direction) = when (d) {
      Direction.UP -> "↑"
      Direction.DOWN -> "↓"
      Direction.LEFT -> "←"
      Direction.RIGHT -> "→"
    }

    const val BOARD_PX = 840
    const val INTRO_PX = 380
    const val SCALE = 2

    const val INTRO_HOLD_MS = 4_000L
    const val FLOOD_MS = 3_500L
    const val PATHS_MS = 4_500L
    const val RESULT_HOLD_MS = 4_500L
    const val MAZE_INTRO_MS = 6_000L
    const val GOAL_HOLD_MS = 3_500L
    const val SOLUTION_INTRO_MS = 3_000L

    /** Part 2 search playback per maze: about this long per frame, within these limits, easing in from [SEARCH_FIRST_MS]. */
    const val SEARCH_PACE_MS = 200L
    const val SEARCH_MIN_MS = 4_000L
    const val SEARCH_MAX_MS = 18_000L
    const val SEARCH_FIRST_MS = 2_500L
    const val MAZE_DONE_MS = 2_500L

    /** Part 2 playback per maze: about this long per move, within these limits, easing in from [MOVE_FIRST_MS]. */
    const val MOVE_PACE_MS = 450L
    const val MOVE_MIN_MS = 3_000L
    const val MOVE_MAX_MS = 16_000L
    const val MOVE_FIRST_MS = 1_200L
    const val MIN_TICK_MS = 120L

    /** A robot's slide from one cell to the next never takes longer than this. */
    const val SLIDE_MAX_MS = 450L

    /** Pressing Play on a break: the frame was already shown, so move on after this. */
    const val RESUME_MS = 400L

    /** Frame time when stepping by hand. */
    const val MANUAL_MS = 1_200L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 200L

    /**
     * Draws `o` on its canvas. "static": robots in place. "flood": cells take their nearest shelter's hue as the BFS
     * reaches them. "paths": each robot travels its shortest path to its shelter. "move": trails so far, robots slide
     * from `P` to `R`, blocked robots get a rose ring. HTMX runs inline scripts in swapped content.
     */
    const val DRAW_JS = """
const cv=document.querySelector('#viz canvas[data-d10="'+o.id+'"]');if(!cv)return;
const x=cv.getContext('2d'),C=o.c,N=o.r*C,s=cv.width/C;
const hc=(h,l,a)=>h<0?'rgba(148,163,184,'+(a===undefined?1:a)+')':'hsla('+h+',80%,'+(l||62)+'%,'+(a===undefined?1:a)+')';
const X=i=>(i%C)*s,Y=i=>Math.floor(i/C)*s,mid=i=>[X(i)+s/2,Y(i)+s/2];
function base(){x.fillStyle='#0b1220';x.fillRect(0,0,cv.width,cv.height);x.fillStyle='#334155';
 for(let i=0;i<N;i++)if(o.g[i]==='#')x.fillRect(X(i),Y(i),s,s);}
function shelters(){x.fillStyle='#fbbf24';for(let i=0;i<N;i++)if(o.g[i]==='S')x.fillRect(X(i)+s*.22,Y(i)+s*.22,s*.56,s*.56);}
function targets(){if(!o.T)return;x.lineWidth=Math.max(1.5,s*.14);
 o.T.forEach((t,k)=>{x.strokeStyle=hc(o.H[k]);x.strokeRect(X(t)+s*.08,Y(t)+s*.08,s*.84,s*.84);});}
function bot(p,k,ring){x.beginPath();x.arc(p[0],p[1],s*.36,0,7);x.fillStyle=hc(o.H[k]);x.fill();
 x.lineWidth=Math.max(1,s*(ring?.16:.1));x.strokeStyle=ring||'#020617';x.stroke();}
const at=(c,u)=>{const L=c.length-1;if(L<=0)return mid(c[0]);const p=Math.max(0,Math.min(L,u)),j=Math.min(L-1,Math.floor(p)),f=p-j,a=mid(c[j]),b=mid(c[j+1]);
 return [a[0]+(b[0]-a[0])*f,a[1]+(b[1]-a[1])*f];};
function line(c,u,color,w){if(c.length<2)return;x.strokeStyle=color;x.lineWidth=w;x.lineJoin='round';x.lineCap='round';x.beginPath();
 let q=mid(c[0]);x.moveTo(q[0],q[1]);for(let j=1;j<=Math.floor(u)&&j<c.length;j++){q=mid(c[j]);x.lineTo(q[0],q[1]);}
 q=at(c,u);x.lineTo(q[0],q[1]);x.stroke();}
const draw=u=>{base();
 if(o.m==='flood'){const lim=u*o.mx;for(let i=0;i<N;i++){const d=o.d[i];if(d<0||d>lim)continue;
  x.fillStyle=hc(o.SH[o.n[i]],50-28*d/Math.max(1,o.mx),.85);x.fillRect(X(i),Y(i),s,s);}}
 shelters();
 if(o.m==='paths'){targets();o.p.forEach((c,k)=>line(c,u*(c.length-1),hc(o.H[k],62,.9),Math.max(1.5,s*.3)));
  o.p.forEach((c,k)=>bot(at(c,u*(c.length-1)),k));return;}
 if(o.m==='move'){targets();o.tr.forEach((c,k)=>line(c,c.length-1,hc(o.H[k],62,.35),Math.max(1.5,s*.26)));
  const e=1-Math.pow(1-u,3);
  o.R.forEach((r,k)=>{const a=mid(o.P[k]),b=mid(r);bot([a[0]+(b[0]-a[0])*e,a[1]+(b[1]-a[1])*e],k,o.B[k]?'#f43f5e':null);});return;}
 o.R.forEach((r,k)=>bot(mid(r),k));};
if(!o.ms){draw(1);return;}
const t0=performance.now();
const tick=now=>{if(!cv.isConnected)return;const u=Math.min(1,(now-t0)/o.ms);draw(u);if(u<1)requestAnimationFrame(tick);};
requestAnimationFrame(tick);
"""
  }
}
