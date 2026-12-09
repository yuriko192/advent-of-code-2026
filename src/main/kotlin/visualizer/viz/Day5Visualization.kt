package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day5Solver
import org.example.solver.Day5Solver.Instruction

/**
 * Day 5 walk-through of one [part]. The input is one line of instructions (buttons); every run starts from the value 0.
 *
 * Part 1: every sequence of three button presses (x, y, z) is applied to 0, exactly like [Day5Solver.solvePart1].
 * A frame shows the three presses as boxes, revealed one after another, then whether the result is new.
 * Below them is the list of distinct values reached so far.
 *
 * Part 2: a depth-first search from 0 with backtracking. It reaches the same set as [Day5Solver.solvePart2]'s stack,
 * in a different order. One frame per button tried: the path from 0 is a row of boxes (button and the value it gave);
 * a new result extends the path, a result already in the set or over 9999 fades and the next button is tried, and a
 * value with every button tried leaves the path. Below them is the set, newest values first.
 *
 * Frames animate within the time they are on screen; frames too short for that show their final state.
 * Playback pauses on part 2's first duplicate result and on its first result over 9999.
 */
class Day5Visualization(private val solver: Day5Solver, private val part: Int) : Visualization {
  private val instructions: Array<Instruction> =
    solver.inputLines.firstOrNull { it.isNotBlank() }?.let { solver.parseInstructions(it) } ?: emptyArray()
  private val n = instructions.size

  init {
    require(n > 0) { "Day 5 visualization needs at least one instruction" }
    require(part == 1 || part == 2) { "part must be 1 or 2" }
  }

  private val answer1 by lazy { solver.solvePart1() }
  private val answer2 by lazy { solver.solvePart2() }

  private fun walk(start: Long, vararg path: Int): Long = path.fold(start) { v, i -> solver.apply(v, instructions[i]) }

  // ---------- part 1: every (x, y, z) ----------

  private val seqCount = n * n * n
  private val results = LongArray(seqCount) { s -> walk(0L, s / (n * n), s / n % n, s % n) }

  /** The first sequence that gave each sequence's result. */
  private val firstSeq = IntArray(seqCount)
  private val distinctBy = IntArray(seqCount)
  private val sum1By = LongArray(seqCount)

  /** Distinct results in the order they were first reached, and each sequence's result's index in it. */
  private val distinctOrder: LongArray
  private val distinctPos = IntArray(seqCount)

  init {
    val first = HashMap<Long, Int>()
    val pos = HashMap<Long, Int>()
    val order = ArrayList<Long>()
    var sum = 0L
    for (s in 0 until seqCount) {
      val f = first.getOrPut(results[s]) { s }
      firstSeq[s] = f
      if (f == s) {
        pos[results[s]] = order.size
        order += results[s]
        sum += results[s]
      }
      distinctPos[s] = pos.getValue(results[s])
      distinctBy[s] = order.size
      sum1By[s] = sum
    }
    distinctOrder = order.toLongArray()
  }

  private fun xyz(s: Int) = Triple(s / (n * n), s / n % n, s % n)

  // ---------- part 2: depth-first search with backtracking, up to LIMIT ----------

  /*
   * The path runs from 0 through each value added. At the value on the end of the path, buttons are tried in order:
   * a new result is added to the set and extends the path; a result already in the set, or over LIMIT, is skipped
   * and the next button is tried. Once every button is tried, the value leaves the path (backtrack) and its parent
   * tries its next button. This reaches the same set as the solver's stack, in a different order.
   *
   * One frame per try or backtrack, in flat arrays: its kind, the value on the end of the path, and for a try
   * the button and its result.
   */
  private val p2Kind: ByteArray
  private val p2Node: IntArray
  private val p2Button: ByteArray
  private val p2Result: LongArray

  /** Set size and sum after each frame. */
  private val discoveredBy: IntArray
  private val sum2By: LongArray

  /** Per value: the value and button it was first reached from (-1 for 0). */
  private val parentValue = IntArray(LIMIT + 1) { -1 }
  private val parentButton = ByteArray(LIMIT + 1)

  /** Values in the order they were added to the set. */
  private val pushOrder: IntArray

  /** First frame whose result is over [LIMIT], or -1. */
  private val firstPrune: Int

  init {
    // Every value tries each button once and backtracks once.
    val cap = (n + 1) * (LIMIT + 1)
    val kind = ByteArray(cap)
    val node = IntArray(cap)
    val button = ByteArray(cap)
    val result = LongArray(cap)
    val counts = IntArray(cap)
    val sums = LongArray(cap)
    val seen = BooleanArray(LIMIT + 1)
    val order = ArrayList<Int>()
    val pathValue = IntArray(LIMIT + 2)
    val pathNext = IntArray(LIMIT + 2)
    var top = 0
    var f = 0
    var sum = 0L
    var prune = -1
    seen[0] = true
    order += 0
    while (top >= 0) {
      val v = pathValue[top]
      val b = pathNext[top]
      node[f] = v
      if (b == n) {
        kind[f] = BACK
        top--
      } else {
        pathNext[top]++
        val r = solver.apply(v.toLong(), instructions[b])
        button[f] = b.toByte()
        result[f] = r
        kind[f] = when {
          r > LIMIT -> OVER.also { if (prune < 0) prune = f }
          seen[r.toInt()] -> SEEN
          else -> NEW
        }
        if (kind[f] == NEW) {
          val rv = r.toInt()
          seen[rv] = true
          order += rv
          sum += rv
          parentValue[rv] = v
          parentButton[rv] = b.toByte()
          top++
          pathValue[top] = rv
          pathNext[top] = 0
        }
      }
      counts[f] = order.size
      sums[f] = sum
      f++
    }
    p2Kind = kind.copyOf(f)
    p2Node = node.copyOf(f)
    p2Button = button.copyOf(f)
    p2Result = result.copyOf(f)
    discoveredBy = counts.copyOf(f)
    sum2By = sums.copyOf(f)
    pushOrder = order.toIntArray()
    firstPrune = prune
  }

  private val p2Count = p2Kind.size

  /** Values on the path from 0 to [v]. */
  private fun pathTo(v: Int): List<Int> = generateSequence(v) { parentValue[it].takeIf { p -> p >= 0 } }.toList().asReversed()

  // ---------- frames ----------

  // Part 1: intro, one frame per sequence, result. Part 2: intro, the search's start, one frame per try or backtrack, result.
  private val part1Start = 1
  private val part1Result = part1Start + seqCount
  private val part2Intro = 1
  private val part2Start = part2Intro + 1
  private val part2Result = part2Start + p2Count

  override val frameCount: Int = if (part == 1) part1Result + 1 else part2Result + 1

  override val phases: List<VizPhase> = if (part == 1) {
    listOf(
      VizPhase("1 · Buttons", 0),
      VizPhase("2 · Every 3 presses", part1Start),
      VizPhase("3 · Result", part1Result),
    )
  } else {
    listOf(
      VizPhase("1 · Buttons", 0),
      VizPhase("2 · Search with backtracking", part2Intro),
      VizPhase("3 · Result", part2Result),
    )
  }

  override val breaks: List<VizBreak> = if (part == 1) emptyList() else buildList {
    val firstDup = p2Kind.indexOfFirst { it == SEEN }
    if (firstDup >= 0) {
      add(VizBreak(part2Start + firstDup, "First duplicate: ${p2Result[firstDup]} is already in the set, highlighted where it was first seen"))
    }
    if (firstPrune >= 0) add(VizBreak(part2Start + firstPrune, "First result over $LIMIT, skipped"))
  }.sortedBy { it.step }

  private val playbackTicks = if (part == 1) {
    rampSchedule(part1Start, seqCount, PART_MS, PLAY1_FIRST_MS, 2, 70)
  } else {
    rampSchedule(part2Start, p2Count, PART_MS, PLAY2_FIRST_MS, 4, 70)
  }

  override fun playback(step: Int): VizTick = when {
    step == 0 || (part == 2 && step == part2Intro) -> VizTick(step + 1, INTRO_HOLD_MS)
    else -> playbackTicks.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    style { unsafe { +CSS } }
    fun budget(manual: Long) = if (playing) playback(step).delayMs else manual
    when {
      step == 0 -> intro()
      part == 1 && step < part1Result -> part1Frame(step - part1Start, Anim(budget(MANUAL1_MS)))
      part == 1 -> part1Done()
      step == part2Intro -> part2IntroFrame()
      step < part2Result -> part2Frame(step - part2Start, Anim(budget(MANUAL2_MS)))
      else -> part2Done()
    }
  }

  // ---------- intro ----------

  private fun FlowContent.intro() {
    narrative {
      +"The input is one line of $n buttons. Every run starts from the value 0 and presses buttons in turn. "
      if (part == 1) +"Part 1 sums the distinct results of every 3 presses."
      else +"Part 2 sums every distinct value up to $LIMIT reachable from 0 with any number of presses."
    }
    div(classes = "grid gap-2 sm:grid-cols-2") {
      instructions.forEach { ins ->
        div(classes = "flex items-baseline gap-3 rounded-md border border-slate-800 bg-slate-950/60 px-3 py-2 text-sm") {
          token(ins)
          span(classes = "text-slate-400") { +describe(ins) }
        }
      }
    }
  }

  // ---------- part 1 ----------

  private fun FlowContent.part1Frame(s: Int, anim: Anim) {
    val presses = xyz(s).toList()
    val values = presses.runningFold(0L) { v, i -> solver.apply(v, instructions[i]) }
    val isNew = firstSeq[s] == s
    // Presses come in one after another, then the verdict, then the list reacts.
    val pressAt = { i: Int -> anim.at(.08 + .22 * i) }
    val pressDur = anim.at(.18)
    val verdictAt = anim.at(.74)

    narrative {
      +"Part 1 · sequence ${s + 1} of $seqCount: start from 0 and press three buttons."
    }
    div(classes = "flex flex-wrap items-stretch gap-2") {
      box("start", null, "0", "border-slate-800 bg-slate-950/60", "text-slate-300")
      presses.forEachIndexed { i, b ->
        arrow()
        box("press ${i + 1}", instructions[b], "${values[i + 1]}", "border-slate-700 bg-slate-900/60", "text-slate-100") {
          anim.apply(this, "d5-in", pressAt(i), pressDur)
        }
      }
      arrow()
      div(
        classes = "flex flex-col items-center justify-center rounded-md border px-3 py-2 text-sm " +
          if (isNew) "border-emerald-600/60 bg-emerald-950/40 text-emerald-200" else "border-slate-700 bg-slate-900/60 text-slate-400",
      ) {
        anim.apply(this, "d5-in", verdictAt, pressDur)
        span(classes = "font-mono text-base font-semibold") { +"${values.last()}" }
        span(classes = "text-[11px]") { +if (isNew) "new · add to list" else "already in list · skip" }
      }
    }
    stats1(s)
    valueList(
      count = distinctBy[s],
      fresh = if (isNew) distinctPos[s] else -1,
      hit = if (isNew) -1 else distinctPos[s],
      anim = anim,
      at = anim.at(.8),
    )
  }

  private fun FlowContent.part1Done() {
    val last = seqCount - 1
    narrative {
      +"All $seqCount sequences are done. They reached ${distinctBy[last]} distinct values, "
      +"and the answer is their sum."
    }
    stats1(last)
    valueList(count = distinctBy[last], fresh = -1, hit = -1, anim = Anim(0), at = 0)
    div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", answer1) }
  }

  private fun FlowContent.stats1(s: Int) {
    statLine {
      span { +"$n buttons · $seqCount sequences" }
      span { +"distinct "; span(classes = "text-emerald-300") { +"${distinctBy[s]}" } }
      span { +"sum "; span(classes = "text-base font-semibold text-emerald-300") { +"${sum1By[s]}" } }
    }
  }

  /** The first [count] distinct values; [fresh] was just added, [hit] was reached again. */
  private fun FlowContent.valueList(count: Int, fresh: Int, hit: Int, anim: Anim, at: Long) {
    div(classes = "space-y-1.5") {
      p(classes = "text-[11px] uppercase tracking-wider text-slate-500") { +"values reached ($count)" }
      div(classes = "flex flex-wrap gap-1 font-mono text-xs") {
        for (i in 0 until count) {
          when (i) {
            fresh -> chip("${distinctOrder[i]}", "bg-emerald-500/25 text-emerald-100") { anim.apply(this, "d5-pop", at, anim.at(.18)) }
            hit -> chip("${distinctOrder[i]}", "bg-slate-700 text-amber-200 d5-hit") { anim.apply(this, "d5-pulse", at, anim.at(.2)) }
            else -> chip("${distinctOrder[i]}", "bg-slate-800 text-emerald-300/80")
          }
        }
      }
    }
  }

  // ---------- part 2 ----------

  private fun FlowContent.part2IntroFrame() {
    narrative {
      +"Part 2 · start with the path [0] and the set {0}. At the value on the end of the path, press its buttons in order. "
      +"A new result is added to the set and the path goes deeper. A result already in the set, or over $LIMIT, "
      +"is skipped: backtrack and try the next button. Once every button is tried, that value leaves the path "
      +"and its parent tries its next button."
    }
    pathRow(listOf(0)) {}
    stats2(frame = -1, depth = 0)
    setList(frame = -1, anim = Anim(0), events = emptyMap())
  }

  private fun FlowContent.part2Frame(f: Int, anim: Anim) {
    val kind = p2Kind[f]
    val v = p2Node[f]
    val path = pathTo(v)
    val b = p2Button[f].toInt()
    val r = p2Result[f]
    val inAt = anim.at(.08)
    val inDur = anim.at(.3)
    val outAt = anim.at(.55)
    val outDur = anim.at(.3)

    narrative {
      if (kind == BACK) {
        +"Part 2 · all $n buttons are tried at "
        span(classes = "font-semibold text-amber-300") { +"$v" }
        +". "
        val parent = parentValue[v]
        if (parent < 0) span(classes = "text-sky-300") { +"It is the start value, so the search is done." }
        else span(classes = "text-amber-200") { +"Backtrack to $parent and try its next button." }
      } else {
        +"Part 2 · at "
        span(classes = "font-semibold text-amber-300") { +"$v" }
        +", press button ${b + 1} of $n "
        token(instructions[b])
        +": $v → $r. "
        val next = if (b + 1 < n) "try the next button" else "no buttons are left at $v"
        when (kind) {
          NEW -> span(classes = "text-sky-300") { +"$r is new: add it to the set and go deeper." }
          SEEN -> {
            span(classes = "text-slate-400") { +"$r is already in the set" }
            val p = parentValue[r.toInt()]
            when {
              r.toInt() in path -> span(classes = "text-amber-200") { +" (it is on the path, highlighted)" }
              p < 0 -> +" (it is the start value)"
              else -> {
                +" (first reached from $p by "
                token(instructions[parentButton[r.toInt()].toInt()])
                +")"
              }
            }
            span(classes = "text-slate-400") { +": backtrack, $next." }
          }
          else -> span(classes = "text-rose-300") { +"$r is over $LIMIT: backtrack, $next." }
        }
      }
    }

    pathRow(
      path,
      leaving = kind == BACK,
      dup = if (kind == SEEN) r.toInt() else -1,
      anim = anim,
      leaveAt = anim.at(.1),
      leaveDur = anim.at(.5),
      dupAt = anim.at(.4),
    ) {
      if (kind == BACK) return@pathRow
      arrow()
      val (tone, valueTone, tag) = when (kind) {
        NEW -> Triple("border-sky-600/60 bg-sky-950/40", "text-sky-100", "new · add")
        SEEN -> Triple("border-slate-600 bg-slate-900/60", "text-slate-300", "in set · ↩ backtrack")
        else -> Triple("border-rose-800/60 bg-rose-950/30", "text-rose-300 line-through", "> $LIMIT · ↩ backtrack")
      }
      // A skipped result comes in, then fades as the search backtracks.
      div {
        if (kind != NEW) anim.apply(this, "d5-out", outAt, outDur)
        box(null, instructions[b], "$r", tone, valueTone, tag) { anim.apply(this, "d5-in", inAt, inDur) }
      }
    }
    buttonStrip(v, if (kind == BACK) n else b)
    stats2(f, path.size - 1)
    val events = if (kind == NEW || kind == SEEN) mapOf(r.toInt() to ((kind == NEW) to anim.at(.4))) else emptyMap()
    setList(f, anim, events)
  }

  private fun FlowContent.part2Done() {
    val last = p2Count - 1
    narrative {
      +"Every button is tried at every value. ${discoveredBy[last]} distinct values up to $LIMIT are reachable from 0, "
      +"and the answer is their sum."
    }
    stats2(last, 0)
    setList(last, Anim(0), emptyMap())
    div(classes = "flex flex-wrap gap-3") { answer("solvePart2()", answer2) }
  }

  /**
   * The path as boxes: the start value, then each button pressed and the value it gave, the last [PATH_SHOWN] of
   * them. [leaving]: the last box leaves the path. [dup]: the value just reached again; if it is on the path,
   * its box is highlighted as where it was first seen, pulsing at [dupAt] ms. [extra] goes after the last box.
   */
  private fun FlowContent.pathRow(
    path: List<Int>,
    leaving: Boolean = false,
    anim: Anim = Anim(0),
    leaveAt: Long = 0,
    leaveDur: Long = 0,
    dup: Int = -1,
    dupAt: Long = 0,
    extra: DIV.() -> Unit,
  ) {
    div(classes = "space-y-1.5") {
      p(classes = "text-[11px] uppercase tracking-wider text-slate-500") { +"path (depth ${path.size - 1})" }
      div(classes = "flex flex-wrap items-stretch gap-2") {
        val first = maxOf(0, path.size - PATH_SHOWN)
        if (first > 0) {
          val dupHidden = path.subList(0, first).contains(dup)
          span(classes = "self-center font-mono text-xs " + if (dupHidden) "text-amber-300" else "text-slate-600") {
            +"… $first earlier"
            if (dupHidden) +" (incl. $dup, first seen)"
          }
        }
        for (i in first until path.size) {
          val v = path[i]
          val last = i == path.size - 1
          if (i > first || first > 0) arrow()
          div {
            if (last && leaving) anim.apply(this, "d5-out", leaveAt, leaveDur)
            val tone = if (last) "border-amber-600/60 bg-amber-950/30" else "border-slate-700 bg-slate-900/60"
            val valueTone = if (last) "text-amber-200" else "text-slate-100"
            val isDup = v == dup
            val tag = when {
              isDup -> "first seen"
              last && leaving -> "↩ backtrack"
              else -> null
            }
            val boxTone = if (isDup) "$tone d5-dup" else tone
            val pulse: DIV.() -> Unit = { if (isDup) anim.apply(this, "d5-pulse", dupAt, anim.at(.35)) }
            if (i == 0) box("start", null, "$v", boxTone, valueTone, tag, pulse)
            else box(null, instructions[parentButton[v].toInt()], "$v", boxTone, valueTone, tag, pulse)
          }
        }
        extra()
      }
    }
  }

  /** The buttons at [v]: those before [current] are tried, with their outcome; [current] is being tried. */
  private fun FlowContent.buttonStrip(v: Int, current: Int) {
    div(classes = "flex flex-wrap items-center gap-1 font-mono text-[11px]") {
      span(classes = "mr-1 text-slate-500") { +"buttons at $v:" }
      for (j in 0 until n) {
        val (tone, mark) = when {
          j == current -> "bg-amber-400/15 text-amber-200 ring-1 ring-amber-400/60" to "…"
          j > current -> "bg-slate-900 text-slate-600" to ""
          else -> {
            val r = solver.apply(v.toLong(), instructions[j])
            when {
              r > LIMIT -> "bg-rose-950/40 text-rose-300/80" to "✗ >$LIMIT"
              parentValue[r.toInt()] == v && parentButton[r.toInt()].toInt() == j -> "bg-sky-950/50 text-sky-300" to "✓ $r"
              else -> "bg-slate-800 text-slate-500" to "✗ $r"
            }
          }
        }
        span(classes = "rounded px-1.5 py-0.5 $tone") {
          +label(instructions[j])
          if (mark.isNotEmpty()) span(classes = "ml-1 opacity-80") { +mark }
        }
      }
    }
  }

  private fun FlowContent.stats2(frame: Int, depth: Int) {
    statLine {
      span { +"step "; span(classes = "text-amber-300") { +"${frame + 1}" }; +" / $p2Count" }
      span { +"depth "; span(classes = "text-amber-300") { +"$depth" } }
      span { +"in set "; span(classes = "text-sky-300") { +"${if (frame < 0) 1 else discoveredBy[frame]}" } }
      span { +"sum "; span(classes = "text-base font-semibold text-sky-300") { +"${if (frame < 0) 0 else sum2By[frame]}" } }
    }
  }

  /**
   * The set after part 2 frame [frame], newest first, the newest [SET_SHOWN] of it. [events] maps this frame's
   * result to whether it was added and when (ms) it reaches the set.
   */
  private fun FlowContent.setList(frame: Int, anim: Anim, events: Map<Int, Pair<Boolean, Long>>) {
    val size = if (frame < 0) 1 else discoveredBy[frame]
    div(classes = "space-y-1.5") {
      p(classes = "text-[11px] uppercase tracking-wider text-slate-500") {
        +"set ($size values), newest first"
        if (size > SET_SHOWN) +" · showing $SET_SHOWN"
      }
      div(classes = "flex flex-wrap gap-1 font-mono text-xs") {
        for (i in size - 1 downTo maxOf(0, size - SET_SHOWN)) {
          val v = pushOrder[i]
          val event = events[v]
          when {
            event == null -> chip("$v", "bg-slate-800 text-sky-300/80")
            event.first -> chip("$v", "bg-sky-500/25 text-sky-100") { anim.apply(this, "d5-pop", event.second, anim.at(.2)) }
            else -> chip("$v", "bg-slate-700 text-amber-200 d5-hit") { anim.apply(this, "d5-pulse", event.second, anim.at(.3)) }
          }
        }
        if (size > SET_SHOWN) span(classes = "self-center text-slate-600") { +"… ${size - SET_SHOWN} older" }
      }
    }
  }

  // ---------- building blocks ----------

  /** Animation timing for a frame on screen for [budget] ms; frames under [MIN_ANIM_MS] do not animate. */
  private class Anim(val budget: Long) {
    val on = budget >= MIN_ANIM_MS
    fun at(fraction: Double): Long = (budget * fraction).toLong()

    fun apply(tag: HTMLTag, cls: String, t: Long, d: Long) {
      if (!on) return
      tag.attributes["class"] = ((tag.attributes["class"] ?: "") + " $cls").trim()
      tag.attributes["style"] = "--t:${t}ms;--d:${d.coerceAtLeast(80)}ms"
    }
  }

  /** A press: [header] or the button's token on top, then the value, then an optional [tag]. */
  private fun FlowContent.box(
    header: String?,
    ins: Instruction?,
    value: String,
    tone: String,
    valueTone: String,
    tag: String? = null,
    block: DIV.() -> Unit = {},
  ) {
    div(classes = "flex min-w-20 flex-col items-center gap-1 rounded-md border px-3 py-2 $tone") {
      block()
      if (header != null) span(classes = "text-[10px] uppercase tracking-wider text-slate-500") { +header }
      if (ins != null) token(ins)
      span(classes = "font-mono text-base font-semibold $valueTone") { +value }
      if (tag != null) span(classes = "text-[10px] text-slate-400") { +tag }
    }
  }

  private fun FlowContent.arrow() {
    span(classes = "self-center text-slate-600") { +"→" }
  }

  private fun FlowContent.chip(text: String, tone: String, block: SPAN.() -> Unit = {}) {
    span(classes = "rounded px-1.5 py-0.5 $tone") {
      block()
      +text
    }
  }

  private fun label(ins: Instruction) = when (ins) {
    is Instruction.Append -> "[${ins.a}]"
    is Instruction.Multiply -> "[*${ins.a}]"
    is Instruction.Divide -> "[/${ins.a}]"
    is Instruction.Replace -> "[${ins.a}->${ins.b}]"
    Instruction.Oct -> "[oct]"
    Instruction.Bksp -> "[bksp]"
  }

  private fun describe(ins: Instruction) = when (ins) {
    is Instruction.Append -> "append ${ins.a}: 0 becomes ${ins.a}, any other value gets ${ins.a} written after its digits"
    is Instruction.Multiply -> "multiply by ${ins.a}"
    is Instruction.Divide -> "divide by ${ins.a}, rounding down"
    is Instruction.Replace -> "replace every ${ins.a} in the digits with ${ins.b}"
    Instruction.Oct -> "write the value in base 8 and read those digits as a decimal number"
    Instruction.Bksp -> "drop the last digit"
  }

  private fun FlowOrPhrasingContent.token(ins: Instruction) {
    code(classes = "rounded bg-slate-800 px-1 text-xs text-violet-300") { +label(ins) }
  }

  private fun FlowContent.narrative(block: P.() -> Unit) = p(classes = "text-sm text-slate-300 min-h-10", block = block)

  private fun FlowContent.statLine(block: DIV.() -> Unit) =
    div(classes = "flex flex-wrap items-baseline gap-x-6 gap-y-1 font-mono text-xs text-slate-500", block = block)

  private fun FlowContent.answer(name: String, value: Long) {
    div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
      span(classes = "text-slate-400") { +"$name = " }
      span(classes = "text-lg font-semibold text-emerald-300") { +"$value" }
    }
  }

  private companion object {
    /** Part 2 keeps values up to this. */
    const val LIMIT = 9_999

    /** Part 2 frame kinds. */
    const val NEW: Byte = 0
    const val SEEN: Byte = 1
    const val OVER: Byte = 2
    const val BACK: Byte = 3

    /** Path boxes shown in part 2, the newest. */
    const val PATH_SHOWN = 10

    /** Newest set values shown in part 2. */
    const val SET_SHOWN = 300

    const val INTRO_HOLD_MS = 3_000L
    
    /** Frame time when stepping by hand. */
    const val MANUAL1_MS = 2_400L
    const val MANUAL2_MS = 2_000L

    /** Playback of each part takes about this (under 10 s), starting at the first-frame times below and speeding up. */
    const val PART_MS = 9_800L
    const val PLAY1_FIRST_MS = 1_200L
    const val PLAY2_FIRST_MS = 1_200L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /** Boxes slide in, skipped and backtracked boxes fade, new values pop in, values reached again flash. */
    const val CSS = """
@keyframes d5-in { from { opacity: 0; transform: translateY(6px) scale(.96); } to { opacity: 1; transform: none; } }
.d5-in { animation: d5-in var(--d) ease-out var(--t) both; }
@keyframes d5-pop { from { opacity: 0; transform: scale(1.8); } to { opacity: 1; transform: none; } }
.d5-pop { display: inline-block; animation: d5-pop var(--d) ease-out var(--t) both; }
@keyframes d5-pulse { 0%, 100% { box-shadow: 0 0 0 0 rgba(251,191,36,0); } 40% { box-shadow: 0 0 0 3px rgba(251,191,36,.9); } }
.d5-pulse { animation: d5-pulse var(--d) ease-out var(--t) both; }
@keyframes d5-out { to { opacity: .35; transform: translateY(4px) scale(.95); } }
.d5-out { animation: d5-out var(--d) ease-in var(--t) both; }
.d5-hit { outline: 1px solid #fbbf24; outline-offset: 1px; }
.d5-dup { outline: 2px solid #fbbf24; outline-offset: 2px; }
"""
  }
}
