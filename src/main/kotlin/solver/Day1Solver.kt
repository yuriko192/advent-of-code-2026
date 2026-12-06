package org.example.solver

class Day1Solver : Solver("day1.txt") {
  val inputMap by lazy {
    inputLines
      .groupingBy { it }
      .eachCount()
      .entries
      .sortedByDescending { it.value }
  }

  override fun solvePart1(): Long {
    val top3 = inputMap
      .take(3)
      .map { it.key to it.value }

    println("Top 3:")
    top3.forEach { (value, count) ->
      println("$value -> $count")
    }

    val product = if (top3.isEmpty()) {
      0L
    } else {
      top3.fold(1L) { acc, (key, _) -> acc * key.trim().toLong() }
    }
    println("Product: $product")
    return product
  }

  override fun solvePart2(): Long {
    val bot3 = inputMap
      .takeLast(3)
      .map { it.key to it.value }

    println("Bottom 3:")
    bot3.forEach { (value, count) ->
      println("$value -> $count")
    }

    val product = if (bot3.isEmpty()) {
      0L
    } else {
      bot3.fold(1L) { acc, (key, _) -> acc * key.trim().toLong() }
    }
    println("Product: $product")
    return product
  }


}
