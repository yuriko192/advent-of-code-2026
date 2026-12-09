package org.example.solver

abstract class Solver(
  val inputFileName: String
) {
  val inputLines: List<String> = inputOverride.get() ?: readInputLines()

  fun readInputLines(): List<String> {
    val resourcePath = "/input/$inputFileName"
    val stream = this::class.java.getResourceAsStream(resourcePath)
      ?: throw IllegalStateException("Input file not found: $resourcePath")
    return stream.bufferedReader().use { it.readLines() }
  }

  abstract fun solvePart1(): Any
  abstract fun solvePart2(): Any

  companion object {
    private val inputOverride = ThreadLocal<List<String>?>()

    /** Solvers constructed by [block] on this thread read [lines] instead of their input file; null keeps the file. */
    fun <T> withInput(lines: List<String>?, block: () -> T): T {
      if (lines == null) return block()
      val previous = inputOverride.get()
      inputOverride.set(lines)
      try {
        return block()
      } finally {
        inputOverride.set(previous)
      }
    }
  }
}
