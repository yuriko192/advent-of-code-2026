package org.example.visualizer

import org.example.solver.Solver
import java.io.ByteArrayOutputStream
import java.io.PrintStream

data class RunResult(
  val part: Int,
  val answer: String?,
  val error: Throwable?,
  val setupMillis: Double,
  val solveMillis: Double,
  val stdout: String,
  val stdoutTruncated: Boolean,
)

/**
 * Runs a solver part on a fresh instance, timing it and capturing anything it prints.
 * System.out is process-global, so runs are serialized.
 */
object SolverRunner {
  private const val MAX_STDOUT_CHARS = 100_000
  private val lock = Any()

  fun run(entry: SolverEntry, part: Int): RunResult = synchronized(lock) {
    require(part == 1 || part == 2) { "part must be 1 or 2" }

    val buffer = ByteArrayOutputStream()
    val originalOut = System.out
    val capture = PrintStream(buffer, true, Charsets.UTF_8)

    var answer: String? = null
    var error: Throwable? = null
    var setupNanos = 0L
    var solveNanos = 0L

    System.setOut(capture)
    try {
      val setupStart = System.nanoTime()
      val solver = Solver.withInput(CustomInputs.get(entry.id)) { entry.factory() }
      setupNanos = System.nanoTime() - setupStart

      val solveStart = System.nanoTime()
      val result = if (part == 1) solver.solvePart1() else solver.solvePart2()
      solveNanos = System.nanoTime() - solveStart
      answer = result.toString()
    } catch (t: Throwable) {
      error = t
    } finally {
      capture.flush()
      System.setOut(originalOut)
    }

    val output = buffer.toString(Charsets.UTF_8)
    val truncated = output.length > MAX_STDOUT_CHARS
    RunResult(
      part = part,
      answer = answer,
      error = error,
      setupMillis = setupNanos / 1_000_000.0,
      solveMillis = solveNanos / 1_000_000.0,
      stdout = if (truncated) output.take(MAX_STDOUT_CHARS) else output,
      stdoutTruncated = truncated,
    )
  }
}
