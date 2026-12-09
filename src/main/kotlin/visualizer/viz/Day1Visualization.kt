package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day1Solver

/**
 * Day 1 walk-through:
 * 1. take numbers off the input list one at a time and count them into a map,
 * 2. sort the map entries by count: every row slides from its map position to its sorted position in one move,
 *    then the top 3 (part 1) and bottom 3 (part 2) light up,
 * 3. multiply each group's numbers.
 *
 * The sorted order is taken from [Day1Solver.inputMap] so ties resolve exactly as the solver resolves them.
 */
class Day1Visualization(solver: Day1Solver) : Visualization {
  private sealed interface Frame {
    /** The first [processed] lines have been counted; line `processed - 1` is the one just taken. */
    data class Count(val processed: Int) : Frame

    data object Sort : Frame
    data class Multiply(val top: Boolean, val terms: Int) : Frame
    data object Done : Frame
  }

  private enum class RowStyle(val classes: String) {
    NORMAL("text-slate-200"),
    DONE("text-slate-600"),
    CURRENT("bg-amber-400/15 text-amber-200 ring-1 ring-inset ring-amber-400/40"),
    TOP("bg-emerald-400/10 text-emerald-300"),
    BOTTOM("bg-sky-400/10 text-sky-300"),
    MUTED("text-slate-500"),

    /** Highlights that fade in after the sort lands; see [sortCss]. */
    SORT_TOP("d1-hl-top text-slate-200"),
    SORT_BOTTOM("d1-hl-bottom text-slate-200"),
  }

  private val lines: List<String> = solver.inputLines
  private val sorted: List<Pair<String, Int>> = solver.inputMap.map { it.key to it.value }
  private val top = sorted.take(3)
  private val bottom = sorted.takeLast(3)

  /** Map entries in insertion order, like the LinkedHashMap groupingBy builds. A row's id is its index here. */
  private val mapOrder: List<Pair<String, Int>> = LinkedHashMap<String, Int>()
    .also { counts -> lines.forEach { counts.merge(it, 1, Int::plus) } }
    .map { it.key to it.value }

  /** `sortedPos[id]`: where map row [id] lands after the sort. */
  private val sortedPos: IntArray = sorted.withIndex().associate { (i, e) -> e.first to i }
    .let { index -> IntArray(mapOrder.size) { id -> index.getValue(mapOrder[id].first) } }

  private val frames: List<Frame> = buildList {
    for (processed in 0..lines.size) add(Frame.Count(processed))
    add(Frame.Sort)
    for (k in 1..top.size) add(Frame.Multiply(top = true, terms = k))
    for (k in 1..bottom.size) add(Frame.Multiply(top = false, terms = k))
    add(Frame.Done)
  }

  override val frameCount: Int = frames.size

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · Count into map", 0),
    VizPhase("2 · Sort → top / bottom 3", frames.indexOf(Frame.Sort)),
    VizPhase(
      "3 · Multiply",
      frames.indexOfFirst { it is Frame.Multiply }.takeIf { it >= 0 } ?: frames.indexOf(Frame.Done),
    ),
  )

  /** Counting plays in about 5 s: slow for the first lines, then ramping up. */
  private val countPlayback = rampSchedule(
    first = 0,
    frames = lines.size,
    durationMs = 5_000,
    firstDelayMs = 700,
    holdFrames = 2,
    minTickMs = 100,
  )

  override fun playback(step: Int): VizTick = when (frames[step]) {
    Frame.Sort -> VizTick(step + 1, SORT_HOLD_MS)
    else -> countPlayback.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    when (val frame = frames[step]) {
      is Frame.Count -> {
        // The flight has to land before the next frame replaces this one.
        val flightMs = if (playing) minOf(MAX_FLIGHT_MS, playback(step).delayMs * 8 / 10) else MAX_FLIGHT_MS
        countFrame(frame.processed, flightMs)
      }
      Frame.Sort -> {
        // Rows have to settle, and the top / bottom 3 light up, before the next frame replaces this one.
        val moveMs = if (playing) minOf(SORT_MOVE_MS, playback(step).delayMs / 2) else SORT_MOVE_MS
        sortFrame(moveMs)
      }
      is Frame.Multiply, Frame.Done -> productFrame(frame)
    }
  }

  // ---------- phase 1: list -> map ----------

  private fun FlowContent.countFrame(processed: Int, flightMs: Long) {
    val current = processed - 1
    val counts = LinkedHashMap<String, Int>()
    for (i in 0 until processed) counts.merge(lines[i], 1, Int::plus)
    val currentKey = lines.getOrNull(current)

    codeHint("inputLines.groupingBy { it }.eachCount()")
    p(classes = "text-sm text-slate-300 min-h-5") {
      when {
        currentKey == null ->
          +"Start with an empty map. Each step takes the next number off the list and counts it into the map."
        counts.getValue(currentKey) == 1 -> {
          +"Line ${current + 1}: "
          code(classes = "text-amber-300") { +currentKey.trim() }
          +" is not in the map yet, so it is appended with count 1."
        }
        else -> {
          val count = counts.getValue(currentKey)
          +"Line ${current + 1}: "
          code(classes = "text-amber-300") { +currentKey.trim() }
          +" is already in the map, so its count goes from ${count - 1} to $count."
        }
      }
    }

    div(classes = "grid gap-4 md:grid-cols-2") {
      // Column 1: the input list, windowed around the line being taken.
      column("inputLines", "List · ${lines.size} numbers · $processed counted") {
        val start = (current - 8).coerceIn(0, maxOf(0, lines.size - WINDOW))
        val end = minOf(lines.size, start + WINDOW)
        if (start > 0) gapRow("… $start counted above")
        for (i in start until end) {
          val style = when {
            i == current -> RowStyle.CURRENT
            i < current -> RowStyle.DONE
            else -> RowStyle.NORMAL
          }
          row(style, "${i + 1}", lines[i].trim(), if (i == current) "→ map" else null, flySource = i == current)
        }
        if (end < lines.size) gapRow("… ${lines.size - end} more below")
      }

      // Column 2: the map, in insertion order like the LinkedHashMap groupingBy builds.
      column("map", "Map<value, count> · ${counts.size} keys", scrollId = MAP_SCROLL_ID) {
        if (counts.isEmpty()) gapRow("empty")
        counts.entries.forEachIndexed { index, (key, count) ->
          val isCurrent = key == currentKey
          row(
            style = if (isCurrent) RowStyle.CURRENT else RowStyle.NORMAL,
            rank = "${index + 1}",
            value = key.trim(),
            note = if (isCurrent) (if (count == 1) "new" else "+1") else null,
            count = count,
            current = isCurrent,
            flyTarget = if (isCurrent) FlyTarget(isNew = count == 1, previousCount = count - 1) else null,
          )
        }
      }
    }
    scrollAndFly(MAP_SCROLL_ID, flightMs)
  }

  // ---------- phase 2: sort ----------

  /**
   * The map's first and last [SORTED_EDGE] places, full width, like the sorted list in the multiply phase.
   * Every visible row slides from its map position to its sorted position, all at once. Rows whose map position
   * is in the hidden middle rise out of the "… more …" row; rows sorted into the middle sink into it and fade.
   */
  private fun FlowContent.sortFrame(moveMs: Long) {
    val n = mapOrder.size
    val head = minOf(SORTED_EDGE, n)
    val tail = minOf(SORTED_EDGE, n - head)
    val hidden = n - head - tail
    val gapPx = if (hidden > 0) ROW_PX else 0

    /** Where list position [pos] is drawn, or null when it falls in the hidden middle. */
    fun slotY(pos: Int): Int? = when {
      pos < head -> pos * ROW_PX
      pos >= n - tail -> (head + pos - (n - tail)) * ROW_PX + gapPx
      else -> null
    }
    val gapY = head * ROW_PX

    codeHint(".entries.sortedByDescending { it.value }   →   take(3) / takeLast(3)")
    p(classes = "text-sm text-slate-300") {
      +"All ${lines.size} numbers are counted into $n keys. The entries are sorted by count, highest first. "
      +"The sort is stable, so keys with the same count keep their map order. That order decides the bottom 3. "
      +"Then the first 3 entries (part 1) and the last 3 entries (part 2) are taken."
    }
    style { unsafe { +sortCss(moveMs) } }
    column("map", "sorted by count, high → low · $n keys") {
      div(classes = "relative") {
        style = "height:${(head + tail) * ROW_PX + gapPx}px"
        if (hidden > 0) {
          div(classes = "absolute inset-x-0 flex h-6 items-center justify-center text-xs text-slate-600") {
            style = "top:${gapY}px"
            +"… $hidden more …"
          }
        }
        for (id in mapOrder.indices) {
          val (key, count) = mapOrder[id]
          val to = sortedPos[id]
          val fromY = slotY(id)
          val toY = slotY(to)
          if (fromY == null && toY == null) continue
          val style = when {
            to < top.size -> RowStyle.SORT_TOP
            to >= n - bottom.size -> RowStyle.SORT_BOTTOM
            else -> RowStyle.NORMAL
          }
          // Opaque rows so crossing rows stay readable; rows going up pass over the ones going down.
          val layer = if (id > to) "z-10" else ""
          row(style, "${to + 1}", key.trim(), count = count, extraClasses = "absolute inset-x-0 h-6 bg-slate-950 $layer") {
            val endY = toY ?: gapY
            this.style = "top:${endY}px" + if (toY == null) ";opacity:0" else ""
            attributes["data-dy"] = "${(fromY ?: gapY) - endY}"
            when {
              fromY == null -> attributes["data-fade"] = "in"
              toY == null -> attributes["data-fade"] = "out"
            }
          }
        }
      }
    }
    sortScript(moveMs)
  }

  /**
   * Slides every `[data-dy]` row from its map position (offset by data-dy px) to its sorted position,
   * fading rows in or out of the hidden middle.
   */
  private fun FlowContent.sortScript(moveMs: Long) {
    script {
      unsafe {
        +"""(()=>{
const ms=$moveMs;
if(ms<60)return;
document.querySelectorAll('#viz [data-dy]').forEach(el=>{const dy=+el.dataset.dy,fade=el.dataset.fade;
const a={transform:'translateY('+dy+'px)'},b={transform:'translateY(0)'};
if(fade){a.opacity=fade==='in'?0:1;b.opacity=fade==='in'?1:0;}
if(dy||fade)el.animate([a,b],{duration:ms,easing:'cubic-bezier(.45,0,.25,1)'});});
})();"""
      }
    }
  }

  /** The head and tail of the sorted entries, so both the top 3 and the bottom 3 are on screen. */
  private fun DIV.sortedEdges(styleOf: (index: Int) -> RowStyle) {
    val head = minOf(SORTED_EDGE, sorted.size)
    val tail = minOf(SORTED_EDGE, sorted.size - head)
    for (i in 0 until head) row(styleOf(i), "${i + 1}", sorted[i].first.trim(), count = sorted[i].second)
    if (sorted.size - tail > head) gapRow("… ${sorted.size - tail - head} more …")
    for (i in sorted.size - tail until sorted.size) row(styleOf(i), "${i + 1}", sorted[i].first.trim(), count = sorted[i].second)
  }

  // ---------- phase 3: multiply ----------

  private fun FlowContent.productFrame(frame: Frame) {
    codeHint("fold(1L) { acc, (key, _) -> acc * key.trim().toLong() }")
    val (topTerms, bottomTerms) = when (frame) {
      is Frame.Multiply -> if (frame.top) frame.terms to 0 else top.size to frame.terms
      else -> top.size to bottom.size
    }
    val activeKey = (frame as? Frame.Multiply)?.let { (if (it.top) top else bottom)[it.terms - 1].first }
    val topKeys = top.map { it.first }.toSet()
    val bottomKeys = bottom.map { it.first }.toSet()

    div(classes = "grid gap-4 md:grid-cols-2") {
      column("sorted", "top 3 → part 1 · bottom 3 → part 2") {
        sortedEdges { i ->
          when (sorted[i].first) {
            activeKey -> RowStyle.CURRENT
            in topKeys -> RowStyle.TOP
            in bottomKeys -> RowStyle.BOTTOM
            else -> RowStyle.MUTED
          }
        }
      }
      div(classes = "space-y-4") {
        productCard("Part 1 · top 3", top, topTerms, active = frame is Frame.Multiply && frame.top, accent = "text-emerald-300")
        productCard("Part 2 · bottom 3", bottom, bottomTerms, active = frame is Frame.Multiply && !frame.top, accent = "text-sky-300")
      }
    }
  }

  private fun FlowContent.productCard(
    title: String,
    entries: List<Pair<String, Int>>,
    terms: Int,
    active: Boolean,
    accent: String,
  ) {
    val values = entries.map { it.first.trim().toLong() }
    val finished = terms == entries.size && terms > 0
    div(classes = "rounded-lg border border-slate-800 bg-slate-950/60 p-3 space-y-2") {
      p(classes = "text-sm font-medium $accent") { +title }
      div(classes = "font-mono text-sm leading-7") {
        span(classes = "text-slate-400") { +"1" }
        values.forEachIndexed { i, v ->
          span(classes = "text-slate-500") { +" × " }
          span(
            classes = when {
              active && i == terms - 1 -> "rounded bg-amber-400/15 px-1 text-amber-300 font-semibold"
              i < terms -> "text-slate-100"
              else -> "text-slate-600"
            },
          ) { +"$v" }
        }
        span(classes = "text-slate-500") { +" = " }
        if (terms == 0) {
          span(classes = "text-slate-600") { +"?" }
        } else {
          val product = values.take(terms).fold(1L) { acc, v -> acc * v }
          span(classes = if (finished) "text-lg font-semibold text-emerald-300" else "text-slate-200") { +"$product" }
          if (!finished) span(classes = "text-slate-600") { +"  (so far)" }
        }
      }
    }
  }

  // ---------- building blocks ----------

  private fun FlowContent.codeHint(code: String) {
    pre(classes = "rounded bg-slate-950 px-3 py-2 text-xs text-sky-300 overflow-x-auto") { +code }
  }

  private fun FlowContent.column(title: String, subtitle: String, scrollId: String? = null, rows: DIV.() -> Unit) {
    div(classes = "rounded-lg border border-slate-800 bg-slate-950/60") {
      div(classes = "flex items-baseline justify-between border-b border-slate-800 px-3 py-2") {
        span(classes = "font-mono text-sm text-slate-200") { +title }
        span(classes = "text-xs text-slate-500") { +subtitle }
      }
      div(classes = "relative h-[26rem] overflow-y-auto py-1 font-mono text-sm") {
        if (scrollId != null) id = scrollId
        rows()
      }
    }
  }

  private fun DIV.row(
    style: RowStyle,
    rank: String,
    value: String,
    note: String? = null,
    count: Int? = null,
    current: Boolean = style == RowStyle.CURRENT,
    flySource: Boolean = false,
    flyTarget: FlyTarget? = null,
    extraClasses: String = "",
    attrs: DIV.() -> Unit = {},
  ) {
    div(classes = "mx-1 flex items-center gap-3 rounded px-2 py-0.5 ${style.classes} $extraClasses") {
      attrs()
      if (current) attributes["data-current"] = "true"
      if (flyTarget?.isNew == true) attributes["data-fly-new"] = "true"
      span(classes = "w-10 shrink-0 text-right text-[11px] text-slate-600") { +rank }
      span(classes = "flex-1") {
        if (flySource) attributes["data-fly-src"] = "true"
        if (flyTarget != null) attributes["data-fly-dst"] = "true"
        +value
      }
      if (note != null) span(classes = "text-[11px] uppercase tracking-wide text-amber-300") { +note }
      if (count != null) {
        span(classes = "w-10 text-right") {
          if (flyTarget != null) attributes["data-fly-count"] = "${flyTarget.previousCount}"
          +"$count"
        }
      }
    }
  }

  /** The map row the number flies into: appended ([isNew]) or bumped from [previousCount]. */
  private data class FlyTarget(val isNew: Boolean, val previousCount: Int)

  private fun DIV.gapRow(text: String) {
    div(classes = "px-3 py-1 text-center text-xs text-slate-600") { +text }
  }

  /**
   * Scrolls the map to the touched row, then flies a copy of the number from the input list into it.
   * The row shows its old state (hidden if new, previous count otherwise) until the number lands.
   * HTMX runs inline scripts in swapped content.
   */
  private fun FlowContent.scrollAndFly(containerId: String, flightMs: Long) {
    script {
      unsafe {
        +"""(()=>{
const map=document.getElementById('$containerId');
const row=map&&map.querySelector('[data-current]');
if(row)map.scrollTop=row.offsetTop-map.clientHeight/2;
const src=document.querySelector('#viz [data-fly-src]'),dst=map&&map.querySelector('[data-fly-dst]');
const ms=$flightMs;
if(!src||!dst||ms<60)return;
const cnt=row.querySelector('[data-fly-count]'),finalCount=cnt&&cnt.textContent;
if(row.hasAttribute('data-fly-new'))row.style.visibility='hidden';else if(cnt)cnt.textContent=cnt.dataset.flyCount;
const a=src.getBoundingClientRect(),b=dst.getBoundingClientRect(),dx=b.left-a.left,dy=b.top-a.top;
const f=document.createElement('span');f.textContent=src.textContent;f.className='font-mono text-sm font-semibold';
Object.assign(f.style,{position:'fixed',left:a.left+'px',top:a.top+'px',zIndex:50,pointerEvents:'none',color:'#fcd34d',textShadow:'0 0 8px rgba(251,191,36,.6)'});
document.body.appendChild(f);src.style.color='#475569';
const land=()=>{f.remove();row.style.visibility='';if(cnt)cnt.textContent=finalCount;
row.animate([{backgroundColor:'rgba(251,191,36,.5)'},{backgroundColor:'rgba(251,191,36,.15)'}],{duration:350,easing:'ease-out'});};
f.animate([{transform:'translate(0,0) scale(1)'},{transform:'translate('+dx/2+'px,'+(dy/2-28)+'px) scale(1.3)',offset:.5},{transform:'translate('+dx+'px,'+dy+'px) scale(1)'}],
{duration:ms,easing:'ease-in-out'}).onfinish=land;
})();"""
      }
    }
  }

  private companion object {
    const val WINDOW = 24
    const val SORTED_EDGE = 8
    const val MAP_SCROLL_ID = "d1-map"
    const val MAX_FLIGHT_MS = 600L

    /** Height of a sort row (h-6); rows are placed absolutely at multiples of it. */
    const val ROW_PX = 24

    /** How long the rows take to slide into sorted order. */
    const val SORT_MOVE_MS = 2_000L

    /** The sort frame stays up long enough to see the move and the highlight fade in. */
    const val SORT_HOLD_MS = 4_500L

    /** Top / bottom 3 rows light up once the rows have landed. */
    fun sortCss(moveMs: Long) = """
@keyframes d1-top { from { background-color: #020617; } to { background-color: #0d2b26; color: #6ee7b7; } }
@keyframes d1-bottom { from { background-color: #020617; } to { background-color: #0b2433; color: #7dd3fc; } }
.d1-hl-top { animation: d1-top .5s ease ${moveMs + 200}ms both; }
.d1-hl-bottom { animation: d1-bottom .5s ease ${moveMs + 500}ms both; }
"""
  }
}
