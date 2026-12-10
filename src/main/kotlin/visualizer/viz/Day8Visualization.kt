package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day8Solver
import java.util.Locale
import kotlin.math.sqrt

/**
 * Day 8 walk-through of one [part]. The seed grows block by block: iteration `i` (from 0) takes the `i + 1`
 * characters at 0-based positions `i..2i`, reverses them and appends them. Positions shown are 1-based.
 *
 * Part 1: the string is built exactly like [Day8Solver.generatePassword], one frame per iteration, until it covers
 * the password's last position. A frame highlights the source characters and types the reversed block onto the end.
 *
 * Part 2: the password starts [Day8Solver.largeStart] positions later, far too far to build. Each password character
 * is traced backwards like [Day8Solver.charAt]: one frame per hop, from the block holding the position to the
 * position in the earlier text that block copied, until the position lands inside the seed. Then the found character is
 * filled back up the chain, one frame per hop, from the seed to the block holding the password position.
 * Like [Day8RangeVisualization], every lookup stays on screen: each new block searched is drawn under the one that
 * led to it, down to the seed, and the fill-back fills the rows from the bottom up. Rows are per block and shared by all
 * characters: a block already looked up for an earlier character is reused, the new position highlighted in its row.
 * Only known characters are drawn: the seed, and positions filled by a fill-back so far; the rest show `?`.
 *
 * Frames animate within the time they are on screen; frames too short for that show their final state.
 */
class Day8Visualization(private val solver: Day8Solver, private val part: Int) : Visualization {
  private val seed = solver.seed
  private val seedLen = seed.length
  private val passLen = solver.passLen

  init {
    require(part == 1 || part == 2) { "part must be 1 or 2" }
    require(seedLen >= 2) { "Day 8 visualization needs a seed of at least 2 characters" }
    require(solver.passStart >= 1) { "password start must be at least 1" }
    require(passLen in 1..MAX_PASS_LEN) { "password length must be 1..$MAX_PASS_LEN" }
  }

  // ---------- part 1: expand the seed block by block ----------

  /** 0-based positions of the password's first and last character in part 1. */
  private val pass1First = solver.passStart - 1
  private val pass1Last = pass1First + passLen - 1

  /** The expanded string, and per block (iteration `i`) where it starts and the last source position it copies. */
  private val expanded: String
  private val blockStart: IntArray
  private val srcLast: IntArray

  /** Per position of [expanded]: the block that wrote it, or -1 for the seed. */
  private val blockOfPos: IntArray

  init {
    val target = if (part == 1) pass1Last + 1 else 0
    require(target <= PART1_MAX_LEN) { "part 1 draws at most $PART1_MAX_LEN characters; the password ends at ${target}" }
    // Same loop as Day8Solver.expandSeed, recording each block.
    val sb = StringBuilder(seed)
    val starts = ArrayList<Int>()
    val lasts = ArrayList<Int>()
    var i = 0
    while (sb.length < target) {
      val end = minOf(2 * i + 1, sb.length)
      starts += sb.length
      lasts += end - 1
      sb.append(sb.substring(i, end).reversed())
      i++
    }
    expanded = sb.toString()
    blockStart = starts.toIntArray()
    srcLast = lasts.toIntArray()
    blockOfPos = IntArray(expanded.length) { -1 }
    for (b in blockStart.indices) {
      val end = if (b + 1 < blockStart.size) blockStart[b + 1] else expanded.length
      for (p in blockStart[b] until end) blockOfPos[p] = b
    }
  }

  private val blockCount = blockStart.size
  private fun blockLen(b: Int) = srcLast[b] - b + 1

  // ---------- part 2: trace each character back to the seed ----------

  /** One hop: [pos] lies in block [block], which starts at [start]; it copies position [from]. All 0-based. */
  private class Hop(val pos: Long, val block: Long, val start: Long) {
    val offset get() = pos - start
    val from get() = 2 * block - offset
  }

  /** 0-based position of the password's first character in part 2. */
  private val pass2First = solver.passStart.toLong() - 1 + solver.largeStart

  /** Per password character: its hops, and the seed position it lands on. */
  private val hops: List<List<Hop>>
  private val landing: IntArray

  init {
    val all = ArrayList<List<Hop>>()
    val lands = IntArray(if (part == 2) passLen else 0)
    if (part == 2) {
      for (k in 0 until passLen) {
        val list = ArrayList<Hop>()
        var p = pass2First + k
        while (p >= seedLen) {
          val i = blockOf(p - seedLen)
          val hop = Hop(p, i, seedLen + tri(i))
          check(hop.from < p) { "trace does not move back from position ${p + 1}" }
          list += hop
          p = hop.from
        }
        all += list
        lands[k] = p.toInt()
      }
    }
    hops = all
    landing = lands
  }

  private val password2: String = String(CharArray(landing.size) { seed[landing[it]] })

  /** One position looked up: hop [j] of password character [k] (`j = hops[k].size` is the seed landing), [index]th overall. */
  private class Visit(val pos: Long, val k: Int, val j: Int, val index: Int)

  /** A block (or the seed: [SEED_NODE]) in the lookup tree, shared by every character whose trace passes through it. */
  private class LookupNode(val block: Long, val parent: LookupNode?, val firstVisit: Int) {
    val children = ArrayList<LookupNode>()
    val visits = ArrayList<Visit>()
  }

  /** Blocks holding a password position; a block reached again later is reused, not added again. */
  private val lookupRoots = ArrayList<LookupNode>()

  /** Per character and hop (the last entry is the seed landing): the visit's index and its node. */
  private val visitIndex: List<IntArray>
  private val visitNode: List<Array<LookupNode>>

  init {
    val byBlock = HashMap<Long, LookupNode>()
    var index = 0
    val indices = ArrayList<IntArray>()
    val nodes = ArrayList<Array<LookupNode>>()
    for (k in hops.indices) {
      val m = hops[k].size
      var parent: LookupNode? = null
      val ix = IntArray(m + 1)
      val nx = ArrayList<LookupNode>(m + 1)
      for (j in 0..m) {
        val block = if (j < m) hops[k][j].block else SEED_NODE
        val pos = if (j < m) hops[k][j].pos else landing[k].toLong()
        val node = byBlock.getOrPut(block) {
          LookupNode(block, parent, index).also { if (parent == null) lookupRoots += it else parent!!.children += it }
        }
        node.visits += Visit(pos, k, j, index)
        ix[j] = index++
        nx += node
        parent = node
      }
      indices += ix
      nodes += nx.toTypedArray()
    }
    visitIndex = indices
    visitNode = nodes
  }

  private val lastVisit = visitIndex.lastOrNull()?.last() ?: -1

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

  // Part 1: intro, one frame per block, result.
  private val part1Result = 1 + blockCount

  // Part 2: intro, then per character one frame per hop, one for the seed and one per hop filling back; result.
  private val charStart: IntArray = IntArray(hops.size).also { starts ->
    var f = 1
    hops.forEachIndexed { k, list -> starts[k] = f; f += 2 * list.size + 1 }
  }
  private val part2Result = 1 + hops.sumOf { 2 * it.size + 1 }

  /** Positions past the seed whose character is known before character [k] is traced: the earlier fill-backs. */
  private fun filledBefore(k: Int): Set<Long> = hops.take(k).flatMapTo(HashSet()) { list -> list.map { it.pos } }

  private fun isKnown(p: Long, known: Set<Long>) = p < seedLen || p in known

  override val frameCount: Int = if (part == 1) part1Result + 1 else part2Result + 1

  override val phases: List<VizPhase> = if (part == 1) {
    listOf(VizPhase("1 · Seed", 0), VizPhase("2 · Expand", 1), VizPhase("3 · Password", part1Result))
  } else {
    listOf(VizPhase("1 · Positions", 0), VizPhase("2 · Trace back", 1), VizPhase("3 · Password", part2Result))
  }

  override val breaks: List<VizBreak> = if (part == 1 || hops.isEmpty()) emptyList() else listOf(
    VizBreak(charStart[0] + hops[0].size, "First character traced back to the seed"),
  )

  private val playbackTicks = if (part == 1) {
    rampSchedule(1, blockCount, PART1_MS, PLAY1_FIRST_MS, 3, 80)
  } else {
    rampSchedule(1, part2Result - 1, PART2_MS, PLAY2_FIRST_MS, 4, 120)
  }

  override fun playback(step: Int): VizTick =
    if (step == 0) VizTick(1, INTRO_HOLD_MS) else playbackTicks.tickFor(step) ?: super.playback(step)

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    style { unsafe { +CSS } }
    fun budget(manual: Long) = if (playing) playback(step).delayMs else manual
    when {
      part == 1 && step == 0 -> part1Intro()
      part == 1 && step < part1Result -> part1Frame(step - 1, Anim(budget(MANUAL1_MS)))
      part == 1 -> part1Done()
      step == 0 -> part2Intro()
      step < part2Result -> {
        val k = charStart.indexOfLast { it <= step }
        val j = step - charStart[k]
        val m = hops[k].size
        val anim = Anim(budget(MANUAL2_MS))
        when {
          j < m -> hopFrame(k, j, anim)
          j == m -> landingFrame(k, anim)
          else -> fillFrame(k, 2 * m - j, anim)
        }
      }
      else -> part2Done()
    }
  }

  // ---------- part 1 ----------

  private fun FlowContent.part1Intro() {
    narrative {
      +"The seed has $seedLen characters. Iteration i (from 0) takes the i + 1 characters at positions i + 1 … 2i + 1, "
      +"reverses them and appends them to the end. Part 1 keeps going until the string reaches position ${pass1Last + 1}, "
      +"then reads the $passLen characters from position ${pass1First + 1}."
    }
    stats1(len = seedLen, block = -1)
    textStrip(seedLen, Anim(0)) { p -> cellClass(p, block = -1) to null }
  }

  private fun FlowContent.part1Frame(b: Int, anim: Anim) {
    val n = blockLen(b)
    val start = blockStart[b]
    val src = expanded.substring(b, srcLast[b] + 1)
    val newAt = { k: Int -> anim.at(.25 + .55 * k / n) }
    val newDur = anim.at(.12)

    narrative {
      +"Iteration $b: take the $n character${if (n == 1) "" else "s"} at positions ${b + 1} … ${srcLast[b] + 1}"
      span(classes = "text-amber-300") { +" (highlighted)" }
      +", reverse them and append them at positions ${start + 1} … ${start + n}"
      span(classes = "text-emerald-300") { +" (new)" }
      +"."
    }
    div(classes = "flex flex-wrap items-center gap-3 font-mono text-sm") {
      span(classes = "text-[11px] uppercase tracking-wider text-slate-500") { +"source" }
      span(classes = "d8-src rounded px-1") {
        anim.apply(this, "d8-in", anim.at(.05), anim.at(.15))
        +visible(src)
      }
      span(classes = "text-slate-500") { +"reverse →" }
      span(classes = "rounded px-1 d8-new") {
        anim.apply(this, "d8-in", anim.at(.2), anim.at(.15))
        +visible(src.reversed())
      }
    }
    stats1(len = start + n, block = b)
    textStrip(start + n, anim) { p ->
      val base = cellClass(p, block = b)
      if (p >= start) "$base d8-new" to (newAt(p - start) to newDur) else base to null
    }
  }

  private fun FlowContent.part1Done() {
    val answer = solver.solvePart1()
    narrative {
      +"The string is ${expanded.length} characters long, so it covers position ${pass1Last + 1}. "
      +"The password is the $passLen characters at positions ${pass1First + 1} … ${pass1Last + 1}."
    }
    stats1(len = expanded.length, block = blockCount - 1)
    textStrip(expanded.length, Anim(0)) { p ->
      val base = cellClass(p, block = -1)
      if (p in pass1First..pass1Last) "$base d8-pwhi" to null else base to null
    }
    div(classes = "flex flex-wrap gap-3") { answer("solvePart1()", answer) }
  }

  /** Classes for position [p] of the expanded string during block [block]: who wrote it, the source, the password. */
  private fun cellClass(p: Int, block: Int): String = buildString {
    val owner = blockOfPos[p]
    append(if (owner < 0) "d8-seed" else if (owner % 2 == 0) "d8-a" else "d8-b")
    if (block >= 0 && p in block..srcLast[block]) append(" d8-src")
    if (p in pass1First..pass1Last) append(" d8-pw")
  }

  private fun FlowContent.stats1(len: Int, block: Int) {
    val built = (minOf(len, pass1Last + 1) - pass1First).coerceIn(0, passLen)
    statLine {
      span { +"iteration "; span(classes = "text-amber-300") { +if (block < 0) "–" else "$block" }; +" / ${blockCount - 1}" }
      span { +"length "; span(classes = "text-emerald-300") { +"$len" }; +" / ${pass1Last + 1} needed" }
      span { +"password chars built "; span(classes = "text-base font-semibold text-emerald-300") { +"$built" }; +" / $passLen" }
    }
  }

  /**
   * The first [len] characters, soft-wrapped to the container's width.
   * [style] gives a position's classes and, if it animates, its start and duration (ms).
   */
  private fun FlowContent.textStrip(len: Int, anim: Anim, style: (Int) -> Pair<String, Pair<Long, Long>?>) {
    div(classes = "d8-str w-full font-mono text-sm leading-6 text-slate-300") {
      run {
        var p = 0
        while (p < len) {
          val (cls, timing) = style(p)
          if (timing != null) {
            span(classes = cls) {
              anim.apply(this, "d8-in", timing.first, timing.second)
              +visible(expanded[p].toString())
            }
            p++
            continue
          }
          // Run of positions sharing the same classes, drawn as one span.
          var q = p + 1
          while (q < len && style(q).let { it.second == null && it.first == cls }) q++
          span(classes = cls) { +visible(expanded.substring(p, q)) }
          p = q
        }
      }
    }
  }

  // ---------- part 2 ----------

  private fun FlowContent.part2Intro() {
    narrative {
      +"Part 2 · the password starts at position ${fmt(pass2First + 1)}, far too far to build the string. "
      +"Every block is a reversed copy of earlier text, so each character can be traced back instead: find the block "
      +"holding the position, step to the position it was copied from, and repeat until the position is inside the seed."
    }
    passwordStrip(resolved = 0, current = -1, popAt = null, anim = Anim(0))
    formulaPanel()
    div(classes = "space-y-1.5") {
      caption("seed")
      seedRow(highlight = -1, anim = Anim(0))
    }
  }

  private fun FlowContent.hopFrame(k: Int, j: Int, anim: Anim) {
    val hop = hops[k][j]
    val i = hop.block
    val n = i + 1
    narrative {
      +"Character ${k + 1} · hop ${j + 1}: position "
      span(classes = "font-semibold text-amber-300") { +fmt(hop.pos + 1) }
      +" is character ${fmt(hop.offset + 1)} of block ${fmt(i)} (positions ${fmt(hop.start + 1)} … ${fmt(hop.start + n)}). "
      +"That block is positions ${fmt(i + 1)} … ${fmt(2 * i + 1)} written backwards, so the character is a copy of position "
      span(classes = "font-semibold text-sky-300") { +fmt(hop.from + 1) }
      +", character ${fmt(hop.offset + 1)} from the end."
      val node = visitNode[k][j]
      if (node.firstVisit < visitIndex[k][j]) {
        span(classes = "text-amber-200") { +" Block ${fmt(i)} was looked up before, so its row is reused: the position is highlighted there." }
      }
    }
    passwordStrip(resolved = k, current = k, popAt = null, anim = anim)
    val at = visitIndex[k][j]
    lookupTree(TreeView(upTo = at, current = at, fill = null, source = null, known = filledBefore(k)), anim)
    seedPanel(highlight = -1, anim = Anim(0))
  }

  /**
   * Character [k], filling back hop [j]: the position that hop copies from is known by now, so the block's
   * position gets the same character. Hop 0 holds the password position.
   */
  private fun FlowContent.fillFrame(k: Int, j: Int, anim: Anim) {
    val hop = hops[k][j]
    val m = hops[k].size
    val ch = visible(password2[k].toString())
    val known = filledBefore(k) + hops[k].drop(j + 1).map { it.pos }
    narrative {
      +"Character ${k + 1} · fill back ${m - j} of $m: position "
      span(classes = "font-semibold text-sky-300") { +fmt(hop.from + 1) }
      +" is known: "
      span(classes = "font-mono font-semibold text-emerald-300") { +"'$ch'" }
      +". Block ${fmt(hop.block)} is positions ${fmt(hop.block + 1)} … ${fmt(2 * hop.block + 1)} written backwards, so position "
      span(classes = "font-semibold text-amber-300") { +fmt(hop.pos + 1) }
      +" gets '$ch' too."
      if (j == 0) span(classes = "text-emerald-300") { +" That is the password position: character ${k + 1} is '$ch'." }
    }
    passwordStrip(resolved = k, current = k, popAt = if (j == 0) anim.at(.7) else null, anim = anim)
    val ix = visitIndex[k]
    lookupTree(TreeView(upTo = ix[m], current = ix[j], fill = ix[j], source = ix[j + 1], known = known), anim)
    seedPanel(highlight = -1, anim = Anim(0))
  }

  /** What one frame shows of the lookup tree: visits up to [upTo], [current] looked up or filled, [fill] filling now. */
  private class TreeView(val upTo: Int, val current: Int, val fill: Int?, val source: Int?, val known: Set<Long>)

  /**
   * The lookups so far, like the range variant: one row per block looked up, shared by every character whose trace
   * passes through it. A block already on screen is reused, its new cell highlighted; a new block goes under the block
   * that led to it, and blocks reached from the same block sit side by side. The pane scrolls to keep the current cell
   * in view.
   */
  private fun FlowContent.lookupTree(view: TreeView, anim: Anim) {
    formulaPanel()
    div(classes = "space-y-1.5") {
      caption("lookups · one row per block, shared by all characters · hover a block for its formula")
      div(classes = "overflow-x-auto p-0.5 pb-1") {
        attributes["data-d8-lookups"] = "true"
        lookupLevel(lookupRoots, view, anim)
      }
    }
    script {
      unsafe {
        +"(()=>{const box=document.querySelector('#viz [data-d8-lookups]'),c=box&&box.querySelector('[data-d8-current]');"
        +"if(c)box.scrollLeft=Math.max(0,c.offsetLeft-box.clientWidth/2);})();"
      }
    }
  }

  /** [nodes] shown by [view]: one goes alone, several go side by side, each with its subtree under it. */
  private fun FlowContent.lookupLevel(nodes: List<LookupNode>, view: TreeView, anim: Anim) {
    val shown = nodes.filter { it.firstVisit <= view.upTo }
    when (shown.size) {
      0 -> {}
      1 -> lookupNode(shown[0], view, anim)
      else -> div(classes = "flex items-start gap-3") {
        for (node in shown) div(classes = "shrink-0") { lookupNode(node, view, anim) }
      }
    }
  }

  private fun FlowContent.lookupNode(node: LookupNode, view: TreeView, anim: Anim) {
    div(classes = "space-y-1") {
      lookupRow(node, view, anim)
      lookupLevel(node.children, view, anim)
    }
  }

  /**
   * [node]'s row: the cells around every position looked up in it so far, nearby ones merged into one stretch.
   * A looked-up cell shows its character once known, and the number of the password character it traces.
   */
  private fun FlowContent.lookupRow(node: LookupNode, view: TreeView, anim: Anim) {
    val visits = node.visits.filter { it.index <= view.upTo }
    // The latest visit of each position decides how its cell looks.
    val byPos = visits.associateBy { it.pos }
    val hasCurrent = visits.any { it.index == view.current }
    val hasSource = view.source != null && visits.any { it.index == view.source }
    val appears = node.firstVisit == view.current && view.fill == null
    val isSeed = node.block == SEED_NODE

    div {
      if (appears) anim.apply(this, "d8-in", anim.at(.02), anim.at(.15))
      node.parent?.let { parent ->
        p(classes = "pl-2 font-mono text-[10px] text-slate-500") {
          title = "block ${fmt(parent.block)} is positions ${fmt(parent.block + 1)} … ${fmt(2 * parent.block + 1)} written backwards"
          +"⇣ mirror of block ${fmt(parent.block)}"
        }
      }
      div(
        classes = "group mt-0.5 inline-block cursor-help rounded-md px-2 py-1.5 " + when {
          hasCurrent -> "bg-amber-400/10 ring-1 ring-amber-400/50"
          hasSource -> "bg-sky-400/5 ring-1 ring-sky-400/40"
          else -> "bg-slate-900/30 ring-1 ring-slate-800"
        },
      ) {
        div(classes = "flex flex-wrap items-center gap-x-2 gap-y-0.5 font-mono text-[11px]") {
          if (isSeed) {
            span(classes = "rounded bg-emerald-900/50 px-1.5 text-[10px] uppercase tracking-wider text-emerald-200") { +"seed · known" }
          } else {
            val start = seedLen + tri(node.block)
            span(classes = "rounded bg-sky-900/50 px-1.5 text-[10px] uppercase tracking-wider text-sky-200") {
              title = "positions ${fmt(start + 1)} … ${fmt(start + node.block + 1)}"
              +"block ${fmt(node.block)} · ${fmt(node.block + 1)} chars"
            }
          }
          span(classes = "text-slate-500") { +"${byPos.size} looked up" }
        }
        div(classes = "mt-1 flex items-start gap-0.5") {
          // Stretches of cells around the looked-up positions; overlapping or touching ones merge.
          val stretches = ArrayList<LongRange>()
          for (p in byPos.keys.sorted()) {
            var from = (p - CONTEXT).coerceAtLeast(0)
            var to = p + CONTEXT
            if (isSeed) to = to.coerceAtMost(seedLen - 1L)
            val last = stretches.lastOrNull()
            if (last != null && from <= last.last + 1) {
              from = last.first
              to = maxOf(to, last.last)
              stretches[stretches.lastIndex] = from..to
            } else {
              stretches += from..to
            }
          }
          stretches.forEachIndexed { s, range ->
            if (s > 0 || (range.first > 0 && !isBlockStart(range.first))) ellipsis()
            for (q in range) {
              if (isBlockStart(q)) span(classes = "mx-0.5 h-7 w-0.5 rounded bg-slate-400") {}
              val visit = byPos[q]
              if (visit == null) contextCell(q, view.known) else tracedCell(visit, view, anim, reused = !appears)
            }
          }
          stretches.lastOrNull()?.let { if (!isBlockStart(it.last + 1) && !isSeed) ellipsis() }
        }
        // On hover: how this block was found, with the numbers of its highlighted lookup, else its latest one.
        (visits.firstOrNull { it.index == view.current } ?: visits.lastOrNull())?.let {
          formulaCard(it, filling = it.index == view.current && view.fill == view.current)
        }
      }
    }
  }

  /**
   * The general formula of [formulaPanel] worked through for [visit]: how its position's block was found and where the
   * block copied it from; for the seed landing, the read. [filling]: the fill-back of this hop, which copies back.
   */
  private fun DIV.formulaCard(visit: Visit, filling: Boolean) {
    val idx = visit.pos
    val ch = visible(password2[visit.k].toString())
    val lines: List<Pair<String, String>> = if (visit.j < hops[visit.k].size) {
      val hop = hops[visit.k][visit.j]
      val i = hop.block
      val d = idx - seedLen
      buildList {
        add("idx" to "position − 1 = ${fmt(idx)}")
        add("d" to "idx − L = ${fmt(idx)} − $seedLen = ${fmt(d)}")
        add("i" to "⌊(√(1 + 8d) − 1) / 2⌋ = ${fmt(i)}")
        add("check" to "S(i) = ${fmt(tri(i))} ≤ d < S(i + 1) = ${fmt(tri(i + 1))}")
        add("start" to "L + S(i) = ${fmt(hop.start)}  (position ${fmt(hop.start + 1)})")
        add("offset" to "idx − start = ${fmt(hop.offset)}")
        add("idx′" to "2i − offset = ${fmt(2 * i)} − ${fmt(hop.offset)} = ${fmt(hop.from)}  (position ${fmt(hop.from + 1)})")
        if (filling) add("char" to "char(idx) = char(idx′) = '$ch'")
      }
    } else {
      listOf(
        "idx" to "position − 1 = ${fmt(idx)}",
        "seed" to "idx < L = $seedLen: inside the seed, stop",
        "char" to "seed[${fmt(idx)}] = '$ch'",
      )
    }
    div(classes = "mt-1.5 hidden rounded border border-amber-700/40 bg-slate-950/70 px-2 py-1 font-mono text-[10px] leading-4 group-hover:block") {
      p(classes = "text-slate-500") { +"character ${visit.k + 1} · position ${fmt(idx + 1)}" }
      table {
        tbody {
          for ((name, value) in lines) {
            tr {
              td(classes = "pr-2 text-right align-top text-amber-300/80") { +name }
              td(classes = "whitespace-nowrap text-slate-300") { +value }
            }
          }
        }
      }
    }
  }

  /** The general formula for tracing a position back one block, with this input's seed length. */
  private fun FlowContent.formulaPanel() {
    div(classes = "space-y-1.5") {
      caption("how a position is traced back · idx is 0-based (position − 1), L = seed length = $seedLen")
      pre(classes = "overflow-x-auto rounded bg-slate-950 px-3 py-2 text-xs leading-5 text-sky-300") {
        +"""S(n)   = n(n + 1) / 2              characters appended before block n (block n has n + 1)
d      = idx − L                     how far past the seed
i      = ⌊(√(1 + 8d) − 1) / 2⌋       the block holding idx: S(i) ≤ d < S(i + 1)
start  = L + S(i)                    where block i starts
offset = idx − start                 idx is character offset of block i
idx′   = 2i − offset                 block i is idx i … 2i reversed, so char(idx) = char(idx′)
repeat while idx′ ≥ L, then char = seed[idx′]"""
      }
    }
  }

  private fun DIV.contextCell(q: Long, known: Set<Long>) {
    val qKnown = isKnown(q, known)
    div(classes = "flex flex-col items-center") {
      span(classes = "d8-cell d8-sm border-slate-800 bg-slate-900/50 " + if (qKnown) "text-slate-500" else "text-slate-700") {
        +if (qKnown) visible(solver.charAt(seed, q).toString()) else "?"
      }
      span(classes = "font-mono text-[9px] text-transparent") { +"·" }
    }
  }

  /** A looked-up cell. [reused]: its row was already on screen, so a new lookup in it pulses to draw the eye. */
  private fun DIV.tracedCell(visit: Visit, view: TreeView, anim: Anim, reused: Boolean) {
    val ch = visible(password2[visit.k].toString())
    val known = isKnown(visit.pos, view.known)
    val isCurrent = visit.index == view.current
    val fillsNow = visit.index == view.fill
    val isSource = visit.index == view.source
    div(classes = "flex flex-col items-center") {
      if (isCurrent) attributes["data-d8-current"] = "true"
      val tone = when {
        fillsNow || known -> "border-emerald-600/60 bg-emerald-950/40 text-emerald-100"
        isCurrent -> "border-amber-500/70 bg-amber-950/40 text-amber-200 d8-ring-amber"
        else -> "border-dashed border-amber-700/60 bg-amber-950/20 text-amber-300/60"
      }
      span(classes = "d8-cell d8-sm $tone" + if (isCurrent && known && view.fill == null) " d8-ring-amber" else "") {
        title = "position ${fmt(visit.pos + 1)}, traced for password character ${visit.k + 1}"
        when {
          isSource -> anim.apply(this, "d8-pulse-sky", anim.at(.1), anim.at(.3))
          isCurrent && view.fill == null && (reused || known) -> anim.apply(this, "d8-pulse-amber", anim.at(.1), anim.at(.35))
        }
        when {
          fillsNow && !known -> fillIn(ch, anim.at(.45), anim)
          known || fillsNow -> +ch
          else -> +"?"
        }
      }
      span(classes = "font-mono text-[9px] " + if (isCurrent) "text-amber-300" else "text-slate-500") { +"#${visit.k + 1}" }
    }
  }

  private fun DIV.ellipsis() = span(classes = "self-center px-0.5 font-mono text-xs text-slate-600") { +"…" }

  /** Whether a block (or the first block after the seed) starts at 0-based position [p]. */
  private fun isBlockStart(p: Long): Boolean = p >= seedLen && tri(blockOf(p - seedLen)) == p - seedLen

  private fun FlowContent.seedPanel(highlight: Int, anim: Anim) {
    div(classes = "space-y-1.5") {
      caption("seed")
      seedRow(highlight = highlight, anim = anim)
    }
  }

  private fun FlowContent.landingFrame(k: Int, anim: Anim) {
    val at = landing[k]
    narrative {
      +"Character ${k + 1}: position "
      span(classes = "font-semibold text-sky-300") { +"${at + 1}" }
      +" is inside the seed, so the character is "
      span(classes = "font-mono font-semibold text-emerald-300") { +"'${visible(seed[at].toString())}'" }
      +". It took ${hops[k].size} hop${if (hops[k].size == 1) "" else "s"} from position ${fmt(pass2First + k + 1)}."
      if (hops[k].isNotEmpty()) +" Now fill it back up the chain, from the seed to the password position."
    }
    val m = hops[k].size
    passwordStrip(resolved = k, current = k, popAt = if (m == 0) anim.at(.4) else null, anim = anim)
    val visit = visitIndex[k][m]
    lookupTree(TreeView(upTo = visit, current = visit, fill = null, source = null, known = filledBefore(k)), anim)
    seedPanel(highlight = at, anim = anim)
  }

  private fun FlowContent.part2Done() {
    val answer = solver.solvePart2()
    narrative {
      +"All $passLen characters are traced back to the seed, "
      +"${hops.sumOf { it.size }} hops in all, without building the string."
      if (answer != password2) span(classes = "text-rose-300") { +" The trace gives $password2, which differs from the solver." }
    }
    passwordStrip(resolved = passLen, current = -1, popAt = null, anim = Anim(0))
    lookupTree(TreeView(upTo = lastVisit, current = -1, fill = null, source = null, known = filledBefore(passLen)), Anim(0))
    div(classes = "flex flex-wrap gap-3") { answer("solvePart2()", answer) }
  }

  /** The password: the first [resolved] characters are known, [current] is being traced and pops in at [popAt]. */
  private fun FlowContent.passwordStrip(resolved: Int, current: Int, popAt: Long?, anim: Anim) {
    div(classes = "space-y-1.5") {
      caption("password · positions ${fmt(pass2First + 1)} … ${fmt(pass2First + passLen)}")
      div(classes = "flex flex-wrap gap-1") {
        for (k in 0 until passLen) {
          val (tone, text) = when {
            k < resolved -> "border-emerald-700/60 bg-emerald-950/40 text-emerald-200" to visible(password2[k].toString())
            k == current && popAt != null -> "border-emerald-500 bg-emerald-900/50 text-emerald-100" to visible(password2[k].toString())
            k == current -> "border-amber-500/70 bg-amber-950/40 text-amber-200 d8-ring-amber" to "?"
            else -> "border-slate-800 bg-slate-950/60 text-slate-600" to "?"
          }
          span(classes = "d8-cell $tone") {
            if (k == current && popAt != null) anim.apply(this, "d8-pop", popAt, anim.at(.2))
            +text
          }
        }
      }
    }
  }

  /** `?` that turns into [value] at [at]; just [value] when the frame does not animate. */
  private fun HtmlInlineTag.fillIn(value: String, at: Long, anim: Anim) {
    if (!anim.on) {
      +value
      return
    }
    attributes["class"] = ((attributes["class"] ?: "") + " d8-fill").trim()
    span(classes = "d8-q") { anim.apply(this, "d8-out", at, anim.at(.1)); +"?" }
    span(classes = "d8-ch") { anim.apply(this, "d8-pop", at, anim.at(.2)); +value }
  }

  /** The seed's characters with their positions; [highlight] (0-based) pops at the frame's middle. */
  private fun FlowContent.seedRow(highlight: Int, anim: Anim) {
    div(classes = "flex flex-wrap gap-1") {
      for (p in 0 until seedLen) {
        div(classes = "flex flex-col items-center gap-0.5") {
          val hit = p == highlight
          span(
            classes = "d8-cell " + if (hit) "border-emerald-500 bg-emerald-900/50 text-emerald-100 d8-ring-sky" else "border-sky-800/60 bg-sky-950/30 text-sky-200",
          ) {
            if (hit) anim.apply(this, "d8-pulse-sky", anim.at(.15), anim.at(.3))
            +visible(seed[p].toString())
          }
          span(classes = "font-mono text-[9px] " + if (hit) "text-emerald-300" else "text-slate-600") { +"${p + 1}" }
        }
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

  private fun fmt(n: Long): String = String.format(Locale.ROOT, "%,d", n)
  private fun fmt(n: Int): String = fmt(n.toLong())

  /** Spaces drawn as a visible mark. */
  private fun visible(s: String) = s.replace(' ', '␣')

  private fun FlowContent.caption(text: String) =
    p(classes = "text-[11px] uppercase tracking-wider text-slate-500") { +text }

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
    /** Part 1 draws at most this many characters. */
    const val PART1_MAX_LEN = 10_000

    /** Longest password drawn. */
    const val MAX_PASS_LEN = 64

    /** Cells of surrounding text drawn on each side of a part 2 lookup's traced cell. */
    const val CONTEXT = 3L

    /** The lookup tree's node for the seed. */
    const val SEED_NODE = -1L

    const val INTRO_HOLD_MS = 3_000L

    /** Frame time when stepping by hand. */
    const val MANUAL1_MS = 2_200L
    const val MANUAL2_MS = 2_400L

    /** Playback of each part takes about this, starting at the first-frame times below and speeding up. */
    const val PART1_MS = 12_000L
    const val PLAY1_FIRST_MS = 1_500L
    const val PART2_MS = 40_000L
    const val PLAY2_FIRST_MS = 2_000L

    /** Frames shorter than this show their final state without animating. */
    const val MIN_ANIM_MS = 250L

    /**
     * Part 1 string: seed and alternating block tints, amber source, green new block, underlined password.
     * Part 2 cells: lookup rows in the range variant's style; the source of a fill pulses sky.
     */
    const val CSS = """
.d8-str { word-break: break-all; overflow-wrap: anywhere; white-space: pre-wrap; }
.d8-seed { background: rgba(56,189,248,.18); color: #bae6fd; }
.d8-a { background: rgba(51,65,85,.35); }
.d8-b { background: rgba(71,85,105,.7); }
.d8-src { background: rgba(251,191,36,.38) !important; color: #fde68a; }
.d8-new { background: rgba(16,185,129,.35) !important; color: #d1fae5; }
.d8-pw { text-decoration: underline; text-decoration-color: #34d399; text-decoration-thickness: 2px; text-underline-offset: 4px; }
.d8-pwhi { background: rgba(16,185,129,.5) !important; color: #ecfdf5; font-weight: 600; }
.d8-cell { display: inline-flex; align-items: center; justify-content: center; width: 1.75rem; height: 2rem;
  border-width: 1px; border-radius: .375rem; font-family: ui-monospace, monospace; font-size: .875rem; }
.d8-sm { width: 1.4rem; height: 1.75rem; }
@keyframes d8-in { from { opacity: 0; } to { opacity: 1; } }
@keyframes d8-out { from { opacity: 1; } to { opacity: 0; } }
.d8-out { animation: d8-out var(--d) ease-in var(--t) both; }
.d8-fill { position: relative; }
.d8-fill > .d8-ch { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; }
.d8-in { animation: d8-in var(--d) ease-out var(--t) both; }
@keyframes d8-pop { from { opacity: 0; transform: scale(1.8); } to { opacity: 1; transform: none; } }
.d8-pop { animation: d8-pop var(--d) ease-out var(--t) both; }
.d8-ring-amber { outline: 2px solid #fbbf24; outline-offset: 1px; }
.d8-ring-sky { outline: 2px solid #38bdf8; outline-offset: 1px; }
@keyframes d8-pulse-amber { 0%, 100% { box-shadow: 0 0 0 0 rgba(251,191,36,0); } 40% { box-shadow: 0 0 0 5px rgba(251,191,36,.8); } }
.d8-pulse-amber { animation: d8-pulse-amber var(--d) ease-out var(--t) both; }
@keyframes d8-pulse-sky { 0%, 100% { box-shadow: 0 0 0 0 rgba(56,189,248,0); } 40% { box-shadow: 0 0 0 5px rgba(56,189,248,.8); } }
.d8-pulse-sky { animation: d8-pulse-sky var(--d) ease-out var(--t) both; }
"""
  }
}
