package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day11Solver
import org.example.solver.Day11Solver.Condition
import org.example.solver.Day11Solver.Equation
import org.example.solver.Day11Solver.Expression
import org.example.solver.Day11Solver.Interval
import org.example.solver.Day11Solver.InverseCalculator
import org.example.solver.Day11Solver.Operator
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.roundToLong

/**
 * Day 11 walk-through. The input is a program of `acc = …` lines, some guarded by `if acc < c` or `if acc > c`.
 *
 * Part 1, like [Day11Solver.solvePart1]: run the program once from acc = [START], line by line.
 *
 * Part 2, like [Day11Solver.InverseCalculator.findValidInputs]: start from the set {[TARGET]} after the last line and
 * step back through the lines, keeping the set of acc values that lead into it as sorted, merged intervals. Through a
 * guarded line, values where the guard fails pass through unchanged; values where it holds get the update undone,
 * and only results that satisfied the guard are kept. The answer is the size of the set before the first line.
 *
 * Values are drawn on a symmetric log scale: sign(v) · log10(1 + |v|).
 *
 * Playback pauses on the first guarded line of part 1 and on the first step of part 2 that splits the set.
 */
class Day11Visualization(private val solver: Day11Solver) : Visualization {

  private val equations: List<Equation> = solver.equations
  private val n = equations.size

  init {
    require(n > 0) { "Day 11 visualization needs at least one line" }
  }

  private fun acc(eq: Equation, v: Long) = mapOf(eq.target to v)

  // ---------- part 1 ----------

  /** acc after the first i lines, for i in 0..n. */
  private val values: LongArray

  /** Per line: whether it ran (always true for a line without a guard). */
  private val ran: BooleanArray

  init {
    val calculator = Day11Solver.Calculator(equations, mapOf("acc" to START))
    val out = LongArray(n + 1)
    val runs = BooleanArray(n)
    out[0] = calculator["acc"] ?: START
    equations.forEachIndexed { i, eq ->
      val before = calculator[eq.target] ?: error("Line ${i + 1}: ${eq.target} is unset")
      runs[i] = eq.condition?.evaluate(acc(eq, before)) ?: true
      calculator.step(eq)
      out[i + 1] = calculator[eq.target]!!
    }
    values = out
    ran = runs
  }

  private val answer1 = values[n]

  init {
    check(answer1 == solver.solvePart1()) { "Visualization result $answer1 differs from solvePart1()" }
  }

  // ---------- part 2 ----------

  /**
   * A piece of the set before a line. [to] is the piece; [fromA] and [fromB] are where its ends land after the line
   * ([fromA] > [fromB] when the update mirrors). [undone]: the line ran on it, so the update was undone.
   */
  private class Piece(val fromA: Long, val fromB: Long, val to: Interval, val undone: Boolean)

  /** One step back through line [line]: the set valid after it, the pieces, and the merged set valid before it. */
  private class Back(val line: Int, val after: List<Interval>, val pieces: List<Piece>, val before: List<Interval>)

  private val inverse = InverseCalculator(equations)

  /** The constant a guard compares acc against. */
  private fun threshold(c: Condition): Long = when {
    c.left is Expression.Variable && c.right is Expression.Constant -> (c.right as Expression.Constant).value
    c.left is Expression.Constant && c.right is Expression.Variable -> (c.left as Expression.Constant).value
    else -> error("Unsupported condition: ${c.format()}")
  }

  /**
   * Where [eq]'s guard holds, as (lo, hi, holds) ranges covering every Long; null bounds are open ends.
   * A comparison against a constant c is uniform on (-∞, c-1], [c, c] and [c+1, ∞).
   */
  private fun domains(eq: Equation): List<Triple<Long?, Long?, Boolean>> {
    val c = eq.condition ?: return listOf(Triple(null, null, true))
    val t = threshold(c)
    return listOf(
      Triple(null, t - 1, c.evaluate(acc(eq, t - 1))),
      Triple(t, t, c.evaluate(acc(eq, t))),
      Triple(t + 1, null, c.evaluate(acc(eq, t + 1))),
    )
  }

  private fun split(after: List<Interval>, eq: Equation): List<Piece> {
    val plain = Equation(eq.target, eq.expression)
    val doms = domains(eq)
    return buildList {
      for (iv in after) {
        val pre = inverse.stepBack(listOf(iv), plain).single()
        for ((lo, hi, holds) in doms) {
          if (holds) {
            pre.intersect(lo, hi)?.let { q ->
              add(Piece(eq.expression.evaluate(acc(eq, q.lo)), eq.expression.evaluate(acc(eq, q.hi)), q, true))
            }
          } else {
            iv.intersect(lo, hi)?.let { q -> add(Piece(q.lo, q.hi, q, false)) }
          }
        }
      }
    }
  }

  private val backs: List<Back> = buildList {
    var cur = listOf(Interval(TARGET, TARGET))
    for (j in 0 until n) {
      val line = n - 1 - j
      val eq = equations[line]
      val pieces = split(cur, eq)
      val merged = inverse.mergeIntervals(pieces.map { it.to })
      check(merged == inverse.stepBack(cur, eq)) { "Line ${line + 1}: pieces differ from stepBack()" }
      add(Back(line, cur, pieces, merged))
      cur = merged
    }
  }

  private val target = listOf(Interval(TARGET, TARGET))
  private val finalSet: List<Interval> = backs.last().before
  private val answer2 = finalSet.sumOf { it.size }

  init {
    check(answer2 == solver.solvePart2()) { "Visualization count $answer2 differs from solvePart2()" }
  }

  /** Interval count of the set after j steps back, for j in 0..n. */
  private val counts: IntArray = IntArray(n + 1) { j -> if (j == 0) 1 else backs[j - 1].before.size }
  private val maxCount = counts.max()

  // ---------- scale ----------

  private val axis: Double = run {
    var m = 4.0
    fun see(v: Long) { m = maxOf(m, abs(pos(v))) }
    values.forEach(::see)
    equations.forEach { eq -> eq.condition?.let { see(threshold(it)) } }
    backs.forEach { b -> b.before.forEach { see(it.lo); see(it.hi) } }
    ceil(m + 0.3)
  }

  // ---------- frames ----------

  private val p1Result = n + 1
  private val p2Start = n + 2
  private val p2Result = p2Start + n + 1

  override val frameCount: Int = p2Result + 1

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · Program", 0),
    VizPhase("2 · Part 1 · run forward", 1),
    VizPhase("3 · Part 1 · result", p1Result),
    VizPhase("4 · Part 2 · step back", p2Start),
    VizPhase("5 · Part 2 · count", p2Result),
  )

  override val breaks: List<VizBreak> = buildList {
    val firstGuard = equations.indexOfFirst { it.condition != null }
    if (firstGuard >= 0) {
      add(
        VizBreak(
          firstGuard + 1,
          if (ran[firstGuard]) "Part 1 · first guarded line: its condition holds, so it runs"
          else "Part 1 · first guarded line: its condition fails, so acc stays put",
        ),
      )
    }
    val firstSplit = (1..n).firstOrNull { counts[it] > counts[it - 1] }
    if (firstSplit != null) {
      add(VizBreak(p2Start + firstSplit, "Part 2 · the set splits: one interval straddles the guard, so its halves go separate ways"))
    }
  }.sortedBy { it.step }

  private val breakSteps = breaks.map { it.step }.toSet()

  private val p1Playback: TreeMap<Int, VizTick> =
    if (n <= 1) TreeMap() else rampSchedule(1, n - 1, RUN_MS, FIRST_MS, 3, MIN_TICK_MS)

  private val p2Playback: TreeMap<Int, VizTick> =
    if (n <= 1) TreeMap() else rampSchedule(p2Start + 1, n - 1, RUN_MS, FIRST_MS, 3, MIN_TICK_MS)

  override fun playback(step: Int): VizTick {
    if (step in breakSteps) return VizTick(step + 1, RESUME_MS)
    return when (step) {
      0 -> VizTick(1, INTRO_HOLD_MS)
      p1Result -> VizTick(step + 1, RESULT_HOLD_MS)
      p2Start -> VizTick(step + 1, INTRO_HOLD_MS)
      n, p2Start + n -> VizTick(step + 1, LAST_LINE_MS)
      else -> (if (step < p1Result) p1Playback else p2Playback).tickFor(step) ?: super.playback(step)
    }
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    val budget = when {
      playing && step in breakSteps -> 0L
      playing -> playback(step).delayMs
      else -> MANUAL_MS
    }
    val spanMs = if (budget >= MIN_ANIM_MS) (budget * 0.7).toLong().coerceAtMost(ANIM_MAX_MS) else 0L
    when {
      step == 0 -> intro()
      step < p1Result -> forward(step, spanMs)
      step == p1Result -> part1Done()
      step == p2Start -> backStart()
      step < p2Result -> backward(step - p2Start, spanMs)
      else -> part2Done()
    }
  }

  // ---------- intro ----------

  private fun FlowContent.intro() {
    val guarded = equations.count { it.condition != null }
    val mirrors = equations.count { isMirror(it) }
    narrative {
      +"The input is a program of $n lines, each updating "
      code { +"acc" }
      +". $guarded of them only run when a guard on "
      code { +"acc" }
      +" holds; $mirrors of them mirror "
      code { +"acc" }
      +" ("
      code { +"acc = c - acc" }
      +"), the rest shift it. "
      span(classes = "text-slate-100") { +"Part 1" }
      +": run it once from acc = $START. "
      span(classes = "text-slate-100") { +"Part 2" }
      +": count every starting acc that ends at $TARGET. That is too many to try one by one, so the program runs "
      +"backward on whole intervals of values."
    }
    listing(current = -1, from = 0) { null }
    statLine {
      span { +"lines $n" }
      span { +"guarded $guarded" }
      span { +"mirroring $mirrors" }
      span { +"axis ±1e${axis.toInt()} (symmetric log scale)" }
    }
  }

  // ---------- part 1 ----------

  private fun FlowContent.forward(i: Int, spanMs: Long) {
    val line = i - 1
    val eq = equations[line]
    val before = values[line]
    val after = values[i]
    narrative {
      +"Part 1 · line $i / $n: "
      code(classes = "text-amber-200") { +eq.format() }
      +". "
      val c = eq.condition
      when {
        c == null -> +"No guard: ${effect(eq)}, so acc goes from ${fmt(before)} to "
        ran[line] -> +"The guard holds for acc = ${fmt(before)}, so the line runs: ${effect(eq)}, acc becomes "
        else -> span(classes = "text-rose-300") { +"The guard fails for acc = ${fmt(before)}, so the line is skipped and acc stays " }
      }
      span(classes = "font-semibold text-amber-300") { +fmt(after) }
      +"."
    }
    board {
      canvas(
        "p1", spanMs,
        "a:${p(before)},b:${p(after)},f:${if (eq.condition == null) 2 else if (ran[line]) 1 else 0},tr:${truth(eq)}," +
          "tj:${(0..i).joinToString(",", "[", "]") { p(values[it]) }}," +
          "cm:${(0 until i).joinToString(",", "[", "]") { "${guardCode(it)}" }},k:$i",
      )
    }
    legendForward()
    listing(current = line, from = line - LISTING_RADIUS) { k -> if (k <= line) ranNote(k) else null }
    statLine {
      span { +"line "; span(classes = "text-sky-300") { +"$i" }; +" / $n" }
      span { +"acc "; span(classes = "text-amber-300") { +fmt(after) } }
      span { +"guards held ${(0..line).count { equations[it].condition != null && ran[it] }}" }
      span { +"guards failed ${(0..line).count { !ran[it] }}" }
    }
  }

  private fun FlowContent.part1Done() {
    narrative {
      +"Part 1 · after all $n lines, acc = $START has become "
      span(classes = "font-semibold text-amber-300") { +fmt(answer1) }
      +". ${ran.count { !it }} guarded lines were skipped along the way."
    }
    board {
      canvas(
        "p1", 0L,
        "a:${p(answer1)},b:${p(answer1)},f:2,tr:[]," +
          "tj:${values.joinToString(",", "[", "]") { p(it) }},cm:${(0 until n).joinToString(",", "[", "]") { "${guardCode(it)}" }},k:$n",
      )
    }
    legendForward()
    div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", fmt(answer1)) }
  }

  // ---------- part 2 ----------

  private fun FlowContent.backStart() {
    narrative {
      +"Part 2 · start at the end: after line $n, acc must be exactly $TARGET. Stepping back through each line turns "
      +"\"the values acc may have after it\" into \"the values acc may have before it\". Each value is one interval "
      +"bar; bars are drawn at least 2 px wide, however few values they hold."
    }
    board {
      canvas("p2", 0L, "tp:${ivs(target)},pc:[],tr:[],cnt:[1],mx:$maxCount,k:0")
    }
    legendBackward()
    intervalList(target)
  }

  private fun FlowContent.backward(j: Int, spanMs: Long) {
    val back = backs[j - 1]
    val eq = equations[back.line]
    val sizeAfter = back.after.sumOf { it.size }
    val sizeBefore = back.before.sumOf { it.size }
    narrative {
      +"Part 2 · back through line ${back.line + 1}: "
      code(classes = "text-amber-200") { +eq.format() }
      +". After it acc lies in ${plural(back.after.size, "interval")} (${plural(sizeAfter, "value")}). "
      if (eq.condition == null) {
        +"No guard, so every value went through the update: ${undo(eq)}. "
      } else {
        span(classes = "text-sky-300") { +"Values where the guard fails were never changed and pass straight down. " }
        span(classes = "text-amber-300") {
          +"Values where it holds were changed: ${undo(eq)}, keeping only results that satisfy the guard. "
        }
      }
      +"Before it: "
      span(classes = "font-semibold text-slate-100") { +plural(back.before.size, "interval") }
      +", ${plural(sizeBefore, "value")}."
    }
    val pieces = shapes(back.pieces).joinToString(",", "[", "]") { s ->
      "[${d(s[0])},${d(s[1])},${d(s[2])},${d(s[3])},${s[4].toInt()}]"
    }
    board {
      canvas(
        "p2", spanMs,
        "tp:${ivs(back.after)},pc:$pieces,tr:${truth(eq)},cnt:${(0..j).joinToString(",", "[", "]") { "${counts[it]}" }},mx:$maxCount,k:$j",
      )
    }
    legendBackward()
    listing(current = back.line, from = back.line - LISTING_RADIUS) { k ->
      if (k >= back.line) "${counts[n - k]} iv" to "text-sky-400/80" else null
    }
    intervalList(back.before)
    statLine {
      span { +"step "; span(classes = "text-sky-300") { +"$j" }; +" / $n" }
      span { +"intervals "; span(classes = "text-amber-300") { +fmt(back.before.size.toLong()) } }
      span { +"values "; span(classes = "text-amber-300") { +fmt(sizeBefore) } }
      span { +"most intervals so far ${counts.take(j + 1).max()}" }
    }
  }

  private fun FlowContent.part2Done() {
    narrative {
      +"Part 2 · before line 1, acc may start anywhere in these ${plural(finalSet.size, "interval")}. Their sizes "
      +"add up to "
      span(classes = "font-semibold text-amber-300") { +"${fmt(answer2)} starting values" }
      +" that end at $TARGET. "
      if (finalSet.any { START in it }) +"Part 1's start, $START, is one of them."
      else +"Part 1's start, $START, is not one of them: it ends at ${fmt(answer1)}."
    }
    board {
      canvas("p2", 0L, "tp:${ivs(finalSet)},pc:[],tr:[],cnt:${counts.joinToString(",", "[", "]")},mx:$maxCount,k:$n")
    }
    legendBackward()
    intervalList(finalSet, limit = 24)
    div(classes = "flex flex-wrap gap-3") {
      answer("solvePart1()", fmt(answer1))
      answer("solvePart2()", fmt(answer2))
    }
  }

  // ---------- words ----------

  private fun isMirror(eq: Equation): Boolean {
    val e = eq.expression
    return e is Expression.Binary && e.operator == Operator.SUBTRACT &&
      e.left is Expression.Constant && e.right is Expression.Variable
  }

  /** The constant of a `acc ± c` / `c ± acc` update, or null for any other shape. */
  private fun constant(eq: Equation): Long? {
    val e = eq.expression as? Expression.Binary ?: return null
    return (e.left as? Expression.Constant)?.value ?: (e.right as? Expression.Constant)?.value
  }

  /** What the update does, forward. */
  private fun effect(eq: Equation): String {
    val c = constant(eq) ?: return "acc is updated"
    val e = eq.expression as Expression.Binary
    return when {
      isMirror(eq) -> "acc is mirrored around ${fmtHalf(c)}"
      e.operator == Operator.SUBTRACT -> "acc shifts by ${fmt(-c)}"
      else -> "acc shifts by ${fmt(c)}"
    }
  }

  /** How stepping back undoes the update. */
  private fun undo(eq: Equation): String {
    val c = constant(eq) ?: return "the update is undone"
    val e = eq.expression as Expression.Binary
    return when {
      isMirror(eq) -> "a mirror around ${fmtHalf(c)} is its own undo, so each interval flips"
      e.operator == Operator.SUBTRACT -> "shift by ${fmt(c)} to undo it"
      else -> "shift by ${fmt(-c)} to undo it"
    }
  }

  // ---------- drawing ----------

  private fun FlowContent.board(block: DIV.() -> Unit) =
    div(classes = "flex justify-center rounded-md bg-slate-950/60 p-2", block = block)

  /** A canvas drawn by [DRAW_JS] in [mode] ("p1" or "p2"); [data] adds the mode's fields to the script's `o` object. */
  private fun FlowContent.canvas(mode: String, spanMs: Long, data: String) {
    div(classes = "w-full max-w-full") {
      unsafe {
        +(
          """<canvas data-d11="$mode" width="${CANVAS_W * SCALE}" height="${CANVAS_H * SCALE}" """ +
            """style="display:block;width:100%;max-width:${CANVAS_W}px;height:auto;margin:0 auto" role="img" """ +
            """aria-label="${if (mode == "p1") "acc on a number line" else "intervals on a number line"}"></canvas>"""
          )
      }
      script {
        unsafe {
          +"(()=>{const o={id:'$mode',w:$CANVAS_W,h:$CANVAS_H,L:$axis,n:$n,ms:$spanMs,$data};"
          +DRAW_JS
          +"})();"
        }
      }
    }
  }

  /** Program lines around [current] (-1: none), starting at [from] clamped to the program. */
  private fun FlowContent.listing(current: Int, from: Int, note: (Int) -> Pair<String, String>?) {
    val first = from.coerceIn(0, maxOf(0, n - 2 * LISTING_RADIUS - 1))
    val last = (first + 2 * LISTING_RADIUS).coerceAtMost(n - 1)
    div(classes = "overflow-x-auto rounded-md bg-slate-950/60 py-1 font-mono text-xs leading-5") {
      for (k in first..last) {
        div(
          classes = "flex gap-3 px-2 " + when {
            k == current -> "bg-amber-400/15 text-amber-100"
            current >= 0 && note(k) != null -> "text-slate-400"
            current < 0 -> "text-slate-400"
            else -> "text-slate-600"
          },
        ) {
          span(classes = "w-8 shrink-0 text-right text-slate-600") { +"${k + 1}" }
          span(classes = "flex-1 whitespace-pre") { +equations[k].format() }
          note(k)?.let { (text, cls) -> span(classes = "shrink-0 $cls") { +text } }
        }
      }
    }
  }

  private fun ranNote(k: Int): Pair<String, String> = when {
    equations[k].condition == null -> "runs" to "text-slate-500"
    ran[k] -> "guard holds" to "text-emerald-400"
    else -> "skipped" to "text-rose-400"
  }

  private fun FlowContent.intervalList(set: List<Interval>, limit: Int = 8) {
    div(classes = "flex flex-wrap gap-x-4 gap-y-1 font-mono text-xs text-slate-400") {
      for (iv in set.take(limit)) {
        span {
          title = "${fmt(iv.size)} values"
          +if (iv.lo == iv.hi) "{${fmt(iv.lo)}}" else "[${fmt(iv.lo)} … ${fmt(iv.hi)}]"
        }
      }
      if (set.size > limit) span(classes = "text-slate-600") { +"+${fmt((set.size - limit).toLong())} more" }
    }
  }

  private fun FlowContent.legendForward() {
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      swatch("rgba(251,191,36,.25)", "where the guard holds")
      swatch("#fbbf24", "acc")
      swatch("#34d399", "guard held (tick)")
      swatch("#f43f5e", "guard failed, skipped (tick)")
      span { +"lower chart: acc after each line" }
    }
  }

  private fun FlowContent.legendBackward() {
    div(classes = "flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500") {
      span { +"top row: valid after the line · bottom row: valid before it" }
      swatch("rgba(251,191,36,.25)", "where the guard holds")
      swatch("#fbbf24", "update undone")
      swatch("#38bdf8", "guard failed, passed through")
      span { +"lower chart: interval count per step (log scale)" }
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

  /** Line [k]'s mark on the part 1 chart: 1 guard held, 0 guard failed, 2 no guard. */
  private fun guardCode(k: Int) = if (equations[k].condition == null) 2 else if (ran[k]) 1 else 0

  /** Ranges where [eq]'s guard holds, in scale units, open ends at the axis edge; empty without a guard. */
  private fun truth(eq: Equation): String {
    if (eq.condition == null) return "[]"
    return domains(eq).filter { it.third }.joinToString(",", "[", "]") { (lo, hi, _) ->
      "[${lo?.let(::p) ?: "${-axis}"},${hi?.let(::p) ?: "$axis"}]"
    }
  }

  /** Scale units under about [MERGE_PX] pixels: bars and pieces closer than this are drawn as one. */
  private val gap: Double = 2 * axis / (CANVAS_W - 2 * CANVAS_PAD) * MERGE_PX

  /** [set] (sorted, disjoint) as bars in scale units, neighbours closer than [gap] joined. */
  private fun ivs(set: List<Interval>): String {
    val bars = ArrayList<DoubleArray>()
    for (iv in set) {
      val a = pos(iv.lo)
      val b = pos(iv.hi)
      val last = bars.lastOrNull()
      if (last != null && a - last[1] < gap) last[1] = maxOf(last[1], b) else bars += doubleArrayOf(a, b)
    }
    return bars.joinToString(",", "[", "]") { "[${d(it[0])},${d(it[1])}]" }
  }

  /**
   * [pieces] as trapezoids in scale units: (top a, top b, bottom lo, bottom hi, undone 0/1). Neighbours of the same
   * kind and direction whose tops and bottoms both lie closer than [gap] are drawn as one.
   */
  private fun shapes(pieces: List<Piece>): List<DoubleArray> {
    val out = ArrayList<DoubleArray>()
    val sorted = pieces.sortedWith(compareBy<Piece>({ it.undone }, { it.fromA > it.fromB }, { it.to.lo }))
    var lastKind: Pair<Boolean, Boolean>? = null
    for (pc in sorted) {
      val s = doubleArrayOf(pos(pc.fromA), pos(pc.fromB), pos(pc.to.lo), pos(pc.to.hi), if (pc.undone) 1.0 else 0.0)
      val kind = pc.undone to (pc.fromA > pc.fromB)
      val last = out.lastOrNull()
      val mirrored = kind.second
      if (last != null && kind == lastKind && s[2] - last[3] < gap &&
        (if (mirrored) last[1] - s[0] else s[0] - last[1]) < gap
      ) {
        last[3] = maxOf(last[3], s[3])
        last[1] = if (mirrored) minOf(last[1], s[1]) else maxOf(last[1], s[1])
      } else {
        out += s
      }
      lastKind = kind
    }
    return out
  }

  private companion object {
    const val START = 2026L
    const val TARGET = 2026L

    /** Symmetric log scale: sign(v) · log10(1 + |v|). */
    fun pos(v: Long): Double {
      val m = log10(1.0 + abs(v.toDouble()))
      return if (v < 0) -m else m
    }

    /** [pos] rounded for the script. */
    fun p(v: Long): String = d(pos(v))

    fun d(x: Double): String = ((x * 1e4).roundToLong() / 1e4).toString()

    fun fmt(v: Long): String = String.format(Locale.ROOT, "%,d", v)

    fun fmtHalf(c: Long): String = if (c % 2 == 0L) fmt(c / 2) else (if (c < 0) "-" else "") + fmt(abs(c / 2)) + ".5"

    fun plural(k: Int, word: String) = plural(k.toLong(), word)

    fun plural(k: Long, word: String) = "${fmt(k)} $word${if (k == 1L) "" else "s"}"

    const val CANVAS_W = 880
    const val CANVAS_H = 300
    const val CANVAS_PAD = 24
    const val MERGE_PX = 0.75
    const val SCALE = 2
    const val LISTING_RADIUS = 4

    const val INTRO_HOLD_MS = 6_000L
    const val RESULT_HOLD_MS = 4_500L
    const val LAST_LINE_MS = 2_500L

    /** Each part's lines play in about this long, easing in from [FIRST_MS] per line. */
    const val RUN_MS = 30_000L
    const val FIRST_MS = 2_500L
    const val MIN_TICK_MS = 120L

    /** Pressing Play on a break: the frame was already shown, so move on after this. */
    const val RESUME_MS = 400L

    /** Frame time when stepping by hand. */
    const val MANUAL_MS = 1_200L

    /** Frames shorter than this show their final state without animating; animations never last longer than [ANIM_MAX_MS]. */
    const val MIN_ANIM_MS = 200L
    const val ANIM_MAX_MS = 900L

    /**
     * Draws `o` on its canvas: a number line on top, a chart over the lines below. "p1": the guard's true region
     * shaded, acc travels from `a` to `b`; the chart is acc after each line (`tj`), with guard ticks (`cm`).
     * "p2": the set after the line (`tp`) on the top row; each piece (`pc`: after-ends, before-ends, undone) slides to
     * the bottom row; the chart is the interval count per step (`cnt`). HTMX runs inline scripts in swapped content.
     */
    const val DRAW_JS = """
const cv=document.querySelector('#viz canvas[data-d11="'+o.id+'"]');if(!cv)return;
const x=cv.getContext('2d'),W=o.w,H=o.h;x.setTransform(cv.width/W,0,0,cv.height/H,0,0);
const PAD=${CANVAS_PAD},X=v=>PAD+(v+o.L)/(2*o.L)*(W-2*PAD),SX=i=>PAD+i/Math.max(1,o.n)*(W-2*PAD);
const AMB='#fbbf24',SKY='#38bdf8',MUT='#64748b';
x.font='10px ui-monospace,monospace';
function bar(lo,hi,y,h,c){let a=X(Math.min(lo,hi)),b=X(Math.max(lo,hi));if(b-a<2){const m=(a+b)/2;a=m-1;b=m+1;}x.fillStyle=c;x.fillRect(a,y,b-a,h);}
function axis(y){x.strokeStyle='#334155';x.lineWidth=1;x.beginPath();x.moveTo(PAD,y);x.lineTo(W-PAD,y);x.stroke();
 x.fillStyle=MUT;x.textAlign='center';
 for(let e=0;e<=o.L;e+=3){for(const sg of e?[-1,1]:[1]){const v=sg*e,px=X(v);x.beginPath();x.moveTo(px,y-3);x.lineTo(px,y+3);x.stroke();
  x.fillText(e?(sg<0?'-':'')+'1e'+e:'0',px,y+14);}}}
function shade(y0,y1){(o.tr||[]).forEach(r=>{const a=X(r[0]),b=X(r[1]);x.fillStyle='rgba(251,191,36,.10)';x.fillRect(a,y0,b-a,y1-y0);
 x.strokeStyle='rgba(251,191,36,.5)';x.setLineDash([3,3]);x.beginPath();
 if(r[0]>-o.L){x.moveTo(a,y0);x.lineTo(a,y1);}if(r[1]<o.L){x.moveTo(b,y0);x.lineTo(b,y1);}x.stroke();x.setLineDash([]);});}
const ease=u=>1-Math.pow(1-u,3);
function p1(u){const ya=86;shade(28,104);axis(ya);
 const e=ease(u),a=X(o.a),b=X(o.b);
 if(o.f!==0&&Math.abs(b-a)>1){x.strokeStyle='rgba(251,191,36,.55)';x.lineWidth=1.5;x.beginPath();
  const h=Math.min(60,20+Math.abs(b-a)*.15);x.moveTo(a,ya);
  for(let i=1;i<=24;i++){const t=e*i/24;x.lineTo(a+(b-a)*t,ya-4*h*t*(1-t));}x.stroke();}
 x.beginPath();x.arc(a,ya,5,0,7);x.strokeStyle=o.f===0?'#f43f5e':MUT;x.lineWidth=1.5;x.stroke();
 const h=Math.min(60,20+Math.abs(b-a)*.15),px=a+(b-a)*e,py=ya-4*h*e*(1-e);
 x.beginPath();x.arc(px,py,6,0,7);x.fillStyle=AMB;x.fill();x.strokeStyle='#020617';x.lineWidth=1.5;x.stroke();
 const top=150,bot=272,mid=(top+bot)/2,Y=v=>mid-v/o.L*(bot-top)/2;
 x.strokeStyle='#1e293b';x.lineWidth=1;x.beginPath();x.moveTo(PAD,mid);x.lineTo(W-PAD,mid);x.stroke();
 x.fillStyle=MUT;x.textAlign='left';x.fillText('acc',PAD,top+2);
 const tj=o.tj,k=tj.length-1;x.strokeStyle='rgba(251,191,36,.8)';x.lineWidth=1.5;x.lineJoin='round';x.beginPath();x.moveTo(SX(0),Y(tj[0]));
 for(let i=1;i<k;i++)x.lineTo(SX(i),Y(tj[i]));
 if(k>0){const q=o.ms?e:1;x.lineTo(SX(k-1)+(SX(k)-SX(k-1))*q,Y(tj[k-1])+(Y(tj[k])-Y(tj[k-1]))*q);}x.stroke();
 if(!o.ms||u>=1){x.beginPath();x.arc(SX(k),Y(tj[k]),3.5,0,7);x.fillStyle=AMB;x.fill();}
 o.cm.forEach((c,i)=>{if(c===2)return;x.fillStyle=c?'#34d399':'#f43f5e';x.fillRect(SX(i+1)-1,bot+10,2,8);});}
function p2(u){const yt=34,yb=100,bh=10;shade(26,yb+bh+4);
 o.tp.forEach(r=>bar(r[0],r[1],yt,bh,'rgba(226,232,240,.75)'));
 const e=ease(u);
 o.pc.forEach(q=>{const c=q[4]?'251,191,36':'56,189,248',
  ta=X(q[0]),tb=X(q[1]),ba=X(q[2]),bb=X(q[3]),la=ta+(ba-ta)*e,lb=tb+(bb-tb)*e,yl=yt+bh+(yb-yt-bh)*e;
  x.fillStyle='rgba('+c+',.22)';x.beginPath();x.moveTo(ta,yt+bh);x.lineTo(tb,yt+bh);x.lineTo(lb,yl);x.lineTo(la,yl);x.closePath();x.fill();
  x.strokeStyle='rgba('+c+',.45)';x.lineWidth=1;x.stroke();
  if(e>=.999)bar(q[2],q[3],yb,bh,'rgb('+c+')');});
 axis(yb+bh+16);
 const top=158,bot=278;x.fillStyle=MUT;x.textAlign='left';x.fillText('intervals, log scale (max '+o.mx.toLocaleString('en-US')+')',PAD,top-4);
 const bw=Math.max(1,(W-2*PAD)/(o.n+1)-1);
 o.cnt.forEach((c,i)=>{const h=Math.max(1,Math.log(1+c)/Math.log(1+o.mx)*(bot-top));x.fillStyle=i===o.cnt.length-1?AMB:'rgba(148,163,184,.45)';
  x.fillRect(SX(i)-bw/2,bot-h,bw,h);});}
const draw=u=>{x.clearRect(0,0,W,H);x.fillStyle='#0b1220';x.fillRect(0,0,W,H);(o.id==='p1'?p1:p2)(u);};
if(!o.ms){draw(1);return;}
const t0=performance.now();
const tick=now=>{if(!cv.isConnected)return;const u=Math.min(1,(now-t0)/o.ms);draw(u);if(u<1)requestAnimationFrame(tick);};
requestAnimationFrame(tick);
"""
  }
}
