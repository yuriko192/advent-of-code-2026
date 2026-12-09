package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day7Solver
import org.example.solver.Day7Solver.Rational
import java.math.BigInteger
import java.util.Locale
import java.util.TreeMap

/**
 * Day 7 walk-through. Each instruction pins a named point: at a spot, halfway between two points, or at an offset
 * from another point. Each one is a linear equation on the points' (x, y). The visualization runs the same steps as
 * [Day7Solver.InstructionMap.solve], in the same order, and checks its answers against the solver's.
 *
 * Propagate: in each pass, every equation with one unknown point left gives that point. One frame per pass that finds
 * a point.
 * Pivots: when no equation has one unknown left, the equation with the fewest unknowns is rewritten for its least-used
 * point, and that point is substituted into every other equation. One frame per pivot, with the points it frees.
 * Back-substitute: the pivots, last first, are resolved from the points known by then and the pivot expressions
 * resolved before them. One frame per pivot.
 *
 * Left: the points found so far at their positions, linked to the points their instruction names. New points fly in
 * from the points their instruction names. Right: one cell per instruction, in input order, colored by its outcome.
 *
 * Playback pauses at the first pivot, at the start of back-substitution, and where SHOVEL (part 1) and X (part 2)
 * are found.
 */
class Day7Visualization(private val solver: Day7Solver) : Visualization {
  private enum class Kind { AT, BETWEEN, FROM }

  /** One input line: [variable] is pinned [kind] the points in [refs], with the offset or spot ([x], [y]). */
  private class Instruction(
    val text: String,
    val kind: Kind,
    val variable: String,
    val refs: List<String>,
    val x: Long,
    val y: Long,
  ) {
    val points: List<String> get() = listOf(variable) + refs
  }

  /** Non-blank lines, parsed like [Day7Solver.InstructionMap.parseInstruction]. */
  private val instructions: List<Instruction> = solver.inputLines.map { it.trim() }.filter { it.isNotEmpty() }.map(::parse)
  private val m = instructions.size

  init {
    require(m > 0) { "Day 7 visualization needs at least one instruction" }
  }

  private val allVars: Set<String> = instructions.flatMapTo(LinkedHashSet()) { it.points }
  private val varCount = allVars.size

  private fun parse(line: String): Instruction {
    val split = line.split(' ').filter { it.isNotEmpty() }
    val variable = split[0].uppercase()
    return when {
      split.getOrNull(2) == "at" -> {
        val (x, y) = split[3].split(",").map { it.toLong() }
        Instruction(line, Kind.AT, variable, emptyList(), x, y)
      }

      split.getOrNull(2) == "between" ->
        Instruction(line, Kind.BETWEEN, variable, listOf(split[3].uppercase(), split[5].uppercase()), 0, 0)

      else -> {
        require(split.getOrNull(3) == "from") { "Invalid instruction: $line" }
        val (x, y) = split[2].split(",").map { it.toLong() }
        Instruction(line, Kind.FROM, variable, listOf(split[4].uppercase()), x, y)
      }
    }
  }

  // ---------- equations, as the solver keeps them ----------

  /** Σ coeffs·point = (rx, ry), built from instruction [source]. Insertion order matters: it breaks pivot ties. */
  private class Eq(val source: Int, val coeffs: LinkedHashMap<String, Rational>, var rx: Rational, var ry: Rational)

  private fun LinkedHashMap<String, Rational>.addTerm(variable: String, delta: Rational) {
    val updated = (this[variable] ?: Rational.ZERO) + delta
    if (updated.isZero) remove(variable) else this[variable] = updated
  }

  private fun Eq.subtractScaled(other: Map<String, Rational>, factor: Rational) {
    for ((variable, value) in other) coeffs.addTerm(variable, -(factor * value))
  }

  private fun Instruction.toEq(source: Int): Eq {
    val c = LinkedHashMap<String, Rational>()
    when (kind) {
      Kind.AT -> c.addTerm(variable, Rational.ONE)
      Kind.BETWEEN -> {
        c.addTerm(variable, Rational.of(2L))
        c.addTerm(refs[0], Rational.of(-1L))
        c.addTerm(refs[1], Rational.of(-1L))
      }

      Kind.FROM -> {
        c.addTerm(variable, Rational.ONE)
        c.addTerm(refs[0], Rational.of(-1L))
      }
    }
    return Eq(source, c, Rational.of(x), Rational.of(y))
  }

  // ---------- the solve, recorded frame by frame ----------

  private sealed interface Frame
  private object Intro : Frame
  private class Pass(val number: Int) : Frame
  /**
   * A pivot: of the [activeCount] equations left, [tiedCount] have the fewest unknowns ([minUnknowns]); the first of
   * them ([candidates] lists the first few, as they read then) is picked. Its unknowns are counted across the equations
   * left ([occurrences]), and the least-used one, [variable], is solved for: [pivotEquation] becomes [equation].
   * That is substituted into the equations from [into]; [substitutions] shows the first few before and after.
   */
  private class Pivot(
    val number: Int,
    val variable: String,
    val source: Int,
    val activeCount: Int,
    val minUnknowns: Int,
    val tiedCount: Int,
    val candidates: List<Pair<Int, String>>,
    val occurrences: List<Pair<String, Int>>,
    val pivotEquation: String,
    val equation: String,
    val into: List<Int>,
    val substitutions: List<Substitution>,
  ) : Frame

  /** Equation from instruction [source] before and after a pivot is substituted into it; [left] unknowns remain. */
  private class Substitution(val source: Int, val before: String, val after: String, val left: Int)

  /**
   * Back-substitution of pivot [variable]: [before] is its expression as the pivot left it, [terms] what each point in
   * it stands for now, [plugged] the expression with those values put in, [after] what is left.
   */
  private class Resolve(
    val number: Int,
    val variable: String,
    val source: Int,
    val fromKnown: Int,
    val fromPivots: Int,
    val remaining: List<String>,
    val before: String,
    val terms: List<ResolveTerm>,
    val plugged: String,
    val after: String,
  ) : Frame

  private enum class TermKind { KNOWN, PIVOT, UNKNOWN }

  /** A point in a pivot expression during back-substitution: a known spot, an earlier-resolved pivot's expression, or unknown. */
  private class ResolveTerm(val variable: String, val kind: TermKind, val value: String)

  private object Done : Frame

  private enum class Outcome { SOLVED, CONFIRMED, PIVOT }

  private val frames = mutableListOf<Frame>()

  /** Points found in each frame, in the order found. */
  private val solvedIn = mutableListOf<MutableList<String>>()

  /** Instructions whose cell changes in each frame, in order. */
  private val changedIn = mutableListOf<MutableList<Int>>()
  private val knownAfter = mutableListOf<Int>()
  private val activeAfter = mutableListOf<Int>()

  private val position = HashMap<String, Pair<Rational, Rational>>()
  private val foundAt = HashMap<String, Int>()
  private val foundBy = HashMap<String, Int>()
  private val solveOrder = mutableListOf<String>()

  /** Frame where each instruction left the active equations, and why. */
  private val retiredAt = IntArray(m) { -1 }
  private val outcome = arrayOfNulls<Outcome>(m)
  private val solvedVar = arrayOfNulls<String>(m)

  /** Frame where each pivot instruction was back-substituted, and whether that gave its point. */
  private val resolvedAt = IntArray(m) { -1 }
  private val resolvedOk = BooleanArray(m)
  private val pivotCount: Int

  init {
    val active = instructions.mapIndexed { i, ins -> ins.toEq(i) }.toMutableList()
    val solved = HashMap<String, Pair<Rational, Rational>>()

    fun newFrame(f: Frame) {
      frames += f
      solvedIn += mutableListOf<String>()
      changedIn += mutableListOf<Int>()
      knownAfter += solved.size
      activeAfter += active.size
    }

    fun tally() {
      knownAfter[frames.lastIndex] = solved.size
      activeAfter[frames.lastIndex] = active.size
    }

    fun found(v: String, p: Pair<Rational, Rational>, source: Int) {
      val f = frames.lastIndex
      position[v] = p
      foundAt[v] = f
      foundBy[v] = source
      solveOrder += v
      solvedIn[f] += v
    }

    fun retire(i: Int, o: Outcome, v: String? = null) {
      retiredAt[i] = frames.lastIndex
      outcome[i] = o
      solvedVar[i] = v
      changedIn.last() += i
    }

    /** One pass of solveSingleVariables: (instruction, point found or null if it only confirmed) in order. */
    fun runPass(): List<Pair<Int, String?>> {
      val events = mutableListOf<Pair<Int, String?>>()
      val next = mutableListOf<Eq>()
      for (eq in active) {
        val it = eq.coeffs.entries.iterator()
        while (it.hasNext()) {
          val (v, factor) = it.next()
          val known = solved[v]
          if (known != null) {
            it.remove()
            eq.rx -= factor * known.first
            eq.ry -= factor * known.second
          } else if (factor.isZero) {
            it.remove()
          }
        }
        if (eq.coeffs.isEmpty()) {
          check(eq.rx.isZero && eq.ry.isZero) { "Inconsistent equations" }
          events += eq.source to null
          continue
        }
        if (eq.coeffs.size > 1) {
          next += eq
          continue
        }
        val (v, factor) = eq.coeffs.entries.first()
        val p = eq.rx / factor to eq.ry / factor
        val existing = solved[v]
        if (existing != null) {
          check(existing == p) { "Inconsistent value for $v" }
          events += eq.source to null
          continue
        }
        solved[v] = p
        events += eq.source to v
      }
      active.clear()
      active += next
      return events
    }

    newFrame(Intro)
    var passes = 0
    val pivots = mutableListOf<Pair<String, Eq>>()
    while (active.isNotEmpty()) {
      while (active.isNotEmpty()) {
        val events = runPass()
        val progressed = events.any { it.second != null }
        // Before the first pivot each pass that finds a point is a frame; after it, passes join their pivot's frame.
        if (pivots.isEmpty() && progressed) newFrame(Pass(++passes))
        for ((i, v) in events) {
          if (v != null) {
            found(v, solved.getValue(v), i)
            retire(i, Outcome.SOLVED, v)
          } else {
            retire(i, Outcome.CONFIRMED)
          }
        }
        tally()
        if (!progressed) break
      }
      if (active.isEmpty()) break

      val occurrences = HashMap<String, Int>()
      for (eq in active) for (v in eq.coeffs.keys) occurrences[v] = (occurrences[v] ?: 0) + 1
      val activeCount = active.size
      val minUnknowns = active.minOf { it.coeffs.size }
      val tied = active.filter { it.coeffs.size == minUnknowns }
      val candidates = tied.take(CANDIDATES_SHOWN).map { it.source to equationText(it) }
      val bestIdx = active.indices.minBy { active[it].coeffs.size }
      val chosen = active.removeAt(bestIdx)
      val counts = chosen.coeffs.keys.map { it to occurrences.getValue(it) }
      val pivotEquation = equationText(chosen)
      val pivotVar = chosen.coeffs.keys.minBy { occurrences.getValue(it) }
      val pivotCoeff = chosen.coeffs.remove(pivotVar)!!
      for (entry in chosen.coeffs.entries) entry.setValue(entry.value / pivotCoeff)
      chosen.rx /= pivotCoeff
      chosen.ry /= pivotCoeff
      pivots += pivotVar to chosen

      val into = mutableListOf<Int>()
      val substitutions = mutableListOf<Substitution>()
      for (eq in active) {
        if (pivotVar !in eq.coeffs) continue
        val before = if (substitutions.size < SUBSTITUTIONS_SHOWN) equationText(eq) else null
        val factor = eq.coeffs.remove(pivotVar)!!
        eq.subtractScaled(chosen.coeffs, factor)
        eq.rx -= factor * chosen.rx
        eq.ry -= factor * chosen.ry
        into += eq.source
        if (before != null) substitutions += Substitution(eq.source, before, equationText(eq), eq.coeffs.size)
      }
      newFrame(
        Pivot(
          number = pivots.size,
          variable = pivotVar,
          source = chosen.source,
          activeCount = activeCount,
          minUnknowns = minUnknowns,
          tiedCount = tied.size,
          candidates = candidates,
          occurrences = counts,
          pivotEquation = pivotEquation,
          equation = expression(pivotVar, chosen),
          into = into,
          substitutions = substitutions,
        ),
      )
      retire(chosen.source, Outcome.PIVOT, pivotVar)
      tally()
    }

    val pivotExprs = HashMap<String, Eq>()
    for (k in pivots.lastIndex downTo 0) {
      val (piv, eq) = pivots[k]
      var fromKnown = 0
      var fromPivots = 0

      // What each point in the pivot's expression stands for now, and the expression with those put in.
      val before = expression(piv, eq)
      val resolveTerms = mutableListOf<ResolveTerm>()
      val pluggedTerms = mutableListOf<Pair<String, Rational>>()
      for ((v, c) in eq.coeffs) {
        val known = solved[v]
        val expr = pivotExprs[v]
        val term = when {
          known != null -> ResolveTerm(v, TermKind.KNOWN, "(${fmt(known.first)}, ${fmt(known.second)})")
          expr != null -> ResolveTerm(v, TermKind.PIVOT, "[${expression(v, expr).substringAfter(" = ")}]")
          else -> ResolveTerm(v, TermKind.UNKNOWN, v)
        }
        resolveTerms += term
        pluggedTerms += term.value to -c
      }
      val constant = if (!eq.rx.isZero || !eq.ry.isZero) "(${fmt(eq.rx)}, ${fmt(eq.ry)})" else null
      val plugged = "$piv = " + terms(pluggedTerms, constant).ifEmpty { "(0, 0)" }

      for (v in eq.coeffs.keys.toList()) {
        val known = solved[v]
        if (known != null) {
          val factor = eq.coeffs.remove(v)!!
          eq.rx -= factor * known.first
          eq.ry -= factor * known.second
          fromKnown++
        } else {
          val expr = pivotExprs[v] ?: continue
          val factor = eq.coeffs.remove(v)!!
          eq.subtractScaled(expr.coeffs, factor)
          eq.rx -= factor * expr.rx
          eq.ry -= factor * expr.ry
          fromPivots++
        }
      }
      newFrame(
        Resolve(
          number = pivots.size - k,
          variable = piv,
          source = eq.source,
          fromKnown = fromKnown,
          fromPivots = fromPivots,
          remaining = eq.coeffs.keys.toList(),
          before = before,
          terms = resolveTerms,
          plugged = plugged,
          after = expression(piv, eq),
        ),
      )
      resolvedAt[eq.source] = frames.lastIndex
      changedIn.last() += eq.source
      if (eq.coeffs.isEmpty()) {
        solved[piv] = eq.rx to eq.ry
        found(piv, eq.rx to eq.ry, eq.source)
        resolvedOk[eq.source] = true
      } else {
        pivotExprs[piv] = eq
      }
      tally()
    }
    newFrame(Done)
    pivotCount = pivots.size
  }

  private val passCount = frames.count { it is Pass }
  private val pivotStart = frames.indexOfFirst { it is Pivot }
  private val resolveStart = frames.indexOfFirst { it is Resolve }
  private val doneFrame = frames.lastIndex

  /** Pivots taken by the end of each frame. */
  private val pivotsBy = IntArray(frames.size).also { a ->
    var c = 0
    frames.forEachIndexed { i, f ->
      if (f is Pivot) c++
      a[i] = c
    }
  }

  private val answer1 = runCatching { solver.solvePart1() }.getOrNull()
  private val answer2 = runCatching { solver.solvePart2() }.getOrNull()

  init {
    answer1?.let {
      check(position[PART1] == Rational.of(it.x) to Rational.of(it.y)) { "Visualization $PART1 differs from solvePart1() = $it" }
    }
    answer2?.let {
      check(position[PART2] == Rational.of(it.x) to Rational.of(it.y)) { "Visualization $PART2 differs from solvePart2() = $it" }
    }
  }

  // ---------- frames ----------

  override val frameCount: Int = frames.size

  override val phases: List<VizPhase> = buildList {
    add("Instructions" to 0)
    if (passCount > 0) add("Propagate" to 1)
    if (pivotStart >= 0) add("Pivots" to pivotStart)
    if (resolveStart >= 0) add("Back-substitute" to resolveStart)
    add("Result" to doneFrame)
  }.mapIndexed { i, (label, start) -> VizPhase("${i + 1} · $label", start) }

  override val breaks: List<VizBreak> = buildList {
    if (pivotStart >= 0) {
      add(pivotStart to "Stuck after $passCount passes · first pivot: ${(frames[pivotStart] as Pivot).variable}")
    }
    if (resolveStart >= 0) add(resolveStart to "Back-substitution begins: $pivotCount pivots, last first")
    foundAt[PART1]?.let { add(it to "Part 1 · $PART1 found at ${pt(PART1)}") }
    foundAt[PART2]?.let { add(it to "Part 2 · $PART2 found at ${pt(PART2)}") }
  }.filter { it.first > 0 }
    .groupBy({ it.first }, { it.second })
    .toSortedMap()
    .map { (step, labels) -> VizBreak(step, labels.joinToString(" · ")) }

  /**
   * Playback arrives on a break paused, and the frame animates there. Pressing Play renders it again while playing:
   * that render must not animate a second time, and moves on soon.
   */
  private val breakSteps = breaks.map { it.step }.toSet()

  private val pivotPlayback =
    if (pivotCount > 0) rampSchedule(pivotStart, pivotCount, PIVOTS_MS, PIVOT_FIRST_MS, 3, 80) else TreeMap()
  private val resolvePlayback =
    if (pivotCount > 0) rampSchedule(resolveStart, pivotCount, RESOLVE_MS, RESOLVE_FIRST_MS, 2, 80) else TreeMap()

  override fun playback(step: Int): VizTick = when {
    step in breakSteps -> VizTick(step + 1, RESUME_MS)
    step == 0 -> VizTick(1, INTRO_HOLD_MS)
    frames[step] is Pass -> VizTick(step + 1, PASS_MS)
    else -> pivotPlayback.tickFor(step) ?: resolvePlayback.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    style { unsafe { +CSS } }
    val anim = when {
      playing && step in breakSteps -> Anim(0)
      playing -> Anim(playback(step).delayMs)
      else -> Anim(MANUAL_MS)
    }
    // Clicking a point on the map or a row of the table shows its equations in #d7-detail.
    div(classes = "space-y-4") {
      attributes["onclick"] = "const e=event.target.closest('[data-p],[data-v]');if(e)d7show(e.dataset.p||e.dataset.v)"
      when (val f = frames[step]) {
        Intro -> intro()
        is Pass -> passFrame(step, f, anim)
        is Pivot -> pivotFrame(step, f, anim)
        is Resolve -> resolveFrame(step, f, anim)
        Done -> done()
      }
    }
    // The selected point stays selected from frame to frame: each frame asks for its details as of that frame.
    script {
      unsafe {
        +"window.d7base='$DETAIL_URL&step=$step';"
        +"window.d7show=function(p){window.d7sel=p;"
        +"htmx.ajax('GET',window.d7base+'&key='+encodeURIComponent(p),{target:'#d7-detail',swap:'innerHTML'})};"
        +"if(window.d7sel&&document.getElementById('d7-detail'))d7show(window.d7sel);"
      }
    }
  }

  // ---------- frame views ----------

  private fun FlowContent.intro() {
    val counts = instructions.groupingBy { it.kind }.eachCount()
    narrative {
      +"The input has $m instructions about $varCount named points: ${counts[Kind.AT] ?: 0} put a point at a spot, "
      +"${counts[Kind.BETWEEN] ?: 0} put one halfway between two others, ${counts[Kind.FROM] ?: 0} put one at an offset "
      +"from another. Each is a linear equation on the points' x and y. "
      +"Part 1 wants $PART1, part 2 wants $PART2."
    }
    mapAndTable(0, Anim(0), highlight = null, pinned = emptyList(), "map (nothing known yet)", "points · location (none known yet)")
    stats(0)
    boardBlock(0, Anim(0), emptyList(), "instructions, in input order")
  }

  private fun FlowContent.passFrame(step: Int, p: Pass, anim: Anim) {
    val fresh = solvedIn[step]
    val confirms = changedIn[step].count { outcome[it] == Outcome.CONFIRMED }
    narrative {
      +"Pass ${p.number}: every equation with one unknown point left gives that point. "
      +"Equations go in input order, so a point found early in a pass already helps the equations after it. "
      +"${fresh.size} new ${plural(fresh.size, "point")}"
      fresh.firstOrNull()?.let { v ->
        +", for example "
        instruction(foundBy.getValue(v))
        +" gives "
        span(classes = "text-sky-300") { +"$v = ${pt(v)}" }
      }
      +". "
      if (confirms > 0) span(classes = "text-slate-400") { +"$confirms ${plural(confirms, "instruction")} only confirm points already known. " }
      partsFound(fresh)
    }
    mapAndTable(step, anim, highlight = null, pinned = fresh, "map · pass ${p.number}", "points · location · found this pass first")
    stats(step)
    boardBlock(step, anim, emptyList(), "instructions · ${fresh.size} solved this pass")
  }

  private fun FlowContent.pivotFrame(step: Int, p: Pivot, anim: Anim) {
    val fresh = solvedIn[step]
    narrative {
      if (p.number == 1) +"Stuck: no equation left has a single unknown point. "
      +"Pivot ${p.number} of $pivotCount: of the ${p.activeCount} equations left, ${p.tiedCount} have the fewest "
      +"unknowns (${p.minUnknowns}); the first, "
      instruction(p.source)
      +", is picked. ${p.variable} is in the fewest equations, so it is rewritten as "
      span(classes = "font-mono text-violet-300") { +p.equation }
      +" and substituted into ${p.into.size} ${plural(p.into.size, "equation")}. "
      if (fresh.isEmpty()) {
        span(classes = "text-slate-400") { +"No point is freed yet." }
      } else {
        +"That frees ${fresh.size} ${plural(fresh.size, "point")}: "
        span(classes = "text-sky-300") { +(fresh.take(6).joinToString(", ") + if (fresh.size > 6) ", …" else "") }
        +". "
      }
      partsFound(fresh)
    }
    val rings = listOf(p.source to WHITE) + p.into.map { it to SKY }
    val tableTitle = "points · location" + if (fresh.isEmpty()) "" else " · freed by this pivot first"
    mapAndTable(step, anim, highlight = null, pinned = fresh, "map · pivot ${p.number}", tableTitle)
    stats(step)
    boardBlock(step, anim, rings, "instructions · pivot (white) and where it goes (blue)")
    pivotEquations(p, anim)
  }

  /** The equations the pivot is picked from, and the pivot substituted into the equations that use it. */
  private fun FlowContent.pivotEquations(p: Pivot, anim: Anim) {
    div(classes = "grid gap-3 md:grid-cols-2 font-mono text-xs") {
      div(classes = EQ_CARD) {
        eqTitle("1 · pick · fewest unknowns (${p.minUnknowns}) among ${p.activeCount} equations")
        for ((source, text) in p.candidates) {
          val chosen = source == p.source
          div(classes = "flex gap-2 rounded px-1.5 py-0.5 " + if (chosen) "bg-violet-500/20 text-violet-100" else "text-slate-400") {
            span(classes = "w-10 shrink-0 text-right " + if (chosen) "text-violet-300" else "text-slate-600") { +"#${source + 1}" }
            span(classes = "break-all") { +text }
            if (chosen) span(classes = "ml-auto shrink-0 text-violet-300") { +"picked" }
          }
        }
        if (p.tiedCount > p.candidates.size) {
          div(classes = "px-1.5 text-slate-600") { +"… ${p.tiedCount - p.candidates.size} more with ${p.minUnknowns} unknowns" }
        }
        div(classes = "border-t border-slate-800 pt-1.5 text-slate-400") {
          +"equations using each unknown of #${p.source + 1}: "
          p.occurrences.forEachIndexed { i, (v, n) ->
            if (i > 0) +" · "
            span(classes = if (v == p.variable) "font-semibold text-violet-300" else "text-slate-300") { +"$v ×$n" }
          }
          span(classes = "text-violet-300") { +" → pivot ${p.variable}" }
        }
      }
      div(classes = EQ_CARD) {
        if (anim.on) {
          classes = classes + "d7-show"
          style = "--t:${anim.at(.15)}ms;--d:${anim.at(.25).coerceAtLeast(80)}ms"
        }
        eqTitle("2 · substitute into ${p.into.size} ${plural(p.into.size, "equation")}")
        div(classes = "rounded bg-violet-500/10 px-1.5 py-1 text-violet-200 space-y-0.5") {
          div(classes = "break-all") { +"#${p.source + 1}  ${p.pivotEquation}" }
          div(classes = "break-all font-semibold") { +"⇒ ${p.equation}" }
        }
        for (s in p.substitutions) {
          div(classes = "space-y-0.5 px-1.5") {
            div(classes = "flex gap-2 text-slate-500") {
              span(classes = "w-10 shrink-0 text-right text-slate-600") { +"#${s.source + 1}" }
              span(classes = "break-all") { +s.before }
            }
            div(classes = "flex gap-2 text-slate-100") {
              span(classes = "w-10 shrink-0 text-right text-sky-400") { +"→" }
              span(classes = "break-all") { +s.after }
              when (s.left) {
                0 -> span(classes = "ml-auto shrink-0 text-emerald-400") { +"no unknowns left" }
                1 -> span(classes = "ml-auto shrink-0 text-sky-300") { +"1 unknown left" }
                else -> {}
              }
            }
          }
        }
        if (p.into.size > p.substitutions.size) {
          div(classes = "px-1.5 text-slate-600") { +"… ${p.into.size - p.substitutions.size} more" }
        }
        if (p.into.isEmpty()) div(classes = "px-1.5 text-slate-500") { +"No other equation uses ${p.variable}." }
      }
    }
  }

  private fun FlowContent.eqTitle(text: String) {
    div(classes = "pb-1 font-sans text-[11px] uppercase tracking-wider text-slate-500") { +text }
  }

  private fun FlowContent.resolveFrame(step: Int, r: Resolve, anim: Anim) {
    narrative {
      +"Back-substitution ${r.number} of $pivotCount, last pivot first: ${r.variable}, from "
      instruction(r.source)
      +". Plug in ${r.fromKnown} known ${plural(r.fromKnown, "point")} and ${r.fromPivots} pivot "
      +"${plural(r.fromPivots, "expression")} resolved before it. "
      if (r.remaining.isEmpty()) {
        +"Nothing unknown is left: "
        span(classes = "font-semibold text-violet-300") { +"${r.variable} = ${pt(r.variable)}" }
        +". "
      } else {
        span(classes = "text-slate-400") {
          +"It still depends on ${r.remaining.take(4).joinToString(", ")}${if (r.remaining.size > 4) ", …" else ""}, "
          +"so ${r.variable} stays unknown."
        }
      }
      partsFound(solvedIn[step])
    }
    val highlight = r.variable.takeIf { r.remaining.isEmpty() }
    mapAndTable(step, anim, highlight, pinned = listOf(r.variable), "map · back-substitution", "points · location so far")
    stats(step)
    boardBlock(step, anim, listOf(r.source to WHITE), "instructions · pivot being resolved")
    resolveEquation(r, anim)
  }

  /** The pivot expression being resolved: as the pivot left it, what each point in it is now, plugged in, the result. */
  private fun FlowContent.resolveEquation(r: Resolve, anim: Anim) {
    div(classes = "$EQ_CARD font-mono text-xs") {
      eqTitle("resolve ${r.variable} · pivot ${pivotCount - r.number + 1}, from #${r.source + 1}")
      div(classes = "flex gap-2 px-1.5 text-slate-400") {
        span(classes = "w-20 shrink-0 font-sans text-[11px] text-slate-500") { +"pivot left" }
        span(classes = "break-all") { +r.before }
      }
      for (t in r.terms) {
        div(classes = "flex gap-2 px-1.5") {
          span(classes = "w-20 shrink-0") {}
          span(
            classes = "break-all " + when (t.kind) {
              TermKind.KNOWN -> "text-sky-200"
              TermKind.PIVOT -> "text-violet-200"
              TermKind.UNKNOWN -> "text-slate-500"
            },
          ) {
            if (t.kind == TermKind.UNKNOWN) +t.variable else +"${t.variable} = ${t.value}"
          }
          span(classes = "ml-auto shrink-0 font-sans text-[11px] text-slate-500") {
            +when (t.kind) {
              TermKind.KNOWN -> "known point"
              TermKind.PIVOT -> "pivot resolved before"
              TermKind.UNKNOWN -> "unknown · stays"
            }
          }
        }
      }
      if (r.terms.size > MAX_TERMS) div(classes = "px-1.5 text-slate-600") { +"… plugged in below up to $MAX_TERMS terms" }
      div(classes = "flex gap-2 px-1.5 text-slate-200") {
        span(classes = "w-20 shrink-0 font-sans text-[11px] text-slate-500") { +"plug in" }
        span(classes = "break-all") { +r.plugged }
      }
      div(classes = "flex gap-2 rounded px-1.5 py-1 " + if (r.remaining.isEmpty()) "bg-violet-500/15 text-violet-100" else "bg-slate-800/60 text-slate-400") {
        if (anim.on) {
          classes = classes + "d7-show"
          style = "--t:${anim.at(.4)}ms;--d:${anim.at(.25).coerceAtLeast(80)}ms"
        }
        span(classes = "w-20 shrink-0 font-sans text-[11px] " + if (r.remaining.isEmpty()) "text-violet-300" else "text-slate-500") {
          +if (r.remaining.isEmpty()) "resolved" else "still unknown"
        }
        span(classes = "break-all font-semibold") { +"⇒ ${r.after}" }
      }
    }
  }

  /** The instruction board as it stands after frame [f], as a strip under the map and table. */
  private fun FlowContent.boardBlock(f: Int, anim: Anim, rings: List<Pair<Int, String>>, title: String) {
    div(classes = "space-y-1") {
      div(classes = "text-[11px] uppercase tracking-wider text-slate-500") { +title }
      div(classes = "rounded-md bg-slate-950/60 p-2") { unsafe { +drawBoard(f, anim, rings).render() } }
      boardLegend()
    }
  }

  /** The map without the board, beside the point table as it stands after frame [f], [pinned] first. */
  private fun FlowContent.mapAndTable(f: Int, anim: Anim, highlight: String?, pinned: List<String>, left: String, right: String) {
    div(classes = "space-y-1") {
      div(classes = "flex text-[11px] uppercase tracking-wider text-slate-500") {
        span { style = "width:${(100 * MAP_W / (MAP_W + TABLE_W)).f()}%"; +left }
        span { +right }
      }
      div(classes = "flex gap-2 rounded-md bg-slate-950/60 p-2") {
        div(classes = "min-w-0") {
          style = "flex:${MAP_W.f()} 1 0"
          unsafe { +draw(f, anim, highlight = highlight).render() }
        }
        // The table takes the map's height and scrolls inside it.
        div(classes = "relative min-w-0") {
          style = "flex:${TABLE_W.f()} 1 0;min-height:16rem"
          div(classes = "absolute inset-0") { pointTable(f, pinned) }
        }
      }
      legend()
      detailSlot()
    }
  }

  private fun FlowContent.done() {
    val known = position.size
    narrative {
      +"Done: $known of $varCount points have exact positions. "
      if (known < varCount) {
        +"The other ${varCount - known} only appear in equations that never pin them down, so they stay unknown."
      }
    }
    mapAndTable(doneFrame, Anim(0), highlight = null, pinned = emptyList(), "map · every point found", "points · location")
    stats(doneFrame)
    boardBlock(doneFrame, Anim(0), emptyList(), "instructions · final outcome")
    div(classes = "flex flex-wrap gap-3") {
      answer("solvePart1() · $PART1", answer1?.let { "${it.x},${it.y}" } ?: "unresolved")
      answer("solvePart2() · $PART2", answer2?.let { "${it.x},${it.y}" } ?: "unresolved")
    }
  }

  /**
   * Every point and where it is after frame [f]: [pinned] and the answers first, then known points by name, then the
   * ones not known (yet).
   */
  private fun FlowContent.pointTable(f: Int, pinned: List<String>) {
    fun knownBy(v: String) = (foundAt[v] ?: Int.MAX_VALUE) <= f
    val pinnedSet = pinned.toSet()
    val top = (pinned + PART1 + PART2).distinct().filter { it in allVars }
    val rows = top + allVars.filter { it !in top }.sortedWith(compareBy({ !knownBy(it) }, { it }))
    div(classes = "flex h-full flex-col gap-1.5") {
      input(type = InputType.search, classes = "w-full rounded border border-slate-700 bg-slate-950 px-2 py-1 font-mono text-xs text-slate-200") {
        placeholder = "filter points…"
        attributes["oninput"] =
          "const q=this.value.trim().toUpperCase();" +
            "this.parentElement.querySelectorAll('tbody tr').forEach(r=>r.hidden=!!q&&!r.dataset.v.includes(q))"
      }
      div(classes = "min-h-0 flex-1 overflow-auto rounded border border-slate-800") {
        table(classes = "w-full font-mono text-xs [&_td]:px-2 [&_td]:py-0.5 [&_th]:px-2 [&_th]:py-1") {
          thead(classes = "sticky top-0 bg-slate-900 text-left text-[11px] text-slate-500") {
            tr {
              th { +"point" }
              th(classes = "text-right") { +"x" }
              th(classes = "text-right") { +"y" }
              th { +"found" }
              th(classes = "text-right") { +"by" }
            }
          }
          tbody(classes = "text-slate-300") {
            for (v in rows) {
              val p = position[v]?.takeIf { knownBy(v) }
              val mark = when (v) {
                in pinnedSet -> "bg-violet-500/20 text-violet-100"
                PART1 -> "bg-rose-500/10 text-rose-200"
                PART2 -> "bg-emerald-500/10 text-emerald-200"
                else -> "hover:bg-slate-800/60"
              }
              tr(classes = if (p == null && v !in pinnedSet) "text-slate-600" else mark) {
                attributes["data-v"] = v
                td {
                  if (p != null) span(classes = "mr-1.5 inline-block h-2 w-2 rounded-full") { style = "background:${pointColor(v)}" }
                  +v
                }
                if (p == null) {
                  td(classes = "text-right") { +"–" }
                  td(classes = "text-right") { +"–" }
                  td { +if (f >= doneFrame || (failedAt[v] ?: Int.MAX_VALUE) <= f) "never pinned down" else "not yet" }
                  td {}
                } else {
                  td(classes = "text-right") { +fmt(p.first) }
                  td(classes = "text-right") { +fmt(p.second) }
                  td(classes = "text-slate-500") { +howFound(v) }
                  td(classes = "text-right text-slate-500") { +"#${foundBy.getValue(v) + 1}" }
                }
              }
            }
          }
        }
      }
    }
  }

  /** Frame where a pivot's back-substitution left it unknown, so it is never pinned down. */
  private val failedAt: Map<String, Int> = frames.withIndex()
    .mapNotNull { (i, f) -> (f as? Resolve)?.takeIf { it.remaining.isNotEmpty() }?.let { it.variable to i } }
    .toMap()

  /** Where a clicked point's equations show; empty until a point is clicked. */
  private fun FlowContent.detailSlot() {
    div {
      id = "d7-detail"
    }
  }

  /** Instructions that name each point, in input order. */
  private val mentions: Map<String, List<Int>> = buildMap<String, MutableList<Int>> {
    instructions.forEachIndexed { i, ins -> for (v in ins.points.distinct()) getOrPut(v) { mutableListOf() } += i }
  }

  /** The back-substitution frame of each pivot point. */
  private val resolveFrameOf: Map<String, Int> =
    frames.withIndex().mapNotNull { (i, f) -> (f as? Resolve)?.let { it.variable to i } }.toMap()

  private fun knownAt(v: String, f: Int) = (foundAt[v] ?: Int.MAX_VALUE) <= f

  /**
   * A clicked point as of frame [step]: where it is and how it was found, its back-substitution if done by then, and
   * every instruction naming it, each solved for it with the points known by then plugged in.
   */
  override fun FlowContent.renderDetail(step: Int, key: String) {
    val v = key.trim().uppercase()
    val f = step.coerceIn(0, doneFrame)
    if (v !in allVars) {
      p(classes = "text-sm text-slate-400") { +"No point named $key." }
      return
    }
    val known = knownAt(v, f)
    val gaveIt = foundBy[v]?.takeIf { known }
    div(classes = "$EQ_CARD font-mono text-xs") {
      div(classes = "flex flex-wrap items-baseline gap-x-3 pb-1") {
        span(classes = "text-sm font-semibold text-slate-100") { +v }
        if (known) {
          span(classes = "text-sm text-sky-300") { +pt(v) }
          span(classes = "text-slate-500") { +"${howFound(v)} · by #${foundBy.getValue(v) + 1}" }
        } else {
          span(classes = "text-slate-500") {
            +if ((resolveFrameOf[v] ?: Int.MAX_VALUE) <= f || f >= doneFrame) "never pinned down" else "not known yet"
          }
        }
        button(classes = "ml-auto font-sans text-[11px] text-slate-500 hover:text-slate-300") {
          attributes["onclick"] = "event.stopPropagation();window.d7sel=null;document.getElementById('d7-detail').innerHTML=''"
          +"close"
        }
      }
      val rf = resolveFrameOf[v]
      if (rf != null && rf <= f) {
        val r = frames[rf] as Resolve
        eqTitle("back-substitution ${r.number} · pivot ${pivotCount - r.number + 1}")
        eqRow("pivot left", r.before, "text-slate-400")
        eqRow("plug in", r.plugged, "text-slate-200")
        eqRow(if (r.remaining.isEmpty()) "resolved" else "still unknown", "⇒ ${r.after}", "font-semibold text-violet-200")
      }
      val list = mentions[v].orEmpty().sortedBy { if (it == gaveIt) -1 else it }
      eqTitle("${list.size} ${plural(list.size, "instruction")} with $v")
      for (i in list.take(MENTIONS_SHOWN)) instructionEquation(i, v, f, gave = i == gaveIt)
      if (list.size > MENTIONS_SHOWN) div(classes = "px-1.5 text-slate-600") { +"… ${list.size - MENTIONS_SHOWN} more" }
    }
  }

  private fun FlowContent.eqRow(label: String, text: String, tone: String) {
    div(classes = "flex gap-2 px-1.5") {
      span(classes = "w-20 shrink-0 font-sans text-[11px] text-slate-500") { +label }
      span(classes = "break-all $tone") { +text }
    }
  }

  /** Instruction [i] as an equation, solved for [v], then with the points known by frame [f] plugged in. */
  private fun FlowContent.instructionEquation(i: Int, v: String, f: Int, gave: Boolean) {
    val eq = instructions[i].toEq(i)
    div(classes = "space-y-0.5 rounded px-1.5 py-1 " + if (gave) "bg-sky-500/10" else "") {
      div(classes = "flex gap-2") {
        span(classes = "w-20 shrink-0 text-slate-500") { +"#${i + 1}" }
        span(classes = "break-all text-slate-100") { +"“${instructions[i].text}”" }
        if (gave) span(classes = "ml-auto shrink-0 font-sans text-[11px] text-sky-300") { +"gave it" }
      }
      eqRow("equation", equationText(eq), "text-slate-400")
      val cv = eq.coeffs.remove(v) ?: return@div
      for (e in eq.coeffs.entries) e.setValue(e.value / cv)
      eq.rx /= cv
      eq.ry /= cv
      if (eq.coeffs.isNotEmpty() || cv != Rational.ONE) eqRow("for $v", expression(v, eq), "text-violet-200")
      if (eq.coeffs.isEmpty()) return@div
      val constant = if (!eq.rx.isZero || !eq.ry.isZero) "(${fmt(eq.rx)}, ${fmt(eq.ry)})" else null
      val plugged = eq.coeffs.map { (k, c) -> (if (knownAt(k, f)) pt(k) else k) to -c }
      if (eq.coeffs.keys.any { knownAt(it, f) }) eqRow("plug in", "$v = " + terms(plugged, constant), "text-slate-200")
      if (eq.coeffs.keys.all { knownAt(it, f) }) {
        var x = eq.rx
        var y = eq.ry
        for ((k, c) in eq.coeffs) {
          val (kx, ky) = position.getValue(k)
          x -= c * kx
          y -= c * ky
        }
        eqRow("", "⇒ $v = (${fmt(x)}, ${fmt(y)})", "font-semibold text-sky-200")
      } else {
        val missing = eq.coeffs.keys.filter { !knownAt(it, f) }
        eqRow("", "needs ${missing.joinToString(", ")} (not known yet)", "text-slate-500")
      }
    }
  }

  private fun howFound(v: String): String = when (val f = frames[foundAt.getValue(v)]) {
    is Pass -> "pass ${f.number}"
    is Pivot -> "after pivot ${f.number}"
    is Resolve -> "back-sub ${f.number}"
    else -> "–"
  }

  private fun P.instruction(i: Int) {
    span(classes = "font-mono text-slate-100") { +"#${i + 1} “${instructions[i].text}”" }
  }

  private fun P.partsFound(fresh: List<String>) {
    for ((v, part) in listOf(PART1 to 1, PART2 to 2)) {
      if (v in fresh) span(classes = "font-semibold text-amber-300") { +"Part $part: $v = ${pt(v)}. " }
    }
  }

  private fun FlowContent.stats(step: Int) {
    statLine {
      span { +"known "; span(classes = "text-sky-300") { +"${knownAfter[step]}" }; +" / $varCount" }
      span { +"equations left "; span(classes = "text-sky-300") { +"${activeAfter[step]}" } }
      span { +"passes $passCount" }
      span { +"pivots "; span(classes = "text-violet-300") { +"${pivotsBy[step]}" }; +" / $pivotCount" }
      if (resolveStart in 0..step) span { +"resolved ${step - resolveStart + 1 - if (step == doneFrame) 1 else 0} / $pivotCount" }
    }
  }

  // ---------- drawing ----------

  private fun Rational.toDouble(): Double = num.toDouble() / den.toDouble()

  private val dx = HashMap<String, Double>()
  private val dy = HashMap<String, Double>()

  private val minX: Double
  private val minY: Double
  private val scale: Double
  private val mapH: Double
  private val offX: Double
  private val offY: Double

  init {
    val xs = position.values.map { it.first.toDouble() }.ifEmpty { listOf(0.0) }
    val ys = position.values.map { it.second.toDouble() }.ifEmpty { listOf(0.0) }
    minX = xs.min()
    minY = ys.min()
    val spanX = maxOf(xs.max() - minX, 1.0)
    val spanY = maxOf(ys.max() - minY, 1.0)
    scale = minOf((MAP_W - 2 * PAD) / spanX, (MAP_MAX_H - 2 * PAD) / spanY)
    mapH = maxOf(MAP_MIN_H, spanY * scale + 2 * PAD)
    offX = (MAP_W - spanX * scale) / 2
    offY = TOP + (mapH - spanY * scale) / 2
    for ((v, p) in position) {
      dx[v] = offX + (p.first.toDouble() - minX) * scale
      dy[v] = offY + (p.second.toDouble() - minY) * scale
    }
  }

  /** Board layout: the largest square cells that fit [m] instructions in a strip under the map and table. */
  private val boardCols: Int
  private val cell: Double

  init {
    var bestCols = 1
    var best = 0.0
    for (c in 1..m) {
      val rows = (m + c - 1) / c
      val s = minOf(BOARD_W / c, BOARD_H / rows)
      if (s > best) {
        best = s
        bestCols = c
      }
    }
    boardCols = bestCols
    cell = best
  }

  private val height = TOP + mapH + 4
  private val boardW = boardCols * cell
  private val boardH = ((m + boardCols - 1) / boardCols) * cell

  private fun cellX(i: Int) = (i % boardCols) * cell
  private fun cellY(i: Int) = (i / boardCols) * cell

  /** Frame where every point an instruction names is known, so its link can be drawn; -1 if never. */
  private val linkFrame = IntArray(m) { i ->
    val ins = instructions[i]
    if (ins.kind == Kind.AT) -1 else ins.points.maxOf { foundAt[it] ?: Int.MAX_VALUE }.takeIf { it != Int.MAX_VALUE } ?: -1
  }

  private fun linkPath(i: Int): String {
    val ins = instructions[i]
    val (a, b) = if (ins.kind == Kind.FROM) ins.refs[0] to ins.variable else ins.refs[0] to ins.refs[1]
    return "M${dx.getValue(a).f()} ${dy.getValue(a).f()}L${dx.getValue(b).f()} ${dy.getValue(b).f()}"
  }

  private fun passColor(p: Int): String = "hsl(${45 + 110 * (p - 1) / maxOf(1, passCount - 1)},85%,60%)"

  private fun pointColor(v: String): String = when (val f = frames[foundAt.getValue(v)]) {
    is Pass -> passColor(f.number)
    is Pivot -> SKY
    is Resolve -> VIOLET
    else -> AMBER
  }

  private fun cellColor(i: Int, f: Int): String = when {
    resolvedAt[i] in 0..f -> if (resolvedOk[i]) VIOLET else UNRESOLVED
    retiredAt[i] in 0..f -> when (outcome[i]!!) {
      Outcome.SOLVED -> pointColor(solvedVar[i]!!)
      Outcome.CONFIRMED -> CONFIRMED
      Outcome.PIVOT -> PIVOT
    }

    else -> PENDING
  }

  /**
   * Where a point found in frame [f] flies in from: the middle of the other points its instruction names that were
   * known before it. Null if there are none; then it pops in where it is.
   */
  private fun sourceOf(v: String, f: Int, order: Map<String, Int>): Pair<Double, Double>? {
    val k = order.getValue(v)
    val others = instructions[foundBy.getValue(v)].points.filter { it != v }.distinct().filter {
      val at = foundAt[it] ?: return@filter false
      at < f || (at == f && order.getValue(it) < k)
    }
    if (others.isEmpty()) return null
    return others.sumOf { dx.getValue(it) } / others.size to others.sumOf { dy.getValue(it) } / others.size
  }

  /** The map as it stands after frame [f]; what changes in [f] animates. [highlight] rings one more point. */
  private fun draw(f: Int, anim: Anim, highlight: String? = null): Canvas {
    val svg = Canvas(board = false)
    svg.mapBox()

    // Links: settled ones faint, this frame's ones appearing once their points have landed.
    val settled = StringBuilder()
    val fresh = StringBuilder()
    for (i in 0 until m) {
      val lf = linkFrame[i]
      if (lf in 0 until f) settled.append(linkPath(i)) else if (lf == f && f > 0) fresh.append(linkPath(i))
    }
    svg.path(settled, "#94a3b8", .16, .6)
    svg.path(fresh, "#e2e8f0", .5, .8, anim.attrs("d7-show", anim.at(.55), anim.at(.25)))

    val freshPoints = solvedIn[f]
    val order = freshPoints.withIndex().associate { it.value to it.index }
    for (v in solveOrder) {
      if (foundAt.getValue(v) > f) break
      val x = dx.getValue(v)
      val y = dy.getValue(v)
      val k = order[v]
      val extra = if (k == null) "" else {
        val t = anim.at(.05 + .45 * k / maxOf(1, freshPoints.size - 1))
        val src = sourceOf(v, f, order)
        if (src == null) anim.attrs("d7-pop", t, anim.at(.3))
        else anim.attrs("d7-fly", t, anim.at(.35), src.first - x, src.second - y)
      }
      svg.dot(x, y, pointColor(v), if (k != null) 2.8 else 2.0, extra, name = v)
    }

    // The answers, once found, and the point this frame is about.
    val settle = anim.attrs("d7-show", anim.at(.75), anim.at(.2))
    for ((v, color) in listOf(PART1 to ROSE, PART2 to EMERALD) + listOfNotNull(highlight?.let { it to WHITE })) {
      val at = foundAt[v] ?: continue
      if (at > f) continue
      val x = dx.getValue(v)
      val y = dy.getValue(v)
      val extra = if (at == f) settle else ""
      svg.ring(x, y, color, 5.5, 1.6, extra)
      svg.label(x, y, v, color, extra)
    }

    return svg
  }

  /** The instruction board after frame [f]; cells changing in [f] fill in. [rings] outline instruction cells. */
  private fun drawBoard(f: Int, anim: Anim, rings: List<Pair<Int, String>>): Canvas {
    val svg = Canvas(board = true)
    val changed = changedIn[f].withIndex().associate { it.value to it.index }
    for (i in 0 until m) {
      val k = changed[i]
      val extra = if (k == null) "" else {
        val from = if (resolvedAt[i] == f) PIVOT else PENDING
        anim.attrs("d7-fill", anim.at(.05 + .45 * k / maxOf(1, changed.size - 1)), anim.at(.3), from = from)
      }
      svg.cell(i, cellColor(i, f), extra)
    }
    val ringIn = anim.attrs("d7-show", anim.at(.05), anim.at(.2))
    for ((i, color) in rings.asReversed()) svg.cellRing(i, color, if (color == WHITE) 1.4 else .8, ringIn)
    return svg
  }

  /** An SVG of the map, or with [board] of the instruction board. */
  private inner class Canvas(val board: Boolean) {
    val sb = StringBuilder(120_000)

    fun mapBox() {
      sb.append("""<rect x="0" y="$TOP" width="$MAP_W" height="${mapH.f()}" fill="none" stroke="#1e293b" stroke-width=".8" rx="3"/>""")
      if (position.isEmpty()) return
      val maxX = minX + (MAP_W - 2 * offX) / scale
      val maxY = minY + (TOP + mapH - offY - (offY - TOP)) / scale
      text(4.0, TOP + 9.0, "${num(minX)},${num(minY)}", "start")
      text(MAP_W - 4, TOP + mapH - 4, "${num(maxX)},${num(maxY)}", "end")
    }

    /** A point; with [name] it can be clicked to show that point's equations. */
    fun dot(x: Double, y: Double, fill: String, r: Double, extra: String = "", name: String? = null) {
      val data = if (name != null) """ data-p="${escape(name)}"""" else ""
      sb.append("""<circle cx="${x.f()}" cy="${y.f()}" r="$r" fill="$fill"$data$extra/>""")
    }

    fun ring(x: Double, y: Double, color: String, r: Double, stroke: Double, extra: String = "") {
      sb.append("""<circle cx="${x.f()}" cy="${y.f()}" r="$r" fill="none" stroke="$color" stroke-width="$stroke"$extra/>""")
    }

    fun cell(i: Int, fill: String, extra: String = "") {
      val inset = cell * .1
      val size = cell - 2 * inset
      sb.append(
        """<rect x="${(cellX(i) + inset).f()}" y="${(cellY(i) + inset).f()}" width="${size.f()}" height="${size.f()}" """ +
          """rx="1" fill="$fill"$extra/>""",
      )
    }

    fun cellRing(i: Int, color: String, stroke: Double, extra: String = "") {
      sb.append(
        """<rect x="${(cellX(i) - .3).f()}" y="${(cellY(i) - .3).f()}" width="${(cell + .6).f()}" height="${(cell + .6).f()}" """ +
          """rx="1.5" fill="none" stroke="$color" stroke-width="$stroke"$extra/>""",
      )
    }

    fun path(d: CharSequence, color: String, opacity: Double, stroke: Double, extra: String = "") {
      if (d.isEmpty()) return
      sb.append("""<path d="$d" fill="none" stroke="$color" stroke-opacity="$opacity" stroke-width="$stroke"$extra/>""")
    }

    fun label(x: Double, y: Double, text: String, color: String, extra: String = "") {
      val ly = if (y - 8 < TOP + 6) y + 14 else y - 8
      val anchor = when {
        x < 30 -> "start"
        x > MAP_W - 30 -> "end"
        else -> "middle"
      }
      sb.append(
        """<text x="${x.f()}" y="${ly.f()}" font-size="9" font-family="ui-monospace,monospace" text-anchor="$anchor" """ +
          """fill="$color" stroke="#0f172a" stroke-width="3" paint-order="stroke"$extra>${escape(text)}</text>""",
      )
    }

    fun text(x: Double, y: Double, text: String, anchor: String) {
      sb.append(
        """<text x="${x.f()}" y="${y.f()}" font-size="7" font-family="ui-monospace,monospace" text-anchor="$anchor" """ +
          """fill="#475569">${escape(text)}</text>""",
      )
    }

    fun render(): String {
      val box = if (board) "-1 -1 ${(boardW + 2).f()} ${(boardH + 2).f()}" else "0 0 ${MAP_W.f()} ${height.f()}"
      return """<svg viewBox="$box" class="h-auto w-full" style="max-height:72vh" role="img">$sb</svg>"""
    }
  }

  /** Colors key for the map and table. */
  private fun FlowContent.legend() {
    div(classes = "flex flex-wrap gap-x-4 gap-y-1 pt-1 text-[11px] text-slate-400") {
      swatch("background:linear-gradient(90deg,${passColor(1)},${passColor(maxOf(1, passCount))})", "found in pass 1 → $passCount")
      swatch("background:$SKY", "found after a pivot")
      swatch("background:$VIOLET", "found by back-substitution")
      swatch("border:1.5px solid $ROSE;border-radius:9999px", PART1)
      swatch("border:1.5px solid $EMERALD;border-radius:9999px", PART2)
    }
  }

  /** Colors key for the instruction board: solved cells take their point's color. */
  private fun FlowContent.boardLegend() {
    div(classes = "flex flex-wrap gap-x-4 gap-y-1 pt-1 text-[11px] text-slate-400") {
      swatch("background:linear-gradient(90deg,${passColor(1)},$SKY,$VIOLET)", "solved a point (its color)")
      swatch("background:$PENDING", "instruction not used yet")
      swatch("background:$CONFIRMED", "only confirms known points")
      swatch("background:$PIVOT", "pivot")
      swatch("background:$UNRESOLVED", "pivot never resolved")
    }
  }

  private fun FlowContent.swatch(css: String, label: String) {
    span(classes = "inline-flex items-center gap-1.5") {
      span(classes = "inline-block h-2.5 w-2.5 rounded-sm") { style = css }
      +label
    }
  }

  // ---------- building blocks ----------

  /** Animation timing for a frame on screen for [budget] ms; frames under [MIN_ANIM_MS] do not animate. */
  private class Anim(val budget: Long) {
    val on = budget >= MIN_ANIM_MS
    fun at(fraction: Double): Long = (budget * fraction).toLong()

    /** class and style attributes for an SVG element, or nothing if this frame does not animate. */
    fun attrs(cls: String, t: Long, d: Long, fx: Double = 0.0, fy: Double = 0.0, from: String? = null): String {
      if (!on) return ""
      val move = if (fx != 0.0 || fy != 0.0) ";--fx:${fx.f()}px;--fy:${fy.f()}px" else ""
      val color = if (from != null) ";--c0:$from" else ""
      return """ class="$cls" style="--t:${t}ms;--d:${d.coerceAtLeast(80)}ms$move$color""""
    }
  }

  private fun fmt(r: Rational): String = if (r.den == BigInteger.ONE) "${r.num}" else "${r.num}/${r.den}"

  private fun pt(v: String): String = position.getValue(v).let { (x, y) -> "(${fmt(x)}, ${fmt(y)})" }

  /** Signed terms like "2·A − B + 1/2·C", after [first] if given, at most [MAX_TERMS] unknowns shown. */
  private fun terms(coeffs: Collection<Pair<String, Rational>>, first: String? = null): String {
    val out = listOfNotNull(first).toMutableList()
    for ((k, c) in coeffs.take(MAX_TERMS)) {
      val negative = c.num.signum() < 0
      val mag = if (negative) -c else c
      val body = if (mag == Rational.ONE) k else "${fmt(mag)}·$k"
      out += when {
        out.isEmpty() -> if (negative) "−$body" else body
        negative -> "− $body"
        else -> "+ $body"
      }
    }
    if (coeffs.size > MAX_TERMS) out += "+ …"
    return out.joinToString(" ")
  }

  /** An equation as it stands: Σ coeff·point = (rx, ry). */
  private fun equationText(eq: Eq): String =
    terms(eq.coeffs.map { it.key to it.value }).ifEmpty { "0" } + " = (${fmt(eq.rx)}, ${fmt(eq.ry)})"

  /** [v] = the rest of a pivot equation already divided by [v]'s coefficient. */
  private fun expression(v: String, eq: Eq): String {
    val constant = if (!eq.rx.isZero || !eq.ry.isZero) "(${fmt(eq.rx)}, ${fmt(eq.ry)})" else null
    return "$v = " + terms(eq.coeffs.map { it.key to -it.value }, constant).ifEmpty { "(0, 0)" }
  }

  private fun num(d: Double): String =
    if (d == Math.rint(d)) "${d.toLong()}" else String.format(Locale.ROOT, "%.1f", d)

  private fun plural(n: Int, word: String) = if (n == 1) word else "${word}s"

  private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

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
    const val PART1 = "SHOVEL"
    const val PART2 = "X"

    const val MAP_W = 520.0
    const val MAP_MAX_H = 420.0
    const val MAP_MIN_H = 200.0
    const val PAD = 14.0
    const val TABLE_W = 380.0

    /** The instruction board strip: at most this wide and tall, in board units. */
    const val BOARD_W = 900.0
    const val BOARD_H = 190.0
    const val TOP = 4.0
    const val MAX_TERMS = 4

    /** Where a clicked point's details come from; the frame adds its step and the point. */
    const val DETAIL_URL = "/solvers/day7/viz/detail?v=all"
    const val MENTIONS_SHOWN = 8

    /** Pivot frames list this many candidate equations and substitutions; the rest are counted. */
    const val CANDIDATES_SHOWN = 6
    const val SUBSTITUTIONS_SHOWN = 6
    const val EQ_CARD = "space-y-1 rounded-md border border-slate-800 bg-slate-900/60 p-3"

    const val PENDING = "#334155"
    const val CONFIRMED = "#065f46"
    const val PIVOT = "#7c3aed"
    const val UNRESOLVED = "#3b0764"
    const val WHITE = "#f8fafc"
    const val AMBER = "#fbbf24"
    const val ROSE = "#fb7185"
    const val EMERALD = "#34d399"
    const val SKY = "#38bdf8"
    const val VIOLET = "#c4b5fd"

    const val INTRO_HOLD_MS = 3_000L
    const val PASS_MS = 2_200L

    /** Pressing Play on a break: the frame was already shown, so move on after this. */
    const val RESUME_MS = 400L

    /** Frame time when stepping by hand. */
    const val MANUAL_MS = 2_000L

    /** Pivots take about this, starting slow and speeding up; so does back-substitution. */
    const val PIVOTS_MS = 15_000L
    const val PIVOT_FIRST_MS = 2_800L
    const val RESOLVE_MS = 12_000L
    const val RESOLVE_FIRST_MS = 2_600L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /**
     * New points fly in from the points their instruction names (or pop in), new links fade in, and instruction cells
     * fill from their old color. Keyframes without an end use the element's own value.
     */
    const val CSS = """
@keyframes d7-fly { from { transform: translate(var(--fx), var(--fy)); opacity: .3; } }
.d7-fly { animation: d7-fly var(--d) ease-in-out var(--t) both; }
@keyframes d7-pop { from { transform: scale(0); } }
.d7-pop { transform-box: fill-box; transform-origin: center; animation: d7-pop var(--d) ease-out var(--t) both; }
@keyframes d7-show { from { opacity: 0; } }
.d7-show { animation: d7-show var(--d) ease-out var(--t) both; }
@keyframes d7-fill { from { fill: var(--c0, #334155); } }
.d7-fill { animation: d7-fill var(--d) ease-out var(--t) both; }
circle[data-p] { cursor: pointer; stroke: transparent; stroke-width: 6px; }
tr[data-v] { cursor: pointer; }
"""
  }
}

private fun Double.f(): String = String.format(Locale.ROOT, "%.1f", this)
