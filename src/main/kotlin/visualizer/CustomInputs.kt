package org.example.visualizer

import java.util.concurrent.ConcurrentHashMap

/** Input pasted in the UI, per solver id. Solvers without one read their input file. In memory only. */
object CustomInputs {
  private val inputs = ConcurrentHashMap<String, List<String>>()

  fun get(solverId: String): List<String>? = inputs[solverId]

  /** Stores [text] split into lines like a file read; blank text clears the custom input. */
  fun set(solverId: String, text: String) {
    if (text.isBlank()) {
      inputs.remove(solverId)
      return
    }
    val lines = text.replace("\r\n", "\n").lines()
    inputs[solverId] = if (lines.last().isEmpty()) lines.dropLast(1) else lines
  }

  fun clear(solverId: String) {
    inputs.remove(solverId)
  }
}
