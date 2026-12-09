package org.example.visualizer

/** Summary of a solver's input, with grid detection for character-map puzzles. */
data class InputPreview(
  val lines: List<String>,
  val isGrid: Boolean,
  val width: Int,
  val height: Int,
  val totalChars: Int,
  /** Char frequencies, most frequent first. */
  val charCounts: List<Pair<Char, Int>>,
) {
  companion object {
    fun of(rawLines: List<String>): InputPreview {
      val lines = rawLines.dropLastWhile { it.isEmpty() }
      val width = lines.firstOrNull()?.length ?: 0
      val isGrid = lines.size >= 2 && width >= 2 && lines.all { it.length == width }
      val counts = if (isGrid) {
        lines.flatMap { it.asIterable() }
          .groupingBy { it }
          .eachCount()
          .entries
          .sortedByDescending { it.value }
          .map { it.key to it.value }
      } else {
        emptyList()
      }
      return InputPreview(
        lines = lines,
        isGrid = isGrid,
        width = width,
        height = lines.size,
        totalChars = lines.sumOf { it.length },
        charCounts = counts,
      )
    }
  }

  /** Stable color per grid character: background-ish chars are dim, the rest take palette slots by frequency. */
  val colors: Map<Char, String> by lazy {
    val dim = setOf('.', ' ')
    var slot = 0
    charCounts.associate { (ch, _) ->
      ch to if (ch in dim) "#334155" else PALETTE[slot++ % PALETTE.size]
    }
  }
}

private val PALETTE = listOf(
  "#f8fafc", "#38bdf8", "#f472b6", "#facc15", "#4ade80", "#fb923c",
  "#a78bfa", "#f87171", "#2dd4bf", "#c084fc", "#a3e635", "#fda4af",
)
