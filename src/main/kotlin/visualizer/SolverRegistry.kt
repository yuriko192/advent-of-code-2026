package org.example.visualizer

import org.example.solver.Day10Solver
import org.example.solver.Day11Solver
import org.example.solver.Day12Solver
import org.example.solver.Day1Solver
import org.example.solver.Day2Solver
import org.example.solver.Day3Solver
import org.example.solver.Day4Solver
import org.example.solver.Day5Solver
import org.example.solver.Day6Solver
import org.example.solver.Day7Solver
import org.example.solver.Day8Solver
import org.example.solver.Day9Solver
import org.example.solver.Solver

data class SolverEntry(
  val id: String,
  val day: Int,
  val label: String,
  val factory: () -> Solver,
)

object SolverRegistry {
  val entries: List<SolverEntry> = listOf(
    SolverEntry("day1", 1, "Day 1", ::Day1Solver),
    SolverEntry("day2", 2, "Day 2", ::Day2Solver),
    SolverEntry("day3", 3, "Day 3", ::Day3Solver),
    SolverEntry("day4", 4, "Day 4", ::Day4Solver),
    SolverEntry("day5", 5, "Day 5", ::Day5Solver),
    SolverEntry("day6", 6, "Day 6", ::Day6Solver),
    SolverEntry("day7", 7, "Day 7", ::Day7Solver),
    SolverEntry("day8", 8, "Day 8", ::Day8Solver),
    SolverEntry("day9", 9, "Day 9", ::Day9Solver),
    SolverEntry("day10", 10, "Day 10", ::Day10Solver),
    SolverEntry("day11", 11, "Day 11", ::Day11Solver),
    SolverEntry("day12", 12, "Day 12", ::Day12Solver),
  )

  private val byId = entries.associateBy { it.id }

  fun find(id: String): SolverEntry? = byId[id]
}
