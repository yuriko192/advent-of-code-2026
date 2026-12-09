package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day2Solver

/**
 * Day 2 part 2 walk-through, drawn like the puzzle text draws part 1:
 * the repeating `roygbv` waypoint track with a `^` under each waypoint the robot lands on.
 *
 * 1. count each color in the program,
 * 2. group the program by color and walk the groups in the order r, v, b, g, y, o,
 * 3. per group: one hop to the first waypoint of that color, then (count - 1) full laps of 6.
 *
 * The group order and distances follow [Day2Solver.solvePart2].
 */
class Day2Part2Visualization(solver: Day2Solver) : Visualization {
  private sealed interface Frame {
    data object Count : Frame
    data object Order : Frame
    data class Hop(val group: Int) : Frame
    data class Laps(val group: Int) : Frame
    data object Done : Frame
  }

  /** One color group of the walk; positions count waypoints from the red start at 0. */
  private data class Group(
    val color: Char,
    val count: Int,
    val from: Long,
    val hop: Int,
    val totalAfterHop: Long,
    val totalAfterLaps: Long,
  ) {
    val firstLanding get() = from + hop
    val lastLanding get() = totalAfterLaps
    val laps get() = count - 1
  }

  private enum class Cell { PLAIN, PATH, ORIGIN, LAND }

  private val instruction = solver.instruction
  private val program: String = solver.inputLines[0].trim()
  private val counts: Map<Char, Int> = program.groupingBy { it }.eachCount()
  private val answer: Long = solver.solvePart2()

  private val groups: List<Group> = buildList {
    var currLoc = 0
    var total = 0L
    for (loc in listOf(0) + (instruction.lastIndex downTo 1)) {
      val count = counts[instruction[loc]] ?: continue
      val hop = (loc - currLoc - 1).mod(instruction.length) + 1
      val afterHop = total + hop
      val afterLaps = afterHop + (count - 1L) * instruction.length
      add(Group(instruction[loc], count, total, hop, afterHop, afterLaps))
      total = afterLaps
      currLoc = loc
    }
  }

  private val frames: List<Frame> = buildList {
    add(Frame.Count)
    add(Frame.Order)
    groups.forEachIndexed { i, g ->
      add(Frame.Hop(i))
      if (g.laps > 0) add(Frame.Laps(i))
    }
    add(Frame.Done)
  }

  override val frameCount: Int = frames.size

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · Count colors", 0),
    VizPhase("2 · Group r → v → b → g → y → o", frames.indexOf(Frame.Order)),
    VizPhase(
      "3 · Walk the groups",
      frames.indexOfFirst { it is Frame.Hop }.takeIf { it >= 0 } ?: frames.indexOf(Frame.Done),
    ),
  )

  override fun playback(step: Int): VizTick = VizTick(
    step + 1,
    when (frames[step]) {
      Frame.Count -> 2_500L
      Frame.Order -> 3_500L
      is Frame.Hop -> 1_800L
      is Frame.Laps -> 2_400L
      Frame.Done -> DEFAULT_FRAME_DELAY_MS
    },
  )

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    style { unsafe { +TRACK_CSS } }
    when (val frame = frames[step]) {
      Frame.Count -> countFrame()
      Frame.Order -> orderFrame()
      is Frame.Hop -> walkFrame(frame.group, laps = false)
      is Frame.Laps -> walkFrame(frame.group, laps = true)
      Frame.Done -> doneFrame()
    }
  }

  // ---------- phase 1: count ----------

  private fun FlowContent.countFrame() {
    codeHint("val counts = inputLines[0].trim().groupingBy { it }.eachCount()")
    p(classes = "text-sm text-slate-300") {
      +"The program has ${program.length} color letters. Part 2 only needs how many of each color there are."
    }
    div(classes = "grid gap-4 md:grid-cols-2") {
      card("program", "${program.length} letters") {
        div(classes = "max-h-[22rem] overflow-y-auto break-all font-mono text-xs leading-5") {
          for (ch in program) span(classes = textClass(ch)) { +"$ch" }
        }
      }
      card("counts", "${counts.size} colors") {
        val max = counts.values.maxOrNull() ?: 1
        div(classes = "space-y-2 font-mono text-sm") {
          for (ch in instruction) {
            val n = counts[ch] ?: 0
            div(classes = "flex items-center gap-3") {
              span(classes = "w-4 ${textClass(ch)}") { +"$ch" }
              div(classes = "h-3 flex-1 rounded bg-slate-800") {
                div(classes = "h-3 rounded ${bgClass(ch)}") { style = "width:${n * 100 / max}%" }
              }
              span(classes = "w-12 text-right text-slate-200") { +"$n" }
            }
          }
        }
      }
    }
  }

  // ---------- phase 2: order ----------

  private fun FlowContent.orderFrame() {
    codeHint("for (loc in listOf(0) + (instruction.lastIndex downTo 1))   // r, v, b, g, y, o")
    p(classes = "text-sm text-slate-300") {
      +"Group the program by color. Start on red, so do every "
      colored('r')
      +" first: each one is a full lap, distance 6. Then step back one color at a time. "
      +"From red the next "
      colored('v')
      +" is only 5 away, from violet the next "
      colored('b')
      +" is 5 away, and so on. Every repeat of a color costs 6."
      val missing = instruction.filter { it !in counts }
      if (missing.isNotEmpty()) {
        +" The program has no "
        missing.forEachIndexed { i, ch ->
          if (i > 0) +", "
          colored(ch)
        }
        +", so the walk skips past it and that hop is shorter."
      }
    }
    // One waypoint of each color in walk order: r at 6, then v, b, g, y, o each 5 further.
    val demo = groups.runningFold(0L) { at, g -> at + g.hop }.drop(1)
    track(
      pieces = listOf(0L..(demo.lastOrNull() ?: 6L) + 2),
      cellOf = { pos ->
        when (pos) {
          0L -> Cell.ORIGIN
          in demo -> Cell.LAND
          else -> Cell.PLAIN
        }
      },
      delayOf = { pos -> demo.indexOf(pos).coerceAtLeast(0) * LAP_MS * 2 },
      stepOf = { pos -> demo.indexOf(pos).takeIf { it >= 0 }?.let { groups[it].hop.toLong() } },
    )
    groupBar(current = null, finished = 0)
  }

  // ---------- phase 3: walk ----------

  private fun FlowContent.walkFrame(index: Int, laps: Boolean) {
    val g = groups[index]
    if (!laps) {
      codeHint("val diff = (loc - currLoc - 1).mod(instruction.length) + 1")
      p(classes = "text-sm text-slate-300") {
        +"Hop to the next "
        colored(g.color)
        +" waypoint: distance ${g.hop}. "
        +if (g.laps > 0) "Then ${g.laps} more " else "It is the only "
        colored(g.color)
        +if (g.laps > 0) " to go." else " in the program."
      }
      val start = (g.from - 1).coerceAtLeast(0)
      track(
        pieces = listOf(start..g.firstLanding + 3),
        cellOf = { pos ->
          when {
            pos == g.from -> Cell.ORIGIN
            pos == g.firstLanding -> Cell.LAND
            pos > g.from && pos < g.firstLanding -> Cell.PATH
            else -> Cell.PLAIN
          }
        },
        delayOf = { pos -> (pos - g.from - 1) * STEP_MS },
        stepOf = { pos -> if (pos > g.from && pos <= g.firstLanding) pos - g.from else null },
      )
    } else {
      codeHint("total += diff + (count - 1L) * instruction.length")
      p(classes = "text-sm text-slate-300") {
        +"The robot is on a "
        colored(g.color)
        +". Every other "
        colored(g.color)
        +" is exactly one lap away, so the remaining ${g.laps} cost ${g.laps} × 6 = ${g.laps * 6L}."
      }
      val first = g.firstLanding
      val last = g.lastLanding
      // Long runs show the first SHOWN_LAPS laps and the last 2, with the rest folded into the gap.
      val hiddenLaps = g.laps - SHOWN_LAPS - 2
      val pieces = if (hiddenLaps <= 0) {
        listOf((first - 1).coerceAtLeast(0)..last + 2)
      } else {
        listOf((first - 1).coerceAtLeast(0)..first + SHOWN_LAPS * 6L + 2, last - 8..last + 2)
      }
      track(
        pieces = pieces,
        cellOf = { pos ->
          when {
            pos == first -> Cell.ORIGIN
            pos > first && pos <= last && (pos - first) % 6 == 0L -> Cell.LAND
            else -> Cell.PLAIN
          }
        },
        delayOf = { pos -> minOf((pos - first) / 6, SHOWN_LAPS + 1L) * LAP_MS },
        stepOf = { pos -> if (pos > first && pos <= last && (pos - first) % 6 == 0L) (pos - first) / 6 else null },
        gapLabel = { _, _ -> "… $hiddenLaps more laps …" },
      )
    }
    walkSummary(current = index, laps = laps)
  }

  private fun FlowContent.doneFrame() {
    p(classes = "text-sm text-slate-300") {
      +"Every group is walked. The robot made ${program.length} moves in ${groups.size} color groups."
    }
    walkSummary(current = null, laps = false)
    div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
      span(classes = "text-slate-400") { +"solvePart2() = " }
      span(classes = "text-lg font-semibold text-emerald-300") { +"$answer" }
    }
  }

  /** The grouped program bar plus the puzzle-style running log. */
  private fun FlowContent.walkSummary(current: Int?, laps: Boolean) {
    val finished = when {
      current == null -> groups.size
      laps || groups[current].laps == 0 -> current + 1
      else -> current
    }
    groupBar(current = current, finished = finished)
    card("log", "distance per move") {
      div(classes = "space-y-1 font-mono text-sm") {
        val shown = if (current == null) groups.indices else 0..current
        for (i in shown) {
          val g = groups[i]
          val isCurrent = i == current
          logLine(active = isCurrent && !laps) {
            +"Hop to the next "
            colored(g.color)
            +": distance ${g.hop}. "
            span(classes = "text-slate-400") { +"Total ${g.totalAfterHop}." }
          }
          if (g.laps > 0 && (!isCurrent || laps)) {
            logLine(active = isCurrent) {
              +"Repeat "
              colored(g.color)
              +" ${g.laps} times: ${g.laps} × 6 = ${g.laps * 6L}. "
              span(classes = "text-slate-400") { +"Total ${g.totalAfterLaps}." }
            }
          }
        }
      }
    }
  }

  private fun FlowContent.groupBar(current: Int?, finished: Int) {
    card("grouped program", groups.joinToString(" ") { "${it.color}×${it.count}" }) {
      div(classes = "flex h-6 gap-0.5 overflow-hidden rounded") {
        groups.forEachIndexed { i, g ->
          val state = when {
            i == current -> "ring-2 ring-inset ring-amber-300"
            i < finished -> ""
            else -> "opacity-30"
          }
          div(classes = "flex items-center justify-center font-mono text-xs text-slate-950 ${bgClass(g.color)} $state") {
            style = "flex-grow:${g.count}"
            +"${g.color}"
          }
        }
      }
    }
  }

  // ---------- building blocks ----------

  /**
   * The waypoint track as the puzzle draws it: the `roygbv` pattern, a `^` under the landing waypoints,
   * and a small step count underneath. [pieces] are position ranges; a gap is drawn between them.
   */
  private fun FlowContent.track(
    pieces: List<LongRange>,
    cellOf: (Long) -> Cell,
    delayOf: (Long) -> Long = { 0 },
    stepOf: (Long) -> Long? = { null },
    gapLabel: (LongRange, LongRange) -> String = { _, _ -> "…" },
  ) {
    div(classes = "overflow-x-auto rounded-lg border border-slate-800 bg-slate-950/60 px-3 py-3") {
      div(classes = "flex w-max items-start font-mono") {
        pieces.forEachIndexed { pieceIndex, piece ->
          if (pieceIndex > 0) {
            div(classes = "self-center px-3 text-xs text-slate-500") { +gapLabel(pieces[pieceIndex - 1], piece) }
          }
          for (pos in piece) {
            val ch = instruction[(pos % instruction.length).toInt()]
            val cell = cellOf(pos)
            val delay = "animation-delay:${delayOf(pos).coerceAtLeast(0)}ms"
            div(classes = "flex w-[1.6rem] flex-col items-center") {
              attributes["title"] = "waypoint $pos"
              span(
                classes = "rounded px-0.5 text-xl leading-7 " + when (cell) {
                  Cell.PLAIN -> "${textClass(ch)} opacity-40"
                  Cell.PATH -> "${textClass(ch)} d2-path"
                  Cell.ORIGIN -> "${textClass(ch)} bg-slate-700/60"
                  Cell.LAND -> "${textClass(ch)} font-bold d2-land-letter"
                },
              ) {
                if (cell == Cell.PATH || cell == Cell.LAND) style = delay
                +"$ch"
              }
              span(
                classes = "text-xl leading-6 " + when (cell) {
                  Cell.ORIGIN -> "text-slate-500"
                  Cell.LAND -> "text-amber-300 d2-land"
                  else -> "invisible"
                },
              ) {
                if (cell == Cell.LAND) style = delay
                +"^"
              }
              val step = stepOf(pos)
              span(classes = "h-4 text-[10px] text-slate-500" + if (step != null) " d2-land" else "") {
                if (step != null) {
                  style = delay
                  +"$step"
                }
              }
            }
          }
        }
      }
    }
  }

  private fun FlowContent.logLine(active: Boolean, content: DIV.() -> Unit) {
    div(
      classes = "rounded px-2 py-0.5 " +
        if (active) "bg-amber-400/15 text-amber-100 ring-1 ring-inset ring-amber-400/40" else "text-slate-300",
      block = content,
    )
  }

  private fun FlowContent.card(title: String, subtitle: String, content: DIV.() -> Unit) {
    div(classes = "rounded-lg border border-slate-800 bg-slate-950/60") {
      div(classes = "flex items-baseline justify-between gap-3 border-b border-slate-800 px-3 py-2") {
        span(classes = "font-mono text-sm text-slate-200") { +title }
        span(classes = "truncate text-xs text-slate-500") { +subtitle }
      }
      div(classes = "p-3", block = content)
    }
  }

  private fun FlowContent.codeHint(code: String) {
    pre(classes = "rounded bg-slate-950 px-3 py-2 text-xs text-sky-300 overflow-x-auto") { +code }
  }

  private fun FlowOrPhrasingContent.colored(ch: Char) {
    code(classes = "font-semibold ${textClass(ch)}") { +"$ch" }
  }

  private fun textClass(ch: Char) = DAY2_COLORS[ch]?.first ?: "text-slate-300"
  private fun bgClass(ch: Char) = DAY2_COLORS[ch]?.second ?: "bg-slate-500"

  private companion object {
    const val STEP_MS = 160L
    const val LAP_MS = 260L
    const val SHOWN_LAPS = 3


    /** Path letters light up one step at a time; landing carets pop in after them. */
    const val TRACK_CSS = """
@keyframes d2-path { from { opacity: .4; background-color: transparent; } to { opacity: 1; background-color: rgba(251,191,36,.15); } }
@keyframes d2-pop { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: none; } }
@keyframes d2-glow { from { opacity: .4; } to { opacity: 1; background-color: rgba(251,191,36,.25); } }
.d2-path { animation: d2-path .15s ease both; }
.d2-land { animation: d2-pop .25s ease both; }
.d2-land-letter { animation: d2-glow .25s ease both; }
"""
  }
}
