package org.example

import org.example.solver.Day6SolverOptimized
import org.example.solver.Solver

fun main() {
  val solver: Solver = Day6SolverOptimized()
  println("Part 1: ${solver.solvePart1()}")
  println("Part 2: ${solver.solvePart2()}")
}
