package org.example.solver

abstract class Solver(
  val inputFileName: String
) {
  val inputLines: List<String> = readInputLines()

  fun readInputLines(): List<String> {
    val resourcePath = "/input/$inputFileName"
    val stream = this::class.java.getResourceAsStream(resourcePath)
      ?: throw IllegalStateException("Input file not found: $resourcePath")
    return stream.bufferedReader().use { it.readLines() }
  }

  abstract fun solvePart1(): Any
  abstract fun solvePart2(): Any
}
