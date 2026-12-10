package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day10Solver
import org.example.solver.Day10Solver.Direction
import org.example.solver.Day10Solver.Maze
import org.example.solver.Day10Solver.MoveOutcome
import org.example.solver.Day10Solver.Part2SearchObserver
import org.example.solver.Day10Solver.Position
import java.util.IdentityHashMap

/**
 * How [Day10Visualization] shows part 2 being solved for one maze: the A* search of [Day10Solver.solvePart2Moves],
 * one expansion per frame, recorded through [Part2SearchObserver] so it is the solver's own search.
 *
 * Each expansion takes the queued state with the least estimate and tries all four moves. When that state is not a
 * child of the state expanded just before, the search has rolled back: it drops the end of the line it was following
 * and resumes from an earlier, more promising state. Those dropped moves are shown struck out.
 *
 * A long search is sampled: its first expansions are all shown, the rest evenly spaced, and the goal always.
 */
internal class Day10Search(
  private val solver: Day10Solver,
  private val maze: Maze,
  private val index: Int,
  private val mazeCount: Int,
  /** Each robot's shelter cell, robots in assignment order (the order of [Maze.robots]). */
  private val targets: IntArray,
  private val hues: List<Int>,
) {
  /** Growable int array. */
  private class IntBuf {
    var data = IntArray(64)
    var size = 0
    fun add(v: Int) {
      if (size == data.size) data = data.copyOf(size * 2)
      data[size++] = v
    }
    operator fun get(i: Int) = data[i]
  }

  /**
   * The search of one maze. A push is a state entering the queue; push 0 is the start. An expansion is a push
   * leaving the queue (stale entries the solver skips are not expansions).
   */
  private class SearchLog : Part2SearchObserver {
    val pushParent = IntBuf().apply { add(-1) }
    val pushDir = IntBuf().apply { add(-1) }
    val expPush = IntBuf()
    val expG = IntBuf()
    val expF = IntBuf()
    val expOpen = IntBuf()

    /** Pushes made before each expansion. */
    val expPushes = IntBuf()

    /** Per expansion, per direction (in [Direction] order): the outcome's ordinal, or -1 if not tried. */
    val tries = IntBuf()

    /** The solver hands over the same array it queued, so identity finds the push an expansion came from. */
    private var pushOf: IdentityHashMap<IntArray, Int>? = IdentityHashMap()
    private var current = -1

    override fun expand(state: IntArray, g: Int, f: Int, open: Int) {
      current = pushOf!![state] ?: 0
      expPush.add(current)
      expG.add(g)
      expF.add(f)
      expOpen.add(open)
      expPushes.add(pushParent.size)
      repeat(DIRS) { tries.add(-1) }
    }

    override fun tryMove(direction: Direction, state: IntArray, outcome: MoveOutcome) {
      tries.data[tries.size - DIRS + direction.ordinal] = outcome.ordinal
      if (outcome == MoveOutcome.QUEUED) {
        pushOf!![state] = pushParent.size
        pushParent.add(current)
        pushDir.add(direction.ordinal)
      }
    }

    fun done() {
      pushOf = null
    }

    val expansions get() = expPush.size
    val pushes get() = pushParent.size

    /** Pushes from the start to [push], start first. */
    fun chain(push: Int): IntArray {
      val out = ArrayList<Int>()
      var p = push
      while (p >= 0) {
        out += p
        p = pushParent[p]
      }
      return out.asReversed().toIntArray()
    }
  }

  private val rows = maze.rows
  private val cols = maze.cols
  private val n = maze.robots.size
  private val grid: String = buildString { for (row in maze.map) for (t in row) append(t.symbol) }

  private val log = SearchLog()

  /** The solver's shortest command sequence. */
  val moves: List<Direction> = solver.solvePart2Moves(maze, log).also { log.done() }

  init {
    check(log.expansions > 0 || moves.isEmpty()) { "Maze ${index + 1}: the search reported no expansion" }
  }

  val expansions get() = log.expansions
  val pushes get() = log.pushes

  private fun isRollback(e: Int) = e > 0 && log.pushParent[log.expPush[e]] != log.expPush[e - 1]

  /** Expansions whose state is not a child of the one expanded just before. */
  val rollbacks: Int = (1 until log.expansions).count(::isRollback)

  /** Expansions shown as frames: all of a short search; else the first ones, then evenly spaced, then the goal. */
  private val shown: IntArray = run {
    val total = log.expansions
    if (total <= MAX_FRAMES) return@run IntArray(total) { it }
    val head = MAX_FRAMES / 2
    val tail = MAX_FRAMES - head
    val picks = sortedSetOf<Int>()
    for (e in 0 until head) picks += e
    for (k in 1..tail) picks += head + ((total - 1 - head).toLong() * k / tail).toInt()
    picks.toIntArray()
  }

  /** Frames this search takes; the last one is the goal. */
  val frames: Int get() = shown.size

  /** The first frame showing a rollback, or null. */
  val firstRollbackFrame: Int? = shown.indexOfFirst(::isRollback).takeIf { it >= 0 }

  private fun idx(p: Position) = p.row * cols + p.col

  /** Robot cells after each move along [dirs], from the start. */
  private fun statesAlong(dirs: List<Direction>): List<IntArray> {
    var cur = maze.robots
    val out = ArrayList<IntArray>(dirs.size + 1)
    out += cur.map(::idx).toIntArray()
    for (d in dirs) {
      cur = solver.stepRobots(maze, cur, d)
      out += cur.map(::idx).toIntArray()
    }
    return out
  }

  private fun dirsOf(chain: IntArray): List<Direction> = chain.drop(1).map { Direction.entries[log.pushDir[it]] }

  /** Frame [i] of this search. */
  fun FlowContent.frame(i: Int) {
    val e = shown[i]
    val push = log.expPush[e]
    val chain = log.chain(push)
    val dirs = dirsOf(chain)
    val g = log.expG[e]
    val f = log.expF[e]
    val isGoal = e == log.expansions - 1 && moves.isNotEmpty()

    // The line expanded just before, and how much of it this expansion keeps.
    val prevChain = if (e > 0) log.chain(log.expPush[e - 1]) else IntArray(0)
    var common = 0
    while (common < prevChain.size && common < chain.size && prevChain[common] == chain[common]) common++
    // Both lines start at push 0, so for e > 0 they share at least the start: common >= 1.
    if (e == 0) common = 1
    val rollback = isRollback(e)
    val dropped = if (e > 0) prevChain.size - common else 0
    val prevDirs = dirsOf(prevChain)

    val states = statesAlong(dirs)
    val now = states.last()
    val skipped = if (i > 0) e - shown[i - 1] - 1 else 0

    narrative {
      if (e == 0) {
        +"Part 2 · maze ${index + 1} of $mazeCount. Every command moves all $n robots one cell the same way. A robot "
        +"facing a crystal stays put, and so does a robot facing a robot that stays put: robots never share a cell. "
        +"Each robot must end on the shelter part 1 gave it (outlined in its color). First, finding the fewest commands: "
        +"A* over joint states (all $n positions at once), each scored f = g + h, with g the moves made so far and h the "
        +"farthest robot's distance to its shelter, which never overestimates. Each expansion takes the queued state "
        +"with the least f (ties: least total distance, then fewest moves), tries all four moves, and queues every "
        +"resulting state reached in fewer moves than before."
      } else {
        +"Search · expansion ${e + 1}. "
        if (rollback) {
          span(classes = "text-rose-300") {
            +"Rollback: the best queued state is on another line. A* drops the last $dropped "
            +"${if (dropped == 1) "move" else "moves"} of the line it was on (struck out below), "
          }
          val taken = chain.size - common
          +"back to the state after ${common - 1} ${if (common - 1 == 1) "move" else "moves"}, and is $taken "
          +"${if (taken == 1) "move" else "moves"} past it on the new line. "
        } else {
          +"The best queued state is one move further along the same line (${arrow(dirs.last())}). "
        }
        if (isGoal) {
          span(classes = "font-semibold text-emerald-300") {
            +"Every robot is on its shelter: the search stops at ${dirs.size} moves, the fewest possible, since no queued "
            +"state can do better. Next, the solution played out move by move."
          }
        }
      }
      if (skipped > 0) span(classes = "text-slate-500") { +" ($skipped expansions skipped since the last frame.)" }
    }

    board {
      val abandoned = if (rollback) {
        val prevStates = statesAlong(prevDirs)
        // Each robot's cells from where the lines part to where the dropped line ended.
        (0 until n).joinToString(",", "[", "]") { r -> ints(trail(prevStates.subList(common - 1, prevStates.size), r)) }
      } else "[]"
      mazeCanvas("R:${ints(now)},T:${ints(targets)},tr:[${(0 until n).joinToString(",") { r -> ints(trail(states, r)) }}],ab:$abandoned")
    }

    // The line this state is on; the dropped end of the previous line, struck out.
    div(classes = "space-y-1 font-mono text-xs leading-4") {
      div(classes = "flex flex-wrap") {
        span(classes = "mr-2 text-slate-500") { +"line" }
        if (dirs.isEmpty()) span(classes = "text-slate-600") { +"(start)" }
        dirs.forEachIndexed { j, d ->
          // The first common - 1 moves are shared with the previous line; the rest are new.
          val fresh = e > 0 && j >= common - 1
          span(classes = "px-px " + if (fresh) "rounded-sm bg-amber-400/30 text-amber-200" else "text-slate-300") { +arrow(d) }
        }
      }
      if (rollback && dropped > 0) {
        div(classes = "flex flex-wrap") {
          span(classes = "mr-2 text-slate-500") { +"dropped" }
          for (d in prevDirs.drop(common - 1)) span(classes = "px-px text-rose-400 line-through") { +arrow(d) }
        }
      }
    }

    // The four moves tried from this state.
    if (!isGoal) {
      div(classes = "flex flex-wrap gap-2") {
        for (d in Direction.entries) {
          val outcome = log.tries[e * DIRS + d.ordinal].let { if (it < 0) null else MoveOutcome.entries[it] }
          val (tone, label) = when (outcome) {
            MoveOutcome.QUEUED -> "border-emerald-700/70 bg-emerald-950/40 text-emerald-200" to "queued"
            MoveOutcome.NOT_SHORTER -> "border-slate-700 bg-slate-900 text-slate-500" to "already reached"
            MoveOutcome.DEAD_END -> "border-rose-700/70 bg-rose-950/40 text-rose-200" to "dead end"
            null -> "border-slate-800 text-slate-600" to "not tried"
          }
          div(classes = "rounded-md border px-2 py-1 font-mono text-xs $tone") {
            title = when (outcome) {
              MoveOutcome.QUEUED -> "reached in ${g + 1} moves, fewer than before"
              MoveOutcome.NOT_SHORTER -> "this state was already reached in ${g + 1} moves or fewer (or no robot moves)"
              MoveOutcome.DEAD_END -> "some robot can no longer reach its shelter"
              null -> "the search stopped before trying this move"
            }
            +"${arrow(d)} $label"
          }
        }
      }
    }

    legend()
    statLine {
      span { +"expansion "; span(classes = "text-sky-300") { +"${e + 1}" }; +" / ${log.expansions}" }
      span { +"g "; span(classes = "text-sky-300") { +"$g" }; +" · h ${f - g} · f "; span(classes = "text-amber-300") { +"$f" } }
      span { +"queued now ${log.expOpen[e]}" }
      span { +"states queued so far ${log.expPushes[e]}" }
      span { +"rollbacks in all "; span(classes = "text-rose-300") { +"$rollbacks" } }
    }
  }

  private fun trail(states: List<IntArray>, r: Int): IntArray {
    val out = ArrayList<Int>()
    for (st in states) if (out.isEmpty() || out.last() != st[r]) out += st[r]
    return out.toIntArray()
  }

  // ---------- drawing ----------

  private fun FlowContent.board(block: DIV.() -> Unit) =
    div(classes = "flex justify-center rounded-md bg-slate-950/60 p-2", block = block)

  private fun FlowContent.mazeCanvas(data: String) {
    val cell = (BOARD_PX / maxOf(rows, cols)).coerceIn(3, 26)
    div(classes = "max-w-full") {
      unsafe {
        +(
          """<canvas data-d10s width="${cols * cell * SCALE}" height="${rows * cell * SCALE}" """ +
            """style="display:block;width:${cols * cell}px;max-width:100%;height:auto;max-height:72vh" role="img" """ +
            """aria-label="maze ${index + 1}, search state"></canvas>"""
          )
      }
      script {
        unsafe {
          +"(()=>{const o={r:$rows,c:$cols,g:'$grid',H:$hues,$data};"
          +DRAW_JS
          +"})();"
        }
      }
    }
  }

  private fun ints(a: IntArray) = a.joinToString(",", "[", "]")

  private fun FlowContent.legend() {
    val hue = hues.firstOrNull() ?: 0
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      swatch("#334155", "crystal")
      swatch("#fbbf24", "shelter")
      span(classes = "inline-flex items-center gap-1.5") {
        span(classes = "inline-block h-2.5 w-2.5 rounded-full") { style = "background:hsl($hue,80%,62%)" }
        +"robot, with the line that led here"
      }
      span(classes = "inline-flex items-center gap-1.5") {
        span(classes = "inline-block h-2.5 w-2.5 rounded-sm border-2") { style = "border-color:hsl($hue,80%,62%)" }
        +"its shelter"
      }
      span(classes = "inline-flex items-center gap-1.5") {
        span(classes = "inline-block h-0.5 w-6 border-t-2 border-dashed border-rose-400") {}
        +"dropped by a rollback"
      }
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

  private companion object {
    const val DIRS = 4

    fun arrow(d: Direction) = when (d) {
      Direction.UP -> "↑"
      Direction.DOWN -> "↓"
      Direction.LEFT -> "←"
      Direction.RIGHT -> "→"
    }

    /** Frames per maze; a longer search is sampled. */
    const val MAX_FRAMES = 240

    const val BOARD_PX = 840
    const val SCALE = 2

    /**
     * Draws `o`: maze, shelters, each robot's shelter outlined in its color, the dropped line's trails dashed in rose,
     * the current line's trails, then the robots.
     */
    const val DRAW_JS = """
const cv=document.querySelector('#viz canvas[data-d10s]');if(!cv)return;
const x=cv.getContext('2d'),C=o.c,N=o.r*C,s=cv.width/C;
const hc=(h,a)=>'hsla('+h+',80%,62%,'+(a===undefined?1:a)+')';
const X=i=>(i%C)*s,Y=i=>Math.floor(i/C)*s,mid=i=>[X(i)+s/2,Y(i)+s/2];
x.fillStyle='#0b1220';x.fillRect(0,0,cv.width,cv.height);x.fillStyle='#334155';
for(let i=0;i<N;i++)if(o.g[i]==='#')x.fillRect(X(i),Y(i),s,s);
x.fillStyle='#fbbf24';for(let i=0;i<N;i++)if(o.g[i]==='S')x.fillRect(X(i)+s*.22,Y(i)+s*.22,s*.56,s*.56);
x.lineWidth=Math.max(1.5,s*.14);o.T.forEach((t,k)=>{x.strokeStyle=hc(o.H[k]);x.strokeRect(X(t)+s*.08,Y(t)+s*.08,s*.84,s*.84);});
x.lineJoin='round';x.lineCap='round';
const line=(c,color,w,dash)=>{if(c.length<2)return;x.setLineDash(dash||[]);x.strokeStyle=color;x.lineWidth=w;x.beginPath();
 c.forEach((p,j)=>{const q=mid(p);if(j)x.lineTo(q[0],q[1]);else x.moveTo(q[0],q[1]);});x.stroke();x.setLineDash([]);};
o.ab.forEach(c=>line(c,'rgba(251,113,133,.85)',Math.max(1.5,s*.2),[s*.35,s*.3]));
o.tr.forEach((c,k)=>line(c,hc(o.H[k],.4),Math.max(1.5,s*.26)));
o.R.forEach((r,k)=>{const q=mid(r);x.beginPath();x.arc(q[0],q[1],s*.36,0,7);x.fillStyle=hc(o.H[k]);x.fill();
 x.lineWidth=Math.max(1,s*.1);x.strokeStyle='#020617';x.stroke();});
"""
  }
}
