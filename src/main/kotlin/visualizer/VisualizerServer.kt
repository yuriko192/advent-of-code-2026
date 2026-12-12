package org.example.visualizer

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.html.respondHtml
import io.ktor.server.netty.Netty
import io.ktor.server.request.header
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.FlowContent
import org.example.visualizer.viz.Visualizations
import org.example.visualizer.viz.vizDetailFragment
import org.example.visualizer.viz.vizErrorFragment
import org.example.visualizer.viz.vizFragment

fun main() {
  val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
  println("Solver visualizer on http://localhost:$port")
  embeddedServer(Netty, port = port, host = "127.0.0.1", module = Application::visualizer)
    .start(wait = true)
}

private val RoutingCall.isHtmx: Boolean get() = request.header("HX-Request") == "true"

private suspend fun RoutingCall.respondFragment(html: String) =
  respondText(html, ContentType.Text.Html)

private fun Throwable.describe(): String = "${this::class.simpleName}: ${message.orEmpty()}"

/** The solver panel, on its current input (custom if set, else the input file). */
private suspend fun RoutingCall.respondSolver(entry: SolverEntry, fullPage: Boolean) {
  val custom = CustomInputs.get(entry.id)
  // Constructing a solver reads its input file, unless a custom input replaces it.
  val (lines, inputLabel) = withContext(Dispatchers.IO) {
    if (custom != null) custom to "custom input · ${custom.size} lines"
    else entry.factory().let { it.inputLines to "input/${it.inputFileName}" }
  }
  val preview = InputPreview.of(lines)
  val viz = withContext(Dispatchers.IO) {
    runCatching { Visualizations.state(entry.id, variantKey = null, step = 0, playing = false) }
  }
  val panel: FlowContent.() -> Unit = {
    solverPanel(entry, inputLabel, custom, preview, viz.getOrNull(), viz.exceptionOrNull()?.describe())
  }

  if (fullPage) {
    respondHtml { page(entry.id) { panel() } }
  } else {
    respondFragment(fragment { panel() } + sidebarOob(entry.id))
  }
}

fun Application.visualizer() {
  routing {
    get("/") {
      call.respondHtml { page(activeId = null) { welcomePanel() } }
    }

    get("/solvers/{id}") {
      val entry = SolverRegistry.find(call.parameters["id"].orEmpty())
        ?: return@get call.respondText("Unknown solver", status = HttpStatusCode.NotFound)
      call.respondSolver(entry, fullPage = !call.isHtmx)
    }

    // Custom input: the form posts the pasted text; blank text goes back to the input file.
    post("/solvers/{id}/input") {
      val entry = SolverRegistry.find(call.parameters["id"].orEmpty())
        ?: return@post call.respondText("Unknown solver", status = HttpStatusCode.NotFound)
      CustomInputs.set(entry.id, call.receiveParameters()["input"].orEmpty())
      Visualizations.invalidate(entry.id)
      call.respondSolver(entry, fullPage = false)
    }

    post("/solvers/{id}/input/reset") {
      val entry = SolverRegistry.find(call.parameters["id"].orEmpty())
        ?: return@post call.respondText("Unknown solver", status = HttpStatusCode.NotFound)
      CustomInputs.clear(entry.id)
      Visualizations.invalidate(entry.id)
      call.respondSolver(entry, fullPage = false)
    }

    get("/solvers/{id}/viz") {
      val id = call.parameters["id"].orEmpty()
      val params = call.request.queryParameters
      val state = withContext(Dispatchers.IO) {
        runCatching {
          Visualizations.state(
            solverId = id,
            variantKey = params["v"],
            step = params["step"]?.toIntOrNull() ?: 0,
            playing = params["play"] == "1",
            option = params["o"],
            picking = params["pick"] == "1",
            resume = params["wp"] == "1",
          )
        }
      }.getOrElse { return@get call.respondFragment(vizErrorFragment(it.describe())) }
        ?: return@get call.respondText("No visualization for $id", status = HttpStatusCode.NotFound)
      call.respondFragment(vizFragment(state))
    }

    // Details about something clicked in a visualization frame, as of that frame.
    get("/solvers/{id}/viz/detail") {
      val id = call.parameters["id"].orEmpty()
      val params = call.request.queryParameters
      val state = withContext(Dispatchers.IO) {
        runCatching {
          Visualizations.state(
            solverId = id,
            variantKey = params["v"],
            step = params["step"]?.toIntOrNull() ?: 0,
            playing = false,
            option = params["o"],
          )
        }
      }.getOrElse { return@get call.respondFragment(vizErrorFragment(it.describe())) }
        ?: return@get call.respondText("No visualization for $id", status = HttpStatusCode.NotFound)
      call.respondFragment(vizDetailFragment(state, params["key"].orEmpty()))
    }

    post("/solvers/{id}/run") {
      val entry = SolverRegistry.find(call.parameters["id"].orEmpty())
        ?: return@post call.respondText("Unknown solver", status = HttpStatusCode.NotFound)
      val parts = when (call.request.queryParameters["part"]) {
        "1" -> listOf(1)
        "2" -> listOf(2)
        "both" -> listOf(1, 2)
        else -> return@post call.respondText("part must be 1, 2 or both", status = HttpStatusCode.BadRequest)
      }

      val results = withContext(Dispatchers.IO) { parts.map { SolverRunner.run(entry, it) } }
      // Newest batch goes on top: HTMX inserts this fragment at the start of #results.
      call.respondFragment(
        results.joinToString("") { result -> fragment { runResult(entry, result) } } +
          "<p id=\"results-empty\" hx-swap-oob=\"delete\"></p>"
      )
    }
  }
}
