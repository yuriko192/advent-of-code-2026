package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day2Solver

/** Text and background classes per waypoint color, shared by the Day 2 visualizations. */
internal val DAY2_COLORS: Map<Char, Pair<String, String>> = mapOf(
  'r' to ("text-red-400" to "bg-red-400"),
  'o' to ("text-orange-400" to "bg-orange-400"),
  'y' to ("text-yellow-300" to "bg-yellow-300"),
  'g' to ("text-green-400" to "bg-green-400"),
  'b' to ("text-blue-400" to "bg-blue-400"),
  'v' to ("text-violet-400" to "bg-violet-400"),
)

/**
 * Day 2 walk-through: the robot runs the program one instruction at a time.
 *
 * The waypoint row is `roygbv` three times, with only the first two on screen, and the robot starts on its first red.
 * Each move slides the robot right to the next waypoint of the instruction's color, then slides the row left
 * until the robot is back in the first column, so every move starts from there.
 * Playback is slow at the start, fast in the middle and slow again at the end.
 *
 * Part 1 ([sortFirst] false) runs the program as given, like [Day2Solver.solvePart1].
 * Part 2 ([sortFirst] true) first sorts the program by color in the order r, v, b, g, y, o, then runs it:
 * the same total as [Day2Solver.solvePart2].
 */
class Day2WalkVisualization(solver: Day2Solver, private val sortFirst: Boolean) : Visualization {
  private sealed interface Frame {
    /** Part 2 only: the program as given, then each instruction moving to its sorted place. */
    data object Unsorted : Frame
    data object Sorted : Frame
    data object Start : Frame

    /** Runs instruction [index]. */
    data class Move(val index: Int) : Frame
    data object Done : Frame
  }

  private val instruction = solver.instruction
  private val input: String = solver.inputLines[0].trim()

  /** Part 2 sort order, as [Day2Solver.solvePart2] walks the colors. */
  private val sortOrder: String = (listOf(0) + (instruction.lastIndex downTo 1)).map { instruction[it] }.joinToString("")

  /** Input index of each program instruction; the stable sort keeps same-color instructions in input order. */
  private val sourceIndex: List<Int> =
    if (sortFirst) input.indices.sortedBy { sortOrder.indexOf(input[it]) } else input.indices.toList()
  private val program: String = sourceIndex.map { input[it] }.joinToString("")
  private val answer: Long = if (sortFirst) solver.solvePart2() else solver.solvePart1()
  private val answerName = if (sortFirst) "solvePart2()" else "solvePart1()"

  /** Per instruction: the color index the robot ends on, the distance moved, and the total after it. */
  private val colorAfter = IntArray(program.length)
  private val distance = IntArray(program.length)
  private val totalAfter = LongArray(program.length)

  init {
    var start = 0
    var total = 0L
    program.forEachIndexed { i, ch ->
      val end = instruction.indexOf(ch)
      require(end != -1) { "Character '$ch' not found in instruction '$instruction'" }
      var diff = end - start
      if (diff < 1) diff += instruction.length
      total += diff
      colorAfter[i] = end
      distance[i] = diff
      totalAfter[i] = total
      start = end
    }
  }

  private val frames: List<Frame> = buildList {
    if (sortFirst) {
      add(Frame.Unsorted)
      add(Frame.Sorted)
    }
    add(Frame.Start)
    program.indices.forEach { add(Frame.Move(it)) }
    add(Frame.Done)
  }

  override val frameCount: Int = frames.size

  private val startStep = frames.indexOf(Frame.Start)

  override val phases: List<VizPhase> = buildList {
    if (sortFirst) add(VizPhase("Sort the program", 0))
    add(VizPhase("Start on red", startStep))
    add(VizPhase("Run the program", startStep + 1))
    add(VizPhase("Done", frames.lastIndex))
  }.mapIndexed { i, phase -> phase.copy(label = "${i + 1} · ${phase.label}") }

  private val runPlayback = easeInOutSchedule(
    first = startStep + 1,
    frames = program.length,
    // With START_HOLD_MS and request round-trips, the run stays under 10 s.
    durationMs = 8_800,
    edgeDelayMs = 800,
    floorDelayMs = 3.0,
    minTickMs = 80,
  )

  override fun playback(step: Int): VizTick = when (frames[step]) {
    Frame.Unsorted -> VizTick(step + 1, UNSORTED_HOLD_MS)
    Frame.Sorted -> VizTick(step + 1, SORT_MS)
    Frame.Start -> VizTick(step + 1, START_HOLD_MS)
    else -> runPlayback.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    val last = program.lastIndex
    when (val frame = frames[step]) {
      Frame.Unsorted -> sortGrid(sorted = false) {
        +"Part 2 runs the same program sorted by color: every "
        colored('r')
        +" first, then "
        for ((i, ch) in sortOrder.drop(1).withIndex()) {
          if (i > 0) +", "
          colored(ch)
        }
        +". This is the program as given."
      }

      Frame.Sorted -> sortGrid(sorted = true) {
        +"Sorted. A repeat of the same color is a full lap, 6 away. "
        +"Each color change goes back one color in "
        code { +instruction }
        +", which is only 5 away (less when a color is missing)."
      }

      Frame.Start -> scene(pointer = 0, executed = 0, robotColor = 0, total = 0) {
        +"The robot starts on the red waypoint. The row is "
        code { +instruction }
        +" three times, and only the first two are on screen. "
        +"Each instruction sends the robot to the next waypoint of that color."
      }

      is Frame.Move -> {
        val k = frame.index
        val ch = program[k]
        val before = if (k == 0) 0L else totalAfter[k - 1]
        val d = distance[k]
        scene(
          pointer = k,
          executed = k,
          robotColor = if (k == 0) 0 else colorAfter[k - 1],
          total = before,
          move = Move(
            index = k,
            distance = d,
            totalAfter = totalAfter[k],
            budgetMs = if (playing) playback(step).delayMs else MANUAL_MS,
            stripShifts = k > 0 && windowStart(k) != windowStart(k - 1),
          ),
        ) {
          +"Instruction ${k + 1}: "
          colored(ch)
          +". The next "
          colored(ch)
          +" is $d away, so the total goes from $before to ${totalAfter[k]}."
        }
      }

      Frame.Done -> {
        scene(pointer = last, executed = program.length, robotColor = colorAfter[last], total = totalAfter[last]) {
          +"All ${program.length} instructions are done. The robot travelled ${totalAfter[last]} waypoints."
        }
        div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
          span(classes = "text-slate-400") { +"$answerName = " }
          span(classes = "text-lg font-semibold text-emerald-300") { +"$answer" }
        }
      }
    }
  }

  // ---------- part 2: sort ----------

  /**
   * The program as a grid of colored squares, [SORT_COLS] to a row. Sorted, each square flies in from its
   * input position, one color group after another.
   */
  private fun FlowContent.sortGrid(sorted: Boolean, narrative: P.() -> Unit) {
    p(classes = "text-sm text-slate-300 min-h-5", block = narrative)
    val shown = if (sorted) program else input
    val counts = input.groupingBy { it }.eachCount()
    card(
      if (sorted) "sorted program" else "program",
      sortOrder.filter { it in counts }.map { "$it×${counts.getValue(it)}" }.joinToString(" "),
    ) {
      div(classes = "overflow-x-auto") {
        div(classes = "flex flex-wrap") {
          id = SORT_GRID_ID
          style = "width:${SORT_COLS * SORT_CELL_REM}rem"
          shown.forEachIndexed { i, ch ->
            div(classes = "p-px") {
              style = "width:${SORT_CELL_REM}rem;height:${SORT_CELL_REM}rem"
              attributes["title"] = "$ch"
              if (sorted) {
                attributes["data-f"] = "${sourceIndex[i]}"
                attributes["data-g"] = "${sortOrder.indexOf(ch)}"
              }
              div(classes = "h-full w-full rounded-sm ${bgClass(ch)}") {}
            }
          }
        }
      }
    }
    if (sorted) {
      script {
        unsafe {
          +"""(()=>{
const g=document.getElementById('$SORT_GRID_ID');if(!g)return;
const cells=g.children,s=cells[0].getBoundingClientRect().width,C=$SORT_COLS,B=$SORT_MS;
for(let i=0;i<cells.length;i++){const c=cells[i],f=+c.dataset.f,dx=(f%C-i%C)*s,dy=(Math.floor(f/C)-Math.floor(i/C))*s;
c.animate([{transform:'translate('+dx+'px,'+dy+'px)'},{transform:'none'}],{duration:B*.45,delay:(+c.dataset.g)*B*.06,easing:'ease-in-out',fill:'backwards'});}
})();"""
        }
      }
    }
  }

  /** The move a frame animates; [budgetMs] is how long the frame is on screen. */
  private class Move(
    val index: Int,
    val distance: Int,
    val totalAfter: Long,
    val budgetMs: Long,
    val stripShifts: Boolean,
  )

  /**
   * The frame's starting state: instruction [pointer] marked, the first [executed] instructions dimmed,
   * the robot in the first column on color [robotColor], [total] travelled so far. A [move] is then animated.
   */
  private fun FlowContent.scene(
    pointer: Int,
    executed: Int,
    robotColor: Int,
    total: Long,
    move: Move? = null,
    narrative: P.() -> Unit,
  ) {
    div(classes = "space-y-4") {
      id = ROOT_ID
      p(classes = "text-sm text-slate-300 min-h-5", block = narrative)
      programStrip(pointer, executed)
      waypointRow(robotColor, move?.distance)
      div(classes = "flex items-baseline gap-3 rounded-lg border border-slate-800 bg-slate-950/60 px-4 py-3") {
        span(classes = "text-sm text-slate-400") { +"total distance" }
        span(classes = "font-mono text-2xl font-semibold text-slate-100") {
          attributes["data-total"] = "true"
          +"$total"
        }
        if (move != null) {
          span(classes = "font-mono text-sm text-amber-300 opacity-0") {
            attributes["data-plus"] = "true"
            +"+${move.distance}"
          }
        }
      }
    }
    if (move != null) animateMove(move)
  }

  // ---------- program ----------

  private fun windowStart(pointer: Int) = (pointer - LEAD).coerceIn(0, maxOf(0, program.length - WINDOW))

  private fun FlowContent.programStrip(pointer: Int, executed: Int) {
    val start = windowStart(pointer)
    val end = minOf(program.length, start + WINDOW)
    card("program", "instruction ${pointer + 1} / ${program.length}") {
      div(classes = "flex items-center gap-2 font-mono") {
        span(classes = "w-10 shrink-0 text-right text-[11px] text-slate-600") { +if (start > 0) "… $start" else "" }
        div(classes = "relative overflow-hidden") {
          style = "width:${WINDOW * INSTR_REM}rem"
          div(classes = "absolute top-0 text-center text-amber-300 leading-4") {
            attributes["data-ip"] = "true"
            style = "left:${(pointer - start) * INSTR_REM}rem;width:${INSTR_REM}rem"
            +"▼"
          }
          div(classes = "flex pt-4") {
            attributes["data-istrip"] = "true"
            for (i in start until end) {
              val ch = program[i]
              div(classes = "flex shrink-0 items-center justify-center py-0.5") {
                style = "width:${INSTR_REM}rem"
                span(
                  classes = "flex h-6 w-6 items-center justify-center rounded text-sm " + when {
                    i == pointer -> "${bgClass(ch)} font-bold text-slate-950"
                    i < executed -> "${textClass(ch)} opacity-30"
                    else -> textClass(ch)
                  },
                ) { +"$ch" }
              }
            }
          }
        }
        span(classes = "text-[11px] text-slate-600") { +if (end < program.length) "${program.length - end} …" else "" }
      }
    }
  }

  // ---------- waypoints ----------

  /** `roygbv` × 3 starting at [robotColor], two copies on screen; [target] is the column the robot moves to. */
  private fun FlowContent.waypointRow(robotColor: Int, target: Int?) {
    val cells = instruction.length * COPIES
    card("waypoints", "$instruction × $COPIES · 2 on screen") {
      div(classes = "overflow-x-auto") {
        div(classes = "relative overflow-hidden pt-12") {
          style = "width:${VISIBLE * CELL_REM}rem"
          div(classes = "absolute left-0 top-0 flex flex-col items-center") {
            attributes["data-bot"] = "true"
            style = "width:${CELL_REM}rem"
            span(classes = "text-2xl leading-8") { +"🤖" }
            span(classes = "text-sm leading-4 text-amber-300") { +"▼" }
          }
          div(classes = "flex w-max") {
            attributes["data-row"] = "true"
            for (j in 0 until cells) {
              val ch = instruction[(robotColor + j) % instruction.length]
              div(classes = "shrink-0 px-1") {
                style = "width:${CELL_REM}rem"
                div(classes = "flex h-10 items-center justify-center rounded-md font-mono font-semibold text-slate-950 ${bgClass(ch)}") {
                  +"$ch"
                }
              }
            }
          }
        }
        // Columns count waypoints from the robot, so the target column is the move's distance.
        div(classes = "flex pt-1 font-mono text-[10px]") {
          for (j in 0 until VISIBLE) {
            div(classes = "shrink-0 text-center " + if (j == target) "text-amber-300" else "text-slate-600") {
              style = "width:${CELL_REM}rem"
              +"$j"
            }
          }
        }
      }
    }
  }

  // ---------- animation ----------

  /**
   * Plays [move] inside the frame's time: the program pointer steps to the instruction, the robot slides to the
   * target, the total updates, then the row slides left by the distance while the robot slides back with it.
   * HTMX runs inline scripts in swapped content.
   */
  private fun FlowContent.animateMove(move: Move) {
    script {
      unsafe {
        +"""(()=>{
const root=document.getElementById('$ROOT_ID');if(!root)return;
const q=s=>root.querySelector('['+s+']');
const row=q('data-row'),bot=q('data-bot'),tot=q('data-total'),plus=q('data-plus'),ip=q('data-ip'),strip=q('data-istrip');
const B=${move.budgetMs},d=${move.distance},w=row.firstElementChild.getBoundingClientRect().width,iw=strip.firstElementChild.getBoundingClientRect().width;
const t1=B*.15,t2=B*.4,gap=B*.05,t3=B*.25,tgt=row.children[d].firstElementChild;
if(${move.index}>0){const el=${if (move.stripShifts) "strip" else "ip"};el.animate([{transform:'translateX('+(${if (move.stripShifts) "iw" else "-iw"})+'px)'},{transform:'none'}],{duration:t1,easing:'ease-out'});}
bot.animate([{transform:'none'},{transform:'translateX('+d*w+'px)'}],{delay:t1,duration:t2,easing:'ease-in-out',fill:'forwards'}).onfinish=()=>{
tot.textContent='${move.totalAfter}';
plus.animate([{opacity:0,transform:'translateY(6px)'},{opacity:1,transform:'none'}],{duration:Math.min(250,t3+gap),fill:'forwards'});
tgt.animate([{boxShadow:'0 0 0 3px #fcd34d'},{boxShadow:'0 0 0 0 transparent'}],{duration:Math.max(gap+t3,200)});
const o={delay:gap,duration:t3,easing:'ease-in-out',fill:'forwards'};
row.animate([{transform:'none'},{transform:'translateX('+(-d*w)+'px)'}],o);
bot.animate([{transform:'translateX('+d*w+'px)'},{transform:'none'}],o);
};
})();"""
      }
    }
  }

  // ---------- building blocks ----------

  private fun FlowContent.card(title: String, subtitle: String, content: DIV.() -> Unit) {
    div(classes = "rounded-lg border border-slate-800 bg-slate-950/60") {
      div(classes = "flex items-baseline justify-between gap-3 border-b border-slate-800 px-3 py-2") {
        span(classes = "font-mono text-sm text-slate-200") { +title }
        span(classes = "truncate text-xs text-slate-500") { +subtitle }
      }
      div(classes = "p-3", block = content)
    }
  }

  private fun FlowOrPhrasingContent.colored(ch: Char) {
    code(classes = "font-semibold ${textClass(ch)}") { +"$ch" }
  }

  private fun textClass(ch: Char) = DAY2_COLORS[ch]?.first ?: "text-slate-300"
  private fun bgClass(ch: Char) = DAY2_COLORS[ch]?.second ?: "bg-slate-500"

  private companion object {
    const val ROOT_ID = "d2walk"
    const val SORT_GRID_ID = "d2sort"

    /** Sort grid: [SORT_COLS] squares to a row. */
    const val SORT_COLS = 40
    const val SORT_CELL_REM = 0.875
    const val UNSORTED_HOLD_MS = 1_500L

    /** How long the sorted frame stays up; the squares land within it. */
    const val SORT_MS = 2_500L

    /** The row holds this many copies of the pattern; [VISIBLE] cells (two copies) are on screen. */
    const val COPIES = 3
    const val VISIBLE = 12
    const val CELL_REM = 3.0

    /** Program window: [WINDOW] instructions, the pointer kept [LEAD] from the left edge once it scrolls. */
    const val WINDOW = 31
    const val LEAD = 10
    const val INSTR_REM = 1.75

    const val START_HOLD_MS = 600L

    /** Animation time when stepping by hand. */
    const val MANUAL_MS = 1_800L
  }
}
