package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day8Solver
import java.util.Locale
import kotlin.math.sqrt

/**
 * Day 8 part 2, range variant: follows [Day8Solver.inversePasswordLookupRange] as [Day8Solver.solvePart2] calls it.
 *
 * The seed is first expanded like part 1 to `passLen * seedExpansionFactor` characters, so that stretch of the string
 * is known up front (prefilled). Then the whole password range is mapped back at once instead of one character at a
 * time. A range inside one block mirrors to the earlier text that block copied; a range crossing a block edge, or the
 * end of the expanded seed, is split in two. A range inside the expanded seed is read directly, all of it in one step.
 * Once a range's pieces are known, it fills from them: a mirror is its source reversed, a split is its halves joined.
 *
 * Frames follow the solver's recursion: one frame per range entered, and one per range filled from its pieces.
 * A range inside the expanded seed has no frame: it appears already filled in the frame of the range that led to it.
 * Every lookup stays on screen, its range drawn as `?` cells within its block until the way back fills them.
 * Positions shown are 1-based. Frames animate within the time they are on screen; frames too short show their final state.
 */
class Day8RangeVisualization(private val solver: Day8Solver) : Visualization {
  private val seed = solver.seed
  private val seedLen = seed.length.toLong()
  private val passLen = solver.passLen

  init {
    require(seedLen >= 2) { "Day 8 visualization needs a seed of at least 2 characters" }
    require(solver.passStart >= 1) { "password start must be at least 1" }
    require(passLen in 1..MAX_PASS_LEN) { "password length must be 1..$MAX_PASS_LEN" }
  }

  // ---------- expanded seed ----------

  private val targetLen = passLen * solver.seedExpansionFactor
  private val expanded: String = solver.expandSeed(seed, targetLen)
  private val expandedLen = expanded.length.toLong()
  private val expandBlocks: Int = if (expandedLen <= seedLen) 0 else (blockOf(expandedLen - 1 - seedLen) + 1).toInt()

  // ---------- range recursion ----------

  /** How a range is resolved: read from the expanded seed, split at its end or at a block edge, or mirrored. */
  private enum class Kind { LEAF, SEAM, BLOCKS, MIRROR }

  /** A 0-based range [left] … [right]; [block] is the block holding [left] (-1 if inside the expanded seed). */
  private class Node(val left: Long, val right: Long, val depth: Int, val kind: Kind, val block: Long) {
    val children = ArrayList<Node>()
    lateinit var text: String
    var blockStart = 0L
    var splitAt = 0L
    var enterAt = 0
    var filledAt = 0
    val len get() = (right - left + 1).toInt()
    val mapped get() = children.first()
  }

  /** One frame of the recursion: entering [node], or filling it from its pieces. */
  private class Event(val node: Node, val fill: Boolean)

  private val nodes = ArrayList<Node>()
  private val events = ArrayList<Event>()

  /** 0-based position of the password's first character in part 2. */
  private val passFirst = solver.passStart.toLong() - 1 + solver.largeStart

  private val root: Node = build(passFirst, passFirst + passLen - 1, 0)

  /**
   * Mirrors Day8Solver.sliceRange, recording each range in the order the solver visits it.
   * A range inside the expanded seed gets no frame of its own: it is known, and shows up already filled in the frame
   * of [parentEvent], the range that mapped or split into it.
   */
  private fun build(l: Long, r: Long, depth: Int, parentEvent: Int = -1): Node {
    check(depth < MAX_DEPTH) { "range trace too deep at positions ${l + 1} … ${r + 1}" }
    var block = -1L
    val kind = when {
      r < expandedLen -> Kind.LEAF
      l < expandedLen -> Kind.SEAM
      else -> {
        block = blockOf(l - seedLen)
        if (block == blockOf(r - seedLen)) Kind.MIRROR else Kind.BLOCKS
      }
    }
    val node = Node(l, r, depth, kind, block)
    nodes += node
    if (kind == Kind.LEAF && parentEvent >= 0) {
      node.enterAt = parentEvent
    } else {
      node.enterAt = events.size
      events += Event(node, fill = false)
    }
    val enter = node.enterAt
    when (kind) {
      Kind.LEAF -> node.text = expanded.substring(l.toInt(), r.toInt() + 1)
      Kind.SEAM, Kind.BLOCKS -> {
        node.splitAt = if (kind == Kind.SEAM) expandedLen - 1 else seedLen + tri(block + 1) - 1
        node.children += build(l, node.splitAt, depth + 1, enter)
        node.children += build(node.splitAt + 1, r, depth + 1, enter)
        node.text = node.children[0].text + node.children[1].text
      }
      Kind.MIRROR -> {
        node.blockStart = seedLen + tri(block)
        val child = build(2 * block - (r - node.blockStart), 2 * block - (l - node.blockStart), depth + 1, enter)
        node.children += child
        node.text = child.text.reversed()
      }
    }
    if (kind == Kind.LEAF) {
      node.filledAt = node.enterAt
    } else {
      node.filledAt = events.size
      events += Event(node, fill = true)
    }
    return node
  }

  /** `0 + 1 + … + n`: the characters appended before block `n` starts (block `k` has `k + 1`). */
  private fun tri(n: Long): Long = if (n % 2 == 0L) n / 2 * (n + 1) else n * ((n + 1) / 2)

  /** The block `i` with `tri(i) <= d < tri(i + 1)`, for `d` characters past the seed. */
  private fun blockOf(d: Long): Long {
    var i = ((sqrt(1.0 + 8.0 * d) - 1.0) / 2.0).toLong().coerceAtLeast(0)
    while (tri(i) > d) i--
    while (tri(i + 1) <= d) i++
    return i
  }

  // ---------- frames ----------

  private val firstEvent = 2
  private val resultFrame = firstEvent + events.size

  override val frameCount: Int = resultFrame + 1

  override val phases: List<VizPhase> = listOf(
    VizPhase("1 · Range", 0),
    VizPhase("2 · Expand seed", 1),
    VizPhase("3 · Map ranges", firstEvent),
    VizPhase("4 · Password", resultFrame),
  )

  override val breaks: List<VizBreak> = events.indexOfFirst { ev -> !ev.fill && ev.node.children.any { it.kind == Kind.LEAF } }
    .takeIf { it >= 0 }
    ?.let { listOf(VizBreak(firstEvent + it, "First range lands in the expanded seed")) }
    ?: emptyList()

  private val playbackTicks = rampSchedule(firstEvent, events.size, PLAY_MS, PLAY_FIRST_MS, 4, 150)

  override fun playback(step: Int): VizTick = when (step) {
    0 -> VizTick(1, INTRO_HOLD_MS)
    1 -> VizTick(firstEvent, EXPAND_HOLD_MS)
    else -> playbackTicks.tickFor(step) ?: super.playback(step)
  }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    style { unsafe { +CSS } }
    fun anim(manual: Long) = Anim(if (playing) playback(step).delayMs else manual)
    when {
      step == 0 -> intro()
      step == 1 -> expandFrame(anim(MANUAL_MS))
      step < resultFrame -> {
        val e = step - firstEvent
        val event = events[e]
        if (event.fill) fillFrame(event.node, e, anim(MANUAL_MS)) else enterFrame(event.node, e, anim(MANUAL_MS))
      }
      else -> done()
    }
  }

  private fun FlowContent.intro() {
    narrative {
      +"Part 2 · range variant. The password is positions ${fmt(passFirst + 1)} … ${fmt(passFirst + passLen)}. "
      +"Instead of tracing each character alone, the whole range is mapped back at once: inside one block it mirrors "
      +"to the text that block copied, across a block edge it splits in two. First the seed is expanded to "
      +"$passLen × ${solver.seedExpansionFactor} = $targetLen characters, so any range that lands there is read in one step."
    }
    passwordStrip(-1, Anim(0))
    div(classes = "space-y-1.5") {
      caption("seed · $seedLen chars")
      expandedStrip(seedLen.toInt(), highlight = emptyList(), newFrom = null, anim = Anim(0))
    }
  }

  private fun FlowContent.expandFrame(anim: Anim) {
    narrative {
      +"Expand the seed like part 1 until it has at least $targetLen characters: "
      span(classes = "font-semibold text-emerald-300") { +fmt(expandedLen) }
      +" characters after $expandBlocks block${if (expandBlocks == 1) "" else "s"}. "
      +"These positions are prefilled: a range that maps inside 1 … ${fmt(expandedLen)} is filled straight from here."
    }
    passwordStrip(-1, Anim(0))
    div(classes = "space-y-1.5") {
      caption("expanded seed · ${fmt(expandedLen)} chars · positions 1 … ${fmt(expandedLen)}")
      expandedStrip(expanded.length, highlight = emptyList(), newFrom = seedLen.toInt(), anim = anim)
    }
  }

  private fun FlowContent.enterFrame(node: Node, e: Int, anim: Anim) {
    val n = node.len
    narrative {
      +"Range "
      rangeSpan(node, "text-amber-300")
      +" (${plural(n, "char")}): "
      when (node.kind) {
        Kind.LEAF -> {
          +"inside the expanded seed, so all $n are already known: "
          known(node.text)
          +"."
        }
        Kind.SEAM -> {
          +"starts inside the expanded seed and runs past its end at ${fmt(expandedLen)}. Split it: "
          +"${fmt(node.left + 1)} … ${fmt(node.splitAt + 1)} is prefilled "
          known(node.children[0].text)
          +", ${fmt(node.splitAt + 2)} … ${fmt(node.right + 1)} still has to be mapped."
        }
        Kind.BLOCKS -> {
          +"crosses the end of block ${fmt(node.block)} at position ${fmt(node.splitAt + 1)}. "
          +"Split it into ${fmt(node.left + 1)} … ${fmt(node.splitAt + 1)} and ${fmt(node.splitAt + 2)} … ${fmt(node.right + 1)} "
          +"and map each piece."
        }
        Kind.MIRROR -> {
          val i = node.block
          val m = node.mapped
          +"inside block ${fmt(i)} (${plural(i + 1, "char")}, positions ${fmt(node.blockStart + 1)} … ${fmt(node.blockStart + i + 1)}). "
          +"That block is positions ${fmt(i + 1)} … ${fmt(2 * i + 1)} written backwards, so the range is positions "
          span(classes = "font-semibold text-sky-300") { +"${fmt(m.left + 1)} … ${fmt(m.right + 1)}" }
          +" read right to left."
          if (m.kind == Kind.LEAF) {
            +" Those are prefilled: "
            known(m.text)
            +"."
          }
        }
      }
    }
    passwordStrip(e, anim)
    lookups(e, node, fill = false, anim = anim)
    expandedPanel(node.children.filter { it.kind == Kind.LEAF }.map { it.left..it.right })
  }

  private fun FlowContent.fillFrame(node: Node, e: Int, anim: Anim) {
    narrative {
      +"Range "
      rangeSpan(node, "text-amber-300")
      +" fills from its pieces: "
      when (node.kind) {
        Kind.MIRROR -> {
          val m = node.mapped
          +"positions ${fmt(m.left + 1)} … ${fmt(m.right + 1)} are "
          span(classes = "font-mono text-sky-300") { +"'${visible(m.text)}'" }
          +", reversed "
        }
        else -> {
          span(classes = "font-mono text-sky-300") { +"'${visible(node.children[0].text)}'" }
          +" + "
          span(classes = "font-mono text-sky-300") { +"'${visible(node.children[1].text)}'" }
          +" joined "
        }
      }
      +"gives "
      known(node.text)
      +"."
      if (node === root) span(classes = "text-emerald-300") { +" That is the password." }
    }
    passwordStrip(e, anim)
    lookups(e, node, fill = true, anim = anim)
    expandedPanel(emptyList())
  }

  private fun FlowContent.done() {
    val answer = solver.solvePart2()
    val count = { k: Kind -> nodes.count { it.kind == k } }
    narrative {
      +"The password range resolved through ${plural(nodes.size, "range")}: ${plural(count(Kind.MIRROR), "mirror")}, "
      +"${plural(count(Kind.BLOCKS) + count(Kind.SEAM), "split")} and ${plural(count(Kind.LEAF), "read")} "
      +"from the ${fmt(expandedLen)}-character expanded seed, without building the string."
      if (answer != root.text) span(classes = "text-rose-300") { +" The trace gives ${root.text}, which differs from the solver." }
    }
    passwordStrip(events.size, Anim(0))
    lookups(events.size, null, fill = false, anim = Anim(0))
    div(classes = "flex flex-wrap gap-3") { answer("solvePart2()", answer) }
  }

  // ---------- lookups ----------

  /**
   * Every range entered by event [e], laid out as the solver's recursion tree; earlier lookups stay on screen.
   * A mirror's lookup goes under it; a split's pieces go side by side under it, left piece on the left, right piece on
   * the right, so nested splits spread into left, middle and right columns.
   * A row shows its range's cells inside a few cells of surrounding text, with a bar at each block edge.
   * The range's cells are `?` until it is filled. Each row animates only in the frame its state changes:
   * it fades in when entered, and when [fill]ing [current] its cells fill while the pieces they come from pulse.
   */
  private fun FlowContent.lookups(e: Int, current: Node?, fill: Boolean, anim: Anim) {
    div(classes = "space-y-1.5") {
      caption("lookups")
      div(classes = "overflow-x-auto p-0.5 pb-1") { lookupTree(root, via = null, e, current, fill, anim) }
    }
  }

  /** [node]'s row, then its lookups below it. [via]: how its parent led here, drawn above the row. */
  private fun FlowContent.lookupTree(node: Node, via: String?, e: Int, current: Node?, fill: Boolean, anim: Anim) {
    if (node.enterAt > e) return
    div(classes = "space-y-1") {
      lookupRow(node, via, e, current, fill, anim)
      val shown = node.children.filter { it.enterAt <= e }
      when {
        shown.isEmpty() -> {}
        node.kind == Kind.MIRROR -> lookupTree(shown[0], "⇣ mirror · read right to left", e, current, fill, anim)
        else -> div(classes = "flex items-start gap-3") {
          node.children.forEachIndexed { idx, child ->
            // Columns keep their content's width, so a block row never wraps; the lookups pane scrolls if needed.
            div(classes = "shrink-0") {
              lookupTree(child, if (idx == 0) "↙ left piece" else "↘ right piece", e, current, fill, anim)
            }
          }
        }
      }
    }
  }

  private fun FlowContent.lookupRow(node: Node, via: String?, e: Int, current: Node?, fill: Boolean, anim: Anim) {
    val isCurrent = node === current
    val appears = !fill && node.enterAt == e
    val fillsNow = fill && isCurrent
    val isSource = fill && current != null && node in current.children
    val filled = node.filledAt <= e && !fillsNow
    val n = node.len

    div {
      // Fade in on the frame the lookup appears; a prefilled piece comes in after the range that maps to it.
      if (appears) anim.apply(this, "d8r-in", anim.at(if (isCurrent) .02 else .35), anim.at(.15))
      if (via != null) p(classes = "pl-2 font-mono text-[10px] text-slate-500") { +via }
      div(
        classes = "mt-0.5 rounded-md px-2 py-1.5 " + when {
          isCurrent -> "bg-amber-400/10 ring-1 ring-amber-400/50"
          isSource -> "bg-sky-400/5 ring-1 ring-sky-400/40"
          else -> "bg-slate-900/30 ring-1 ring-slate-800"
        },
      ) {
        div(classes = "flex flex-wrap items-center gap-x-2 gap-y-0.5 font-mono text-[11px]") {
          span(classes = if (isCurrent) "text-amber-200" else "text-slate-400") {
            +"${fmt(node.left + 1)} … ${fmt(node.right + 1)} · ${plural(n, "char")}"
          }
          span(classes = "rounded px-1.5 text-[10px] uppercase tracking-wider " + kindTone(node.kind)) { +kindLabel(node) }
        }
        div(classes = "mt-1 flex flex-wrap items-stretch gap-0.5") {
          val from = (node.left - CONTEXT).coerceAtLeast(0)
          val to = node.right + CONTEXT
          if (from > 0 && !isBlockStart(from)) ellipsis()
          for (p in from..to) {
            if (isBlockStart(p)) span(classes = "mx-0.5 w-0.5 rounded bg-slate-400") {}
            val k = (p - node.left).toInt()
            if (p in node.left..node.right) {
              rangeCell(node, k, filled, fillsNow, isSource, current, anim)
            } else {
              span(classes = "d8r-cell d8r-ctx border-slate-800 bg-slate-900/50 " + if (p < expandedLen) "text-slate-500" else "text-slate-700") {
                +if (p < expandedLen) visible(expanded[p.toInt()].toString()) else "?"
              }
            }
          }
          if (!isBlockStart(to + 1)) ellipsis()
        }
      }
    }
  }

  /** Cell [k] of [node]'s range: `?` placeholder, filled character, filling now, or pulsing as [current]'s source. */
  private fun DIV.rangeCell(node: Node, k: Int, filled: Boolean, fillsNow: Boolean, isSource: Boolean, current: Node?, anim: Anim) {
    val n = node.len
    val ch = visible(node.text[k].toString())
    val tone = when {
      fillsNow || filled -> "border-emerald-600/60 bg-emerald-950/40 text-emerald-100"
      node === current -> "border-amber-500/70 bg-amber-950/40 text-amber-200 d8r-ring-amber"
      else -> "border-dashed border-amber-700/60 bg-amber-950/20 text-amber-300/60"
    }
    span(classes = "d8r-cell $tone") {
      when {
        fillsNow -> {
          // A mirror is written right to left while its source is read left to right; a split fills left to right.
          val order = if (node.kind == Kind.MIRROR) n - 1 - k else k
          fillIn(ch, fillTime(order, n, anim), anim)
        }
        isSource && current != null -> {
          val order = if (current.kind == Kind.MIRROR) k else (node.left - current.left).toInt() + k
          anim.apply(this, "d8r-pulse-sky", fillTime(order, current.len, anim), anim.at(.2))
          +ch
        }
        filled -> +ch
        else -> +"?"
      }
    }
  }

  private fun fillTime(order: Int, n: Int, anim: Anim) = anim.at(.15 + .6 * order / n)

  private fun DIV.ellipsis() = span(classes = "self-center px-0.5 font-mono text-xs text-slate-600") { +"…" }

  /** Whether a block (or the first block after the seed) starts at 0-based position [p]. */
  private fun isBlockStart(p: Long): Boolean = p >= seedLen && tri(blockOf(p - seedLen)) == p - seedLen

  private fun kindLabel(node: Node) = when (node.kind) {
    Kind.LEAF -> "expanded seed · prefilled"
    Kind.SEAM -> "split · seed end"
    Kind.BLOCKS -> "split · block ${fmt(node.block)} end"
    Kind.MIRROR -> "mirror · block ${fmt(node.block)} · ${plural(node.block + 1, "char")}"
  }

  private fun kindTone(kind: Kind) = when (kind) {
    Kind.LEAF -> "bg-emerald-900/50 text-emerald-200"
    Kind.SEAM, Kind.BLOCKS -> "bg-violet-900/50 text-violet-200"
    Kind.MIRROR -> "bg-sky-900/50 text-sky-200"
  }

  private fun FlowContent.expandedPanel(highlight: List<LongRange>) {
    div(classes = "space-y-1.5") {
      caption("expanded seed · prefilled · positions 1 … ${fmt(expandedLen)}")
      expandedStrip(expanded.length, highlight, newFrom = null, anim = Anim(0))
    }
  }

  /**
   * The first [len] characters of the expanded seed: the seed and each block tinted apart, [highlight] in amber.
   * Characters from [newFrom] on fade in one block at a time.
   */
  private fun FlowContent.expandedStrip(len: Int, highlight: List<LongRange>, newFrom: Int?, anim: Anim) {
    div(classes = "d8r-str w-full font-mono text-sm leading-6 text-slate-300") {
      for (p in 0 until len) {
        val block = if (p < seedLen) -1 else blockOf(p - seedLen).toInt()
        val tint = when {
          highlight.any { p.toLong() in it } -> "d8r-hi"
          block < 0 -> "d8r-seed"
          block % 2 == 0 -> "d8r-a"
          else -> "d8r-b"
        }
        span(classes = tint) {
          if (newFrom != null && p >= newFrom && expandBlocks > 0) {
            anim.apply(this, "d8r-in", anim.at(.1 + .7 * block / expandBlocks), anim.at(.15))
          }
          +visible(expanded[p].toString())
        }
      }
    }
  }

  /** The password: unknown until the root range fills, at event [e] it pops in. */
  private fun FlowContent.passwordStrip(e: Int, anim: Anim) {
    div(classes = "space-y-1.5") {
      caption("password · positions ${fmt(passFirst + 1)} … ${fmt(passFirst + passLen)}")
      div(classes = "flex flex-wrap gap-0.5") {
        for (k in 0 until passLen) {
          val tone = if (e >= root.filledAt) "border-emerald-700/60 bg-emerald-950/40 text-emerald-200" else "border-slate-800 bg-slate-950/60 text-slate-600"
          span(classes = "d8r-cell $tone") {
            when {
              e == root.filledAt -> fillIn(visible(root.text[k].toString()), anim.at(.85), anim)
              e > root.filledAt -> +visible(root.text[k].toString())
              else -> +"?"
            }
          }
        }
      }
    }
  }

  // ---------- building blocks ----------

  /** `?` that turns into [value] at [at]; just [value] when the frame does not animate. */
  private fun SPAN.fillIn(value: String, at: Long, anim: Anim) {
    if (!anim.on) {
      +value
      return
    }
    attributes["class"] = ((attributes["class"] ?: "") + " d8r-fill").trim()
    span(classes = "d8r-q") { anim.apply(this, "d8r-out", at, anim.at(.1)); +"?" }
    span(classes = "d8r-ch") { anim.apply(this, "d8r-pop", at, anim.at(.2)); +value }
  }

  private fun P.known(text: String) =
    span(classes = "font-mono font-semibold text-emerald-300") { +"'${visible(text)}'" }

  private fun P.rangeSpan(node: Node, tone: String) =
    span(classes = "font-semibold $tone") { +"${fmt(node.left + 1)} … ${fmt(node.right + 1)}" }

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

  private fun fmt(n: Long): String = String.format(Locale.ROOT, "%,d", n)
  private fun fmt(n: Int): String = fmt(n.toLong())
  private fun plural(n: Long, word: String) = "${fmt(n)} $word${if (n == 1L) "" else "s"}"
  private fun plural(n: Int, word: String) = plural(n.toLong(), word)

  /** Spaces drawn as a visible mark. */
  private fun visible(s: String) = s.replace(' ', '␣')

  private fun FlowContent.caption(text: String) =
    p(classes = "text-[11px] uppercase tracking-wider text-slate-500") { +text }

  private fun FlowContent.narrative(block: P.() -> Unit) = p(classes = "text-sm text-slate-300 min-h-10", block = block)

  private fun FlowContent.answer(name: String, value: String) {
    div(classes = "rounded-lg border border-emerald-700/60 bg-emerald-950/30 p-3 font-mono text-sm") {
      span(classes = "text-slate-400") { +"$name = " }
      span(classes = "text-lg font-semibold text-emerald-300") { +value }
    }
  }

  private companion object {
    /** Longest password drawn. */
    const val MAX_PASS_LEN = 64

    /** Cells of surrounding text drawn on each side of a lookup's range. */
    const val CONTEXT = 3L

    /** Guard against a range that never reaches the expanded seed. */
    const val MAX_DEPTH = 2_000

    const val INTRO_HOLD_MS = 3_000L
    const val EXPAND_HOLD_MS = 3_000L

    /** Frame time when stepping by hand. */
    const val MANUAL_MS = 2_400L

    /** Playback of the range frames takes about this, starting at the first-frame time below and speeding up. */
    const val PLAY_MS = 30_000L
    const val PLAY_FIRST_MS = 2_400L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /** Expanded seed: seed and alternating block tints, amber for prefilled pieces just reached. Cells pulse and pop like part 2. */
    const val CSS = """
.d8r-str { word-break: break-all; overflow-wrap: anywhere; white-space: pre-wrap; }
.d8r-seed { background: rgba(56,189,248,.18); color: #bae6fd; }
.d8r-a { background: rgba(51,65,85,.35); }
.d8r-b { background: rgba(71,85,105,.7); }
.d8r-hi { background: rgba(251,191,36,.45); color: #fef3c7; font-weight: 600; }
.d8r-cell { display: inline-flex; align-items: center; justify-content: center; width: 1.4rem; height: 1.75rem;
  border-width: 1px; border-radius: .375rem; font-family: ui-monospace, monospace; font-size: .875rem; }
@keyframes d8r-in { from { opacity: 0; } to { opacity: 1; } }
.d8r-in { animation: d8r-in var(--d) ease-out var(--t) both; }
@keyframes d8r-out { from { opacity: 1; } to { opacity: 0; } }
.d8r-out { animation: d8r-out var(--d) ease-in var(--t) both; }
.d8r-fill { position: relative; }
.d8r-fill > .d8r-ch { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; }
@keyframes d8r-pop { from { opacity: 0; transform: scale(1.8); } to { opacity: 1; transform: none; } }
.d8r-pop { animation: d8r-pop var(--d) ease-out var(--t) both; }
.d8r-ring-amber { outline: 2px solid #fbbf24; outline-offset: 1px; }
@keyframes d8r-pulse-sky { 0%, 100% { box-shadow: 0 0 0 0 rgba(56,189,248,0); } 40% { box-shadow: 0 0 0 4px rgba(56,189,248,.8); } }
.d8r-pulse-sky { animation: d8r-pulse-sky var(--d) ease-out var(--t) both; }
"""
  }
}
