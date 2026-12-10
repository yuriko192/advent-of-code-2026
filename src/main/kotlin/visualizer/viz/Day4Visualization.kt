package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day4Solver
import java.util.TreeMap

/**
 * Day 4 walk-through of the solver's `solveLine` on one line, shown [VIEW] characters at a time: part 2 walks the
 * whole joined input ([part2]). The first frame skips the `?` at both ends of the line (`trim('?')`); the walk
 * then runs on what is left, the `input`.
 *
 * Two rows: the input, and the tester under it. The tester row shows only on the screen line being tested. For tester length k, the tester is the input's first k characters,
 * repeated until it is as long as the input. The checker walks the input from left to right:
 * - input `?`: nothing to check,
 * - tester `?`: the checker goes back to the tester slot `i mod k` and collapses it into the input character;
 *   every copy of that slot then shows the character,
 * - two different characters: length k fails, and length k + 1 is tried.
 * The first length that reaches the end is the answer.
 *
 * The walk has about a million frames, so frames are not objects: each is a (kind, position) pair in flat arrays,
 * and the tester at any position is rebuilt from the trial's few collapses.
 *
 * Playback skims the whole walk in about [TOTAL_MS], and pauses on the first collapse of a `?`.
 */
class Day4Visualization(
  /** The line as the solver gets it, before `trim('?')`. */
  private val raw: String,
  private val inputLabel: String,
) : Visualization {

  /** The `?` the solver skips at the start and at the end: they say nothing about the pattern. */
  private val leading = raw.length - raw.trimStart('?').length
  private val trailing = if (leading == raw.length) 0 else raw.length - raw.trimEnd('?').length

  private val input: String = raw.trim('?')

  /** One tester length: the outcome at each checked position, and where the tester collapsed. */
  private class Trial(val k: Int, val outcomes: ByteArray, val collapses: IntArray) {
    val passed: Boolean get() = outcomes.isEmpty() || outcomes.last() != MISMATCH
  }

  private val n = input.length

  init {
    require(n > 0) { "Day 4 visualization needs a non-empty input" }
  }

  private val trials: List<Trial> = buildList {
    for (k in 1..n) {
      val trial = runTrial(k)
      add(trial)
      if (trial.passed) break
    }
  }

  /** Same walk as the solver's `check`, recording every position. */
  private fun runTrial(k: Int): Trial {
    val window = input.take(k).toCharArray()
    val outcomes = ByteArray(n)
    val collapses = mutableListOf<Int>()
    var checked = 0
    for (i in input.indices) {
      val ch = input[i]
      val slot = i % k
      val outcome = when {
        ch == '?' -> SKIP
        window[slot] == '?' -> COLLAPSE.also { window[slot] = ch; collapses += i }
        window[slot] == ch -> MATCH
        else -> MISMATCH
      }
      outcomes[checked++] = outcome
      if (outcome == MISMATCH) break
    }
    return Trial(k, outcomes.copyOf(checked), collapses.toIntArray())
  }

  /** The tester of [trial] after position [pos] (inclusive); [pos] -1 is the tester before the walk starts. */
  private fun windowAfter(trial: Trial, pos: Int): CharArray {
    val window = input.take(trial.k).toCharArray()
    for (c in trial.collapses) {
      if (c > pos) break
      window[c % trial.k] = input[c]
    }
    return window
  }

  // ---------- frames, as flat arrays ----------

  private val trialStart = IntArray(trials.size)
  private val frameKind: ByteArray
  private val framePos: IntArray

  init {
    // Frame 0 skips the `?` at both ends; the trials follow.
    var total = 1
    trials.forEachIndexed { t, trial ->
      trialStart[t] = total
      total += 1 + trial.outcomes.size + trial.collapses.size + if (trial.passed) 1 else 0
    }
    frameKind = ByteArray(total)
    framePos = IntArray(total)
    frameKind[0] = TRIM; framePos[0] = -1
    var f = 1
    for (trial in trials) {
      frameKind[f] = START; framePos[f++] = -1
      trial.outcomes.forEachIndexed { pos, outcome ->
        frameKind[f] = STEP; framePos[f++] = pos
        if (outcome == COLLAPSE) { frameKind[f] = SPREAD; framePos[f++] = pos }
      }
      if (trial.passed) { frameKind[f] = PASS; framePos[f++] = trial.outcomes.size - 1 }
    }
  }

  private fun trialOf(frame: Int): Int {
    val i = trialStart.binarySearch(frame)
    return if (i >= 0) i else -i - 2
  }

  override val frameCount: Int = frameKind.size

  /** The frame where the tester first collapses a `?`, or -1: a spread frame always follows a collapse. */
  private val firstCollapse: Int = frameKind.indexOf(SPREAD).let { if (it < 0) -1 else it - 1 }

  override val breaks: List<VizBreak> =
    if (firstCollapse < 0) emptyList()
    else framePos[firstCollapse].let { pos ->
      listOf(VizBreak(firstCollapse, "First ? collapse: tester slot ${pos % trials[trialOf(firstCollapse)].k} becomes '${input[pos]}'"))
    }

  /**
   * The whole walk in about [TOTAL_MS]: the first collapse and its spread get [COLLAPSE_MS] and [SPREAD_MS],
   * and the frames before and after share the rest by frame count, skipping frames so ticks stay [MIN_TICK_MS] or longer.
   */
  private val schedule: TreeMap<Int, VizTick> = TreeMap<Int, VizTick>().apply {
    val last = frameCount - 1

    fun skim(from: Int, to: Int, durationMs: Long) {
      val frames = to - from
      if (frames <= 0) return
      val ticks = (durationMs / MIN_TICK_MS).toInt().coerceIn(1, frames)
      for (j in 0 until ticks) {
        put(from + (frames.toLong() * j / ticks).toInt(), VizTick(from + (frames.toLong() * (j + 1) / ticks).toInt(), durationMs / ticks))
      }
    }

    put(0, VizTick(1, TRIM_MS))
    if (firstCollapse < 0) {
      skim(1, last, TOTAL_MS)
    } else {
      val spread = firstCollapse + 1
      val before = firstCollapse - 1
      val after = last - (spread + 1)
      val rest = TOTAL_MS - COLLAPSE_MS - SPREAD_MS
      // By frame count, but a short stretch before the collapse still gets a few visible ticks.
      val beforeMs = (if (before + after > 0) rest * before / (before + after) else 0)
        .coerceAtLeast(minOf(before, LEAD_IN_TICKS) * MIN_TICK_MS)
        .coerceAtMost(rest)
      skim(1, firstCollapse, beforeMs)
      put(firstCollapse, VizTick(spread, COLLAPSE_MS))
      put(spread, VizTick(minOf(spread + 1, last), SPREAD_MS))
      skim(spread + 1, last, rest - beforeMs)
    }
  }

  override val phases: List<VizPhase> = run {
    val perPhase = (trials.size + PHASES - 1) / PHASES
    listOf(VizPhase("skip ?", 0)) + trials.indices.chunked(perPhase).map { group ->
      val first = trials[group.first()].k
      val last = trials[group.last()].k
      VizPhase(if (first == last) "k = $first" else "k = $first–$last", trialStart[group.first()])
    }
  }

  override fun playback(step: Int): VizTick = schedule.tickFor(step) ?: VizTick(step + 1, MIN_TICK_MS)

  // ---------- rendering ----------

  /** What one frame shows, worked out once. */
  private inner class View(step: Int, playing: Boolean) {
    val kind = frameKind[step]
    val trialIndex = trialOf(step)
    val trial = trials[trialIndex]
    val k = trial.k
    val pos = framePos[step]
    val outcome: Byte? = if (kind == STEP) trial.outcomes[pos] else null
    val done = kind == PASS
    val collapsing = outcome == COLLAPSE
    val collapseSlot = if (collapsing || kind == SPREAD) pos % k else -1
    val window = windowAfter(trial, pos)
    val before = if (collapsing) windowAfter(trial, pos - 1) else window
    val delayMs: Long? = if (playing) playback(step).delayMs else null

    /** The cursor's page, and the page actually shown: on a collapse it goes back to the slot if it is off screen. */
    val cursorStart = pageStart(maxOf(pos, 0))
    val jumpedBack = collapsing && collapseSlot !in cursorStart until cursorStart + VIEW
    val viewStart = if (jumpedBack) pageStart(collapseSlot) else cursorStart
    val viewEnd = minOf(n, viewStart + VIEW)
  }

  /** Pages move by half a view, so the cursor stays in the middle half of the view. */
  private fun pageStart(pos: Int): Int =
    (maxOf(0, pos - VIEW / 4) / (VIEW / 2) * (VIEW / 2)).coerceAtMost(maxOf(0, n - VIEW))

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    if (frameKind[step] == TRIM) {
      trimFrame()
      return
    }
    val v = View(step, playing)

    codeHint(
      """for (i in input.indices) {
  val ch = input[i]; val slot = i % k
  if (ch == '?') continue
  if (tester[slot] == '?') tester[slot] = ch      // collapse every copy of the slot
  else if (tester[slot] != ch) return false       // try k + 1
}""",
    )
    message(v)
    status(v)
    minimap(v)
    rows(v)
    history(v.trialIndex)

    if (v.collapsing) flyScript(if (v.delayMs != null) minOf(MAX_FLIGHT_MS, v.delayMs * 7 / 10) else MAX_FLIGHT_MS)
  }

  /** Frame 0: the `?` at both ends are skipped before any tester is tried. */
  private fun FlowContent.trimFrame() {
    codeHint("val input = line.trim('?')   // skip the ? at both ends")
    p(classes = "min-h-10 text-sm text-slate-300") {
      if (leading == 0 && trailing == 0) {
        +"First, skip every ? at the start and the end of the line: here there is none, so all $n characters are kept."
      } else {
        +"First, skip every ? at the start and the end of the line. They fit any tester, so they say nothing about the "
        +"pattern, and the pattern must start at the first real character. "
        span(classes = "text-red-300") { +"$leading leading and $trailing trailing ? are skipped" }
        +"; the remaining $n characters are walked, and their i = 0 is position $leading of the line."
      }
    }
    div(classes = "flex flex-wrap items-baseline gap-x-5 gap-y-1 font-mono text-xs text-slate-400") {
      span { +"input: $inputLabel · ${raw.length} chars" }
      span { +"skipped: "; span(classes = "text-red-300") { +"$leading" }; +" at the start, "; span(classes = "text-red-300") { +"$trailing" }; +" at the end" }
      span { +"kept: "; span(classes = "text-sky-300") { +"$n" } }
    }
    div(classes = "space-y-3 overflow-x-auto rounded-lg border border-slate-800 bg-slate-950/60 p-3 font-mono text-sm") {
      trimEdge("start", 0, minOf(raw.length, leading + TRIM_CONTEXT), leading, raw.length)
      if (trailing > 0 || raw.length > leading + TRIM_CONTEXT) {
        val tailStart = maxOf(leading + TRIM_CONTEXT, raw.length - trailing - TRIM_CONTEXT)
        trimEdge("end", tailStart, raw.length, leading, raw.length - trailing)
      }
    }
  }

  /**
   * Line positions [from] until [to], with the skipped `?` (outside [keepFrom] until [keepTo]) struck out.
   * A long skipped run shows its ends and how many are elided between them.
   */
  private fun FlowContent.trimEdge(label: String, from: Int, to: Int, keepFrom: Int, keepTo: Int) {
    div(classes = "flex flex-wrap items-center gap-0.5") {
      span(classes = "w-14 shrink-0 pr-2 text-right text-[11px] text-slate-500") { +label }
      if (from > 0) span(classes = "px-1 text-[11px] text-slate-600") { +"… $from before" }
      var q = from
      while (q < to) {
        val skipped = q !in keepFrom until keepTo
        // Elide the middle of a long skipped run.
        val runEnd = if (skipped) (q until to).firstOrNull { it in keepFrom until keepTo } ?: to else q
        if (skipped && runEnd - q > TRIM_RUN_SHOWN) {
          val half = TRIM_RUN_SHOWN / 2
          for (p in q until q + half) trimCell(p, true)
          span(classes = "px-1 text-[11px] text-red-300/70") { +"… ${runEnd - q - 2 * half} more ? …" }
          for (p in runEnd - half until runEnd) trimCell(p, true)
          q = runEnd
          continue
        }
        trimCell(q, skipped, first = q == keepFrom)
        q++
      }
      if (to < raw.length) span(classes = "px-1 text-[11px] text-slate-600") { +"… ${raw.length - to} more" }
    }
  }

  private fun FlowContent.trimCell(pos: Int, skipped: Boolean, first: Boolean = false) {
    val classes = when {
      skipped -> "bg-red-500/10 text-red-300/70 line-through"
      first -> "bg-amber-400/15 text-amber-200 ring-1 ring-amber-400"
      else -> "text-slate-300"
    }
    span(classes = "$CELL $classes") {
      title = if (skipped) "position $pos: skipped" else "position $pos: i = ${pos - leading}"
      +"${raw[pos]}"
    }
  }

  private fun FlowContent.message(v: View) {
    val k = v.k
    val pos = v.pos
    val slot = if (pos >= 0) pos % k else 0
    p(classes = "min-h-10 text-sm text-slate-300") {
      when (v.kind) {
        START -> {
          +"Try tester length $k: the first $k characters, repeated to cover all $n characters. "
          +"The checker starts at i = 0."
        }
        SPREAD -> {
          +"Slot $slot is now "
          ch("${v.window[slot]}", "text-violet-300")
          +", so every copy of it (positions $slot, ${slot + k}, ${slot + 2 * k}, …) shows it too. "
          +"The checker goes on from i = ${pos + 1}."
        }
        PASS -> {
          +"The checker reached the end of all $n characters with no mismatch. Tester length $k fits, so the answer is "
          span(classes = "font-semibold text-emerald-300") { +"$k" }
          +"."
        }
        else -> {
          val c = input[pos]
          +"i = $pos, i mod $k = $slot: "
          when (v.outcome) {
            SKIP -> +"the input is ? here, so there is nothing to check."
            MATCH -> {
              +"input "
              ch("$c", "text-emerald-300")
              +" equals tester "
              ch("${v.window[slot]}", "text-emerald-300")
              +". Match."
            }
            COLLAPSE -> {
              +"the tester is ? here. Go back to slot $slot and collapse it into the input character "
              ch("$c", "text-violet-300")
              +"."
            }
            else -> {
              +"input "
              ch("$c", "text-red-300")
              +" is not tester "
              ch("${v.window[slot]}", "text-red-300")
              +". Length $k fails, so try length ${k + 1}."
            }
          }
        }
      }
    }
  }

  private fun FlowContent.status(v: View) {
    div(classes = "flex flex-wrap items-baseline gap-x-5 gap-y-1 font-mono text-xs text-slate-400") {
      span { +"input: $inputLabel · $n chars" }
      span { +"k = "; span(classes = "text-sky-300") { +"${v.k}" } }
      if (v.pos >= 0) {
        span { +"i = "; span(classes = "text-amber-300") { +"${v.pos}" } }
        span { +"i mod k = "; span(classes = "text-amber-300") { +"${v.pos % v.k}" } }
      }
      span { +"collapses so far: ${v.trial.collapses.count { it <= v.pos }}" }
      span(classes = "ml-auto") { +"showing ${v.viewStart}–${v.viewEnd - 1}" }
    }
  }

  /** Where the shown 100 characters and the cursor sit in the whole input. */
  private fun FlowContent.minimap(v: View) {
    div(classes = "relative h-2 rounded-full bg-slate-800") {
      div(classes = "absolute inset-y-0 rounded-full bg-sky-500/50") {
        style = "left:${pct(v.viewStart)}%;width:max(4px,${pct(v.viewEnd - v.viewStart)}%)"
      }
      if (v.pos >= 0) {
        div(classes = "absolute -inset-y-0.5 w-0.5 bg-amber-400") { style = "left:${pct(v.pos)}%" }
      }
    }
  }

  private fun pct(x: Int): String = "%.3f".format(java.util.Locale.ROOT, x * 100.0 / n)

  private fun FlowContent.rows(v: View) {
    val k = v.k
    val pos = v.pos
    val copiesShown = (v.viewEnd - 1) / k - v.viewStart / k + 1
    val stagger = if (v.kind == SPREAD) minOf(60L, (v.delayMs ?: SPREAD_MS) / 2 / copiesShown) else 0L

    if (v.kind == SPREAD) style { unsafe { +SPREAD_CSS } }

    /** The checker's ring on the cell it is on. */
    val cursorClasses = when {
      v.kind == SPREAD || v.outcome == COLLAPSE -> "bg-violet-500/20 text-violet-200 ring-1 ring-violet-400"
      v.outcome == SKIP -> "bg-slate-700/60 text-slate-300 ring-1 ring-slate-400"
      v.outcome == MATCH -> "bg-emerald-500/20 text-emerald-200 ring-1 ring-emerald-400"
      else -> "bg-red-500/25 text-red-200 ring-1 ring-red-400"
    }
    fun onCursor(q: Int) = q == pos && !v.done

    // The tester row shows only on the screen line being tested: the checker's line, and on a collapse the line
    // of the slot it goes back to. Other lines keep the row's space so nothing shifts.
    fun lineOf(q: Int) = (q - v.viewStart) / CHUNK
    val testedLines = buildSet {
      val cursor = pos.coerceAtLeast(v.viewStart)
      if (cursor in v.viewStart until v.viewEnd) add(lineOf(cursor))
      if (v.collapsing && v.collapseSlot in v.viewStart until v.viewEnd) add(lineOf(v.collapseSlot))
    }

    div(classes = "relative space-y-4 overflow-x-auto rounded-lg border border-slate-800 bg-slate-950/60 p-3 font-mono text-sm") {
      if (v.jumpedBack) {
        // The cursor is off screen: the character flies in from this chip.
        div(classes = "absolute right-3 top-2 flex items-center gap-1 text-[11px] text-violet-300") {
          +"↩ from i = $pos "
          span(classes = "$CELL bg-violet-500/20 ring-1 ring-violet-400") {
            attributes["data-fly-src"] = "true"
            +"${input[pos]}"
          }
        }
      }
      for (start in v.viewStart until v.viewEnd step CHUNK) {
        val end = minOf(v.viewEnd, start + CHUNK)
        div(classes = "space-y-0.5") {
          cellRow("") {
            for (q in start until end) {
              span(
                classes = "w-6 shrink-0 overflow-visible whitespace-nowrap text-[9px] " +
                  if (onCursor(q)) "text-amber-300" else "text-slate-600",
              ) {
                if (q % 10 == 0 || onCursor(q)) +"$q"
              }
            }
          }
          cellRow("input") {
            for (q in start until end) {
              val c = input[q]
              val classes = when {
                onCursor(q) -> cursorClasses
                c == '?' -> "text-slate-600"
                v.done -> "text-emerald-300"
                q < pos -> "text-slate-200"
                else -> "text-slate-400"
              }
              span(classes = "$CELL $classes") {
                if (v.collapsing && !v.jumpedBack && q == pos) attributes["data-fly-src"] = "true"
                +"$c"
              }
            }
          }
          cellRow("tester", visible = lineOf(start) in testedLines) {
            for (q in start until end) {
              val slot = q % k
              val copy = q / k
              val isSlot = slot == v.collapseSlot
              val isTarget = v.collapsing && isSlot && copy == 0
              // During the collapse only the tester itself (copy 0) has the new character; the copies get it next frame.
              val c = if (v.collapsing && isSlot && copy > 0) v.before[slot] else v.window[slot]
              val tint = when {
                copy == 0 -> "bg-sky-500/15"
                copy % 2 == 1 -> "bg-slate-800"
                else -> "bg-slate-800/40"
              }
              val edge = if (slot == 0 && copy > 0) " border-l-2 border-sky-500/60" else ""
              val text = when {
                onCursor(q) -> cursorClasses
                v.kind == SPREAD && isSlot -> "d4-spread"
                isTarget -> "bg-violet-500/25 text-violet-200 ring-2 ring-violet-400"
                v.done -> "text-emerald-300"
                q < pos -> when (v.trial.outcomes[q]) {
                  MATCH -> "text-emerald-300"
                  COLLAPSE -> "text-violet-300"
                  else -> "text-slate-500"
                }
                c == '?' -> "text-slate-600"
                else -> "text-slate-300"
              }
              span(classes = "$CELL $tint$edge $text") {
                if (v.kind == SPREAD && isSlot) style = "animation-delay:${(copy - v.viewStart / k) * stagger}ms"
                if (isTarget) {
                  attributes["data-fly-dst"] = "true"
                  attributes["data-fly-old"] = "${v.before[slot]}"
                }
                +"$c"
              }
            }
          }
        }
      }
    }
  }

  private fun FlowContent.cellRow(label: String, visible: Boolean = true, cells: DIV.() -> Unit) {
    div(classes = "flex items-center gap-0.5" + if (visible) "" else " invisible") {
      span(classes = "w-14 shrink-0 pr-2 text-right text-[11px] text-slate-500") { +label }
      cells()
    }
  }

  /** The last few lengths tried, and the current one. */
  private fun FlowContent.history(current: Int) {
    div(classes = "flex flex-wrap items-center gap-1 text-[11px]") {
      span(classes = "mr-1 text-slate-500") { +"lengths tried:" }
      val first = maxOf(0, current - HISTORY)
      if (first > 0) span(classes = "text-slate-600") { +"… $first earlier ✗ " }
      for (t in first..current) {
        val trial = trials[t]
        val classes = when {
          t == current -> "bg-amber-400/15 text-amber-200 ring-1 ring-amber-400/40"
          else -> "bg-slate-800 text-slate-500"
        }
        span(classes = "rounded px-1.5 py-0.5 font-mono $classes") {
          if (t < current) title = "length ${trial.k}: mismatch at i = ${trial.outcomes.size - 1}"
          +(if (t < current) "${trial.k}✗@${trial.outcomes.size - 1}" else "${trial.k}")
        }
      }
    }
  }

  private fun FlowContent.codeHint(code: String) {
    pre(classes = "rounded bg-slate-950 px-3 py-2 text-xs text-sky-300 overflow-x-auto") { +code }
  }

  private fun P.ch(text: String, classes: String) {
    code(classes = "rounded bg-slate-800 px-1 $classes") { +text }
  }

  /**
   * The input character flies back to the tester slot `i mod k`, which shows its old `?` until the character lands.
   * HTMX runs inline scripts in swapped content.
   */
  private fun FlowContent.flyScript(flightMs: Long) {
    script {
      unsafe {
        +"""(()=>{
const src=document.querySelector('#viz [data-fly-src]'),dst=document.querySelector('#viz [data-fly-dst]');
if(!src||!dst)return;
const fin=dst.textContent,ms=$flightMs;
const flash=()=>dst.animate([{backgroundColor:'rgba(167,139,250,.6)'},{backgroundColor:'rgba(167,139,250,.25)'}],{duration:400,easing:'ease-out'});
if(ms<60){flash();return;}
dst.textContent=dst.dataset.flyOld;
const a=src.getBoundingClientRect(),b=dst.getBoundingClientRect(),dx=b.left-a.left,dy=b.top-a.top;
const f=document.createElement('span');f.textContent=fin;f.className='font-mono text-sm font-semibold';
Object.assign(f.style,{position:'fixed',left:a.left+'px',top:a.top+'px',width:a.width+'px',height:a.height+'px',display:'flex',alignItems:'center',justifyContent:'center',zIndex:50,pointerEvents:'none',color:'#c4b5fd',textShadow:'0 0 8px rgba(167,139,250,.7)'});
document.body.appendChild(f);
f.animate([{transform:'translate(0,0) scale(1)'},{transform:'translate('+dx/2+'px,'+(Math.min(0,dy)/2-36)+'px) scale(1.4)',offset:.5},{transform:'translate('+dx+'px,'+dy+'px) scale(1)'}],
{duration:ms,easing:'ease-in-out'}).onfinish=()=>{f.remove();dst.textContent=fin;flash();};
})();"""
      }
    }
  }

  companion object {
    /** Part 2: the whole input joined into one line. */
    fun part2(solver: Day4Solver) =
      Day4Visualization(solver.inputLines.joinToString(""), "all lines joined")

    /** Playback of the whole walk, in ms, not counting the pause on the first collapse. */
    private const val TOTAL_MS = 5_000L
    private const val COLLAPSE_MS = 600L
    private const val SPREAD_MS = 700L
    /** Shortest tick: faster stretches skip frames. */
    private const val MIN_TICK_MS = 60L
    /** Fewest ticks the frames before the first collapse get, when there are that many. */
    private const val LEAD_IN_TICKS = 10

    /** Characters on screen at once. */
    private const val VIEW = 100
    private const val CHUNK = 25
    private const val PHASES = 10
    private const val HISTORY = 12
    private const val MAX_FLIGHT_MS = 800L
    private const val CELL = "flex h-7 w-6 shrink-0 items-center justify-center rounded"

    private const val SKIP: Byte = 0
    private const val MATCH: Byte = 1
    private const val COLLAPSE: Byte = 2
    private const val MISMATCH: Byte = 3

    private const val START: Byte = 0
    private const val STEP: Byte = 1
    private const val SPREAD: Byte = 2
    private const val PASS: Byte = 3
    private const val TRIM: Byte = 4

    /** The skip-`?` frame, playing. */
    private const val TRIM_MS = 3_500L

    /** Kept characters shown next to each skipped run on the skip-`?` frame. */
    private const val TRIM_CONTEXT = 30

    /** A skipped run longer than this is shown with its middle elided. */
    private const val TRIM_RUN_SHOWN = 40

    private const val SPREAD_CSS = """
@keyframes d4-spread { from { background-color: rgba(167,139,250,.6); transform: scale(1.3); } to { background-color: rgba(167,139,250,.2); transform: scale(1); } }
.d4-spread { animation: d4-spread .6s ease-out both; color: #ddd6fe; }
"""
  }
}
