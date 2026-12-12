package org.example.visualizer.viz

import kotlinx.html.*
import kotlinx.html.stream.createHTML
import org.example.solver.Day10Solver
import org.example.solver.Day11Solver
import org.example.solver.Day12Solver
import org.example.solver.Day1Solver
import org.example.solver.Day2Solver
import org.example.solver.Day3Solver
import org.example.solver.Day4Solver
import org.example.solver.Day5Solver
import org.example.solver.Day6Solver
import org.example.solver.Day9Solver
import org.example.solver.Day8Solver
import org.example.solver.Day7Solver
import org.example.solver.Solver
import org.example.visualizer.CustomInputs
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToLong

data class VizPhase(val label: String, val start: Int)

/** One playback tick: after [delayMs], show frame [next]. */
data class VizTick(val next: Int, val delayMs: Long)

/** A frame where playback pauses by itself, because something worth a look happens there. */
data class VizBreak(val step: Int, val label: String)

const val DEFAULT_FRAME_DELAY_MS = 1200L

/**
 * A setting the viewer can switch at any step, such as which item a visualization focuses on: [label] names it,
 * [options] are its values in order, [selected] is this visualization's.
 */
data class VizChoice(val label: String, val options: List<String>, val selected: String)

/** A solver walk-through rendered one frame at a time on the server. */
interface Visualization {
  val frameCount: Int

  /** Phases in order; each starts at a frame index. */
  val phases: List<VizPhase>

  /** [playing]: playback is running, so the frame is on screen for [playback]`(step).delayMs`. */
  fun FlowContent.renderFrame(step: Int, playing: Boolean)

  /** What playback does from [step]. Defaults to one frame at a time at a reading pace. */
  fun playback(step: Int): VizTick = VizTick(step + 1, DEFAULT_FRAME_DELAY_MS)

  /**
   * Frames where playback pauses, sorted by step. A tick that would skip over a break lands on it instead.
   * Pressing Play on a break resumes from it.
   */
  val breaks: List<VizBreak> get() = emptyList()

  /**
   * Details about [key] (something clicked in a frame) as of frame [step], served by `/solvers/{id}/viz/detail`.
   * Visualizations without clickable parts keep this default.
   */
  fun FlowContent.renderDetail(step: Int, key: String) {
    p(classes = "text-sm text-slate-400") { +"No details for $key." }
  }

  /** A setting shown beside the controls, switchable at any step; null for none. */
  val choice: VizChoice? get() = null

  /** This visualization with [choice] set to [option], one of its options. */
  fun choose(option: String): Visualization = this

  /** How [option] of [choice] looks in the picker; [compact] for the small one on the picker's button. */
  fun FlowContent.renderChoiceOption(option: String, compact: Boolean) {
    span(classes = "font-mono") { +option }
  }
}

/**
 * Ease-in playback over frames [first, first + frames]: [holdFrames] frames at [firstDelayMs] each,
 * then speed grows exponentially so the whole range takes about [durationMs].
 * Once a frame would last less than [minTickMs], ticks stay at [minTickMs] and skip frames instead.
 * Returns ticks keyed by the frame they start from.
 */
fun rampSchedule(
  first: Int,
  frames: Int,
  durationMs: Long,
  firstDelayMs: Long,
  holdFrames: Int,
  minTickMs: Long,
): TreeMap<Int, VizTick> {
  val ticks = TreeMap<Int, VizTick>()
  val hold = holdFrames.coerceIn(0, frames)
  for (i in 0 until hold) ticks[first + i] = VizTick(first + i + 1, firstDelayMs)

  val remaining = frames - hold
  val budget = (durationMs - hold * firstDelayMs).coerceAtLeast(minTickMs) / 1000.0
  if (remaining <= 0) return ticks

  // Speed v(t) = v0 * e^(a t) frames/s; frames shown by time t: P(t) = v0 / a * (e^(a t) - 1).
  val v0 = 1000.0 / firstDelayMs
  fun framesBy(a: Double, t: Double) = v0 / a * (exp(a * t) - 1)
  var lo = 1e-6
  var hi = 50.0
  repeat(100) {
    val mid = (lo + hi) / 2
    if (framesBy(mid, budget) < remaining) lo = mid else hi = mid
  }
  val a = (lo + hi) / 2
  fun timeOf(frame: Int) = ln(1 + a * frame / v0) / a

  var t = 0.0
  var pos = 0
  while (pos < remaining) {
    var tNext = timeOf(pos + 1)
    val next = if ((tNext - t) * 1000 >= minTickMs) {
      pos + 1
    } else {
      tNext = t + minTickMs / 1000.0
      floor(framesBy(a, tNext)).toInt().coerceIn(pos + 1, remaining)
    }
    ticks[first + hold + pos] = VizTick(first + hold + next, ((tNext - t) * 1000).roundToLong())
    t = tNext
    pos = next
  }
  return ticks
}

/**
 * Ease-in-out playback over frames [first, first + frames]: the first and last frames last [edgeDelayMs],
 * frames toward the middle speed up to [floorDelayMs] each, so the whole range takes about [durationMs].
 * Ticks never come faster than [minTickMs]; a faster stretch skips frames instead.
 * Returns ticks keyed by the frame they start from.
 */
fun easeInOutSchedule(
  first: Int,
  frames: Int,
  durationMs: Long,
  edgeDelayMs: Long,
  floorDelayMs: Double,
  minTickMs: Long,
): TreeMap<Int, VizTick> {
  val ticks = TreeMap<Int, VizTick>()
  if (frames <= 0) return ticks

  // Delay decays exponentially with the distance to the nearer end of the range.
  fun delay(a: Double, i: Int) = floorDelayMs + (edgeDelayMs - floorDelayMs) * exp(-a * minOf(i, frames - 1 - i))
  fun total(a: Double) = (0 until frames).sumOf { delay(a, it) }
  var lo = 0.0
  var hi = 50.0
  repeat(60) {
    val mid = (lo + hi) / 2
    if (total(mid) > durationMs) lo = mid else hi = mid
  }
  val a = hi

  var pos = 0
  while (pos < frames) {
    var acc = 0.0
    var next = pos
    while (next < frames && acc < minTickMs) acc += delay(a, next++)
    ticks[first + pos] = VizTick(first + next, acc.roundToLong())
    pos = next
  }
  return ticks
}

/** Tick for any frame inside a schedule, including frames a stride skipped over. */
fun TreeMap<Int, VizTick>.tickFor(step: Int): VizTick? = floorEntry(step)?.value?.takeIf { step < it.next }

/** One of a solver's visualizations, picked by [key] when a solver has several. */
class VizVariant(val key: String, val label: String, val factory: () -> Visualization)

object Visualizations {
  private val variants: Map<String, List<VizVariant>> = mapOf(
    "day1" to listOf(VizVariant("all", "Parts 1 & 2") { Day1Visualization(Day1Solver()) }),
    "day2" to listOf(
      VizVariant("part1", "Part 1") { Day2WalkVisualization(Day2Solver(), sortFirst = false) },
      VizVariant("part2", "Part 2") { Day2WalkVisualization(Day2Solver(), sortFirst = true) },
      VizVariant("part2-laps", "Part 2 · laps") { Day2Part2Visualization(Day2Solver()) },
    ),
    "day3" to listOf(VizVariant("all", "Parts 1 & 2") { Day3Visualization(Day3Solver()) }),
    "day4" to listOf(VizVariant("fast", "Part 2") { Day4Visualization.part2(Day4Solver()) }),
    "day5" to listOf(
      VizVariant("part1", "Part 1") { Day5Visualization(Day5Solver(), part = 1) },
      VizVariant("part2", "Part 2") { Day5Visualization(Day5Solver(), part = 2) },
    ),
    "day6" to listOf(VizVariant("all", "Parts 1 & 2") { Day6Visualization(Day6Solver()) }),
    "day9" to listOf(VizVariant("all", "Parts 1 & 2") { Day9Visualization(Day9Solver()) }),
    "day8" to listOf(
      VizVariant("part1", "Part 1") { Day8Visualization(Day8Solver(), part = 1) },
      VizVariant("part2", "Part 2") { Day8Visualization(Day8Solver(), part = 2) },
      VizVariant("part2-range", "Part 2 · ranges") { Day8RangeVisualization(Day8Solver()) },
    ),
    "day7" to listOf(VizVariant("all", "Parts 1 & 2") { Day7Visualization(Day7Solver()) }),
    "day10" to listOf(
      VizVariant("all", "Parts 1 & 2") { Day10Visualization(Day10Solver()) },
      VizVariant("play", "Play · keyboard") { Day10PlayVisualization(Day10Solver()) },
    ),
    "day11" to listOf(VizVariant("all", "Parts 1 & 2") { Day11Visualization(Day11Solver()) }),
    "day12" to listOf(
      VizVariant("steps", "Original algorithm") { Day12StepsVisualization(Day12Solver(), exact = false) },
      VizVariant("exact", "All entry point variant") { Day12StepsVisualization(Day12Solver(), exact = true) },
    ),
  )

  // Each visualization is built once per input; changing a solver's custom input drops its entries.
  private val cache = ConcurrentHashMap<String, Visualization>()

  /**
   * State for [solverId]'s visualization [variantKey] (the first one if unknown), or null if it has none.
   * Throws if the visualization cannot be built from the solver's input.
   */
  /**
   * [picking]: the option picker is open, which pauses playback; [resume]: playback ran before it opened, so picking
   * or closing starts it again.
   */
  fun state(
    solverId: String,
    variantKey: String?,
    step: Int,
    playing: Boolean,
    option: String? = null,
    picking: Boolean = false,
    resume: Boolean = false,
  ): VizState? {
    val options = variants[solverId] ?: return null
    val variant = options.firstOrNull { it.key == variantKey } ?: options.first()
    val base = cache.computeIfAbsent("$solverId/${variant.key}") {
      Solver.withInput(CustomInputs.get(solverId)) { variant.factory() }
    }
    // An unknown or default option keeps the base; others are built from it once and cached beside it.
    val choice = base.choice
    val viz = if (choice == null || option == null || option == choice.selected || option !in choice.options) base
    else cache.computeIfAbsent("$solverId/${variant.key}/$option") {
      Solver.withInput(CustomInputs.get(solverId)) { base.choose(option) }
    }
    return VizState(solverId, options, variant, viz, step, playing && !picking, picking && viz.choice != null, resume)
  }

  /** Forget [solverId]'s built visualizations, after its input changed. */
  fun invalidate(solverId: String) {
    cache.keys.removeIf { it.startsWith("$solverId/") }
  }
}

private fun Tag.hx(name: String, value: String) {
  attributes["hx-$name"] = value
}

class VizState(
  val solverId: String,
  val variants: List<VizVariant>,
  val variant: VizVariant,
  val viz: Visualization,
  step: Int,
  playing: Boolean,
  /** The option picker is open. */
  val picking: Boolean = false,
  /** Playback ran before the picker opened. */
  val resume: Boolean = false,
) {
  val last = viz.frameCount - 1
  val step = step.coerceIn(0, last)

  /** Playback stops by itself on the last frame. */
  val playing = playing && this.step < last

  /** The chosen option, carried along every link so it survives stepping, playing and switching variants. */
  val option: String? = viz.choice?.selected

  fun url(step: Int, play: Boolean = false, variant: VizVariant = this.variant, option: String? = this.option) =
    "/solvers/$solverId/viz?v=${variant.key}&step=$step&play=${if (play) 1 else 0}" +
      (option?.let { "&o=" + java.net.URLEncoder.encode(it, Charsets.UTF_8) } ?: "")
}

/** The #viz element as a standalone fragment, for HTMX outerHTML swaps. */
fun vizFragment(state: VizState): String = createHTML().div(classes = VIZ_ROOT_CLASSES) {
  id = "viz"
  vizBody(state)
}

/** The visualization's details about [key] at the state's step, for an HTMX innerHTML swap. */
fun vizDetailFragment(state: VizState, key: String): String = createHTML().div {
  with(state.viz) { renderDetail(state.step, key) }
}

/** A #viz element saying the visualization could not be built, for HTMX outerHTML swaps. */
fun vizErrorFragment(message: String): String = createHTML().div(classes = VIZ_ROOT_CLASSES) {
  id = "viz"
  vizError(message)
}

fun FlowContent.vizError(message: String) {
  p(classes = "text-sm text-rose-300") { +"Visualization failed for this input: $message" }
}

/** The #viz element embedded in a page, wrapped in the stable element HTMX syncs requests on. */
fun FlowContent.vizSection(state: VizState) {
  div {
    id = "viz-sync"
    div(classes = VIZ_ROOT_CLASSES) {
      id = "viz"
      vizBody(state)
    }
  }
}

private const val VIZ_ROOT_CLASSES = "space-y-4 rounded-lg border border-slate-800 bg-slate-900/40 p-4"

private fun FlowContent.vizBody(state: VizState) {
  vizControls(state)
  state.viz.breaks.firstOrNull { it.step == state.step }?.let { brk ->
    div(classes = "flex items-center gap-1.5 rounded-md border border-amber-700/60 bg-amber-950/30 px-3 py-1.5 text-sm text-amber-200") {
      icon(Icon.PAUSE)
      +brk.label
      if (!state.playing && state.step < state.last) span(classes = "text-amber-200/60") { +" · press Play to continue" }
    }
  }
  with(state.viz) { renderFrame(state.step, state.playing) }

  if (state.playing && state.step < state.last) {
    // Self-advancing: fires once after the delay, swapping in the next frame (which carries the next trigger).
    // A break between here and the next frame takes its place, and playback arrives there paused.
    val tick = state.viz.playback(state.step)
    val next = tick.next.coerceAtMost(state.last)
    val brk = state.viz.breaks.firstOrNull { it.step in (state.step + 1)..next }
    div {
      hx("get", state.url(brk?.step ?: next, play = brk == null))
      hx("trigger", "load delay:${tick.delayMs}ms")
      hx("target", "#viz")
      hx("swap", "outerHTML")
      hx("sync", "#viz-sync:replace")
    }
  }
}

/**
 * The [choice] button, and when [VizState.picking] its popup of every option. Opening it pauses playback; picking an
 * option or closing it keeps the step and starts playback again if it ran before.
 */
private fun FlowContent.vizPicker(state: VizState, choice: VizChoice) {
  val step = state.step
  val wasPlaying = state.playing || state.resume
  div(classes = "relative ml-auto") {
    button(
      classes = "inline-flex items-center gap-2 rounded-md border px-2 py-1 text-xs " +
        if (state.picking) "border-amber-500/70 bg-slate-800 text-amber-200" else "border-slate-700 bg-slate-800 text-slate-300 hover:bg-slate-700",
    ) {
      title = "Pick the ${choice.label.lowercase()}"
      hx("get", if (state.picking) state.url(step, play = state.resume) else state.url(step) + "&pick=1" + if (wasPlaying) "&wp=1" else "")
      hx("target", "#viz")
      hx("swap", "outerHTML")
      hx("sync", "#viz-sync:replace")
      +choice.label
      with(state.viz) { renderChoiceOption(choice.selected, compact = true) }
      unsafe { +"""<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" class="h-3.5 w-3.5"><path d="M7 10l5 5 5-5z"/></svg>""" }
    }
    if (state.picking) {
      // A click anywhere outside the popup closes it, like the × does.
      div(classes = "fixed inset-0 z-20 cursor-default") {
        attributes["aria-hidden"] = "true"
        hx("get", state.url(step, play = state.resume))
        hx("trigger", "click")
        hx("target", "#viz")
        hx("swap", "outerHTML")
        hx("sync", "#viz-sync:replace")
      }
      div(classes = "absolute right-0 top-full z-30 mt-2 w-[34rem] max-w-[90vw] rounded-lg border border-slate-700 bg-slate-900 p-3 shadow-2xl shadow-black/60") {
        div(classes = "mb-2 flex items-center justify-between text-xs text-slate-400") {
          span { +("Pick the ${choice.label.lowercase()}" + if (state.resume) " · playback resumes after" else "") }
          button(classes = "rounded px-1.5 text-base leading-none text-slate-400 hover:bg-slate-800 hover:text-slate-100") {
            title = "Close"
            attributes["aria-label"] = "Close"
            hx("get", state.url(step, play = state.resume))
            hx("target", "#viz")
            hx("swap", "outerHTML")
            hx("sync", "#viz-sync:replace")
            +"×"
          }
        }
        div(classes = "grid max-h-[60vh] grid-cols-6 gap-1.5 overflow-y-auto") {
          for (opt in choice.options) {
            val chosen = opt == choice.selected
            button(
              classes = "flex justify-center rounded-md p-1.5 " +
                if (chosen) "bg-amber-400/10 ring-2 ring-amber-400" else "hover:bg-slate-800 ring-1 ring-slate-800",
            ) {
              title = opt
              hx("get", state.url(step, play = state.resume, option = opt))
              hx("target", "#viz")
              hx("swap", "outerHTML")
              hx("sync", "#viz-sync:replace")
              with(state.viz) { renderChoiceOption(opt, compact = false) }
            }
          }
        }
      }
    }
  }
}

/**
 * Where Play goes from a paused frame. On a break the frame has already been shown (and animated), so playback moves
 * straight on to the next frame instead of showing it again; a break there is reached paused.
 */
private fun resumeUrl(state: VizState): String {
  val step = state.step
  if (state.viz.breaks.none { it.step == step }) return state.url(step, play = true)
  val next = state.viz.playback(step).next.coerceIn(step + 1, state.last)
  val brk = state.viz.breaks.firstOrNull { it.step in (step + 1)..next }
  return if (brk != null) state.url(brk.step) else state.url(next, play = next < state.last)
}

/** Playback control icons, as 24×24 SVG path data filled with the text color. */
private enum class Icon(val path: String) {
  PLAY("M7 5v14l11-7z"),
  PAUSE("M7 5h4v14H7zM13 5h4v14h-4z"),
  FAST_FORWARD("M3 6v12l8.5-6zM12 6v12l8.5-6z"),
  REWIND("M21 18V6l-8.5 6zM12 18V6l-8.5 6z"),
  REPLAY("M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z"),
}

private fun HTMLTag.icon(icon: Icon) {
  unsafe {
    +"""<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true" class="h-4 w-4 shrink-0"><path d="${icon.path}"/></svg>"""
  }
}

/** A control button: [icons] side by side, then [label] if any. [tip] is its tooltip and accessible name. */
private fun FlowContent.vizButton(
  url: String,
  icons: List<Icon>,
  tip: String,
  label: String? = null,
  enabled: Boolean = true,
  primary: Boolean = false,
) {
  button(
    classes = "inline-flex items-center gap-1.5 rounded-md py-1 text-sm " +
      if (primary) "bg-emerald-600 hover:bg-emerald-500 px-3 font-medium text-white"
      else "bg-slate-800 hover:bg-slate-700 disabled:opacity-40 px-2.5",
  ) {
    title = tip
    attributes["aria-label"] = tip
    disabled = !enabled
    hx("get", url)
    hx("target", "#viz")
    hx("swap", "outerHTML")
    hx("sync", "#viz-sync:replace")
    span(classes = "inline-flex -space-x-1") { icons.forEach { icon(it) } }
    if (label != null) +label
  }
}

private fun FlowContent.vizControls(state: VizState) {
  val step = state.step
  val last = state.last
  if (state.variants.size > 1) {
    div(classes = "flex gap-1 border-b border-slate-800") {
      for (variant in state.variants) {
        val active = variant.key == state.variant.key
        button(
          classes = "-mb-px border-b-2 px-3 py-1.5 text-sm " +
            if (active) "border-amber-400 text-amber-200" else "border-transparent text-slate-400 hover:text-slate-200",
        ) {
          disabled = active
          hx("get", state.url(0, variant = variant))
          hx("target", "#viz")
          hx("swap", "outerHTML")
          hx("sync", "#viz-sync:replace")
          +variant.label
        }
      }
    }
  }
  div(classes = "flex flex-wrap items-center gap-2") {
    vizButton(state.url(0), listOf(Icon.REWIND, Icon.REWIND), "Restart", enabled = step > 0)
    vizButton(state.url(step - 1), listOf(Icon.REWIND), "Previous step", enabled = step > 0)
    when {
      state.playing -> vizButton(state.url(step), listOf(Icon.PAUSE), "Pause", label = "Pause", primary = true)
      step >= last -> vizButton(state.url(0, play = true), listOf(Icon.REPLAY), "Replay from start", label = "Replay", primary = true)
      else -> vizButton(resumeUrl(state), listOf(Icon.PLAY), "Play", label = "Play", primary = true)
    }
    vizButton(state.url(step + 1), listOf(Icon.FAST_FORWARD), "Next step", enabled = step < last)
    vizButton(state.url(last), listOf(Icon.FAST_FORWARD, Icon.FAST_FORWARD), "Jump to end", enabled = step < last)

    state.viz.choice?.let { choice -> vizPicker(state, choice) }
    span(classes = (if (state.viz.choice == null) "ml-auto " else "") + "font-mono text-xs text-slate-500") { +"step $step / $last" }
  }

  // Phase timeline: segment width follows the number of frames in the phase.
  val phases = state.viz.phases
  div(classes = "flex gap-1") {
    phases.forEachIndexed { i, phase ->
      val end = phases.getOrNull(i + 1)?.start ?: state.viz.frameCount
      val active = step in phase.start until end
      val done = step >= end
      button(classes = "group flex-1 min-w-16 text-left") {
        style = "flex-grow:${end - phase.start}"
        hx("get", state.url(phase.start))
        hx("target", "#viz")
        hx("swap", "outerHTML")
        hx("sync", "#viz-sync:replace")
        div(
          classes = "h-1.5 rounded-full " + when {
            active -> "bg-amber-400"
            done -> "bg-emerald-600"
            else -> "bg-slate-700 group-hover:bg-slate-600"
          },
        ) {}
        div(classes = "mt-1 text-[11px] " + if (active) "text-amber-300" else "text-slate-500") { +phase.label }
      }
    }
  }
}
