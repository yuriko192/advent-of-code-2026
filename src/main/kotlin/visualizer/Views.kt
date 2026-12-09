package org.example.visualizer

import kotlinx.html.*
import kotlinx.html.stream.createHTML
import org.example.visualizer.viz.VizState
import org.example.visualizer.viz.vizError
import org.example.visualizer.viz.vizSection
import java.util.Locale

private const val HTMX_SRC = "https://unpkg.com/htmx.org@2.0.4"
private const val TAILWIND_SRC = "https://cdn.jsdelivr.net/npm/@tailwindcss/browser@4"
private const val MAX_GRID_ROWS = 250
private const val MAX_TEXT_LINES = 400

private fun Tag.hx(name: String, value: String) {
  attributes["hx-$name"] = value
}

private fun Double.ms(): String = String.format(Locale.ROOT, "%.2f ms", this)

// ---------- full page ----------

fun HTML.page(activeId: String?, panel: FlowContent.() -> Unit) {
  head {
    meta(charset = "utf-8")
    meta(name = "viewport", content = "width=device-width, initial-scale=1")
    title("Solver Visualizer")
    script(src = HTMX_SRC) {}
    script(src = TAILWIND_SRC) {}
  }
  body(classes = "bg-slate-950 text-slate-200 min-h-screen font-sans") {
    header(classes = "border-b border-slate-800 px-6 py-4 flex items-center gap-3") {
      span(classes = "text-emerald-400 text-xl") { +"★" }
      h1(classes = "text-lg font-semibold tracking-tight") { +"Advent of Code 2026 · Solver Visualizer" }
    }
    div(classes = "flex") {
      nav(classes = "w-56 shrink-0 border-r border-slate-800 min-h-[calc(100vh-61px)] p-3") {
        id = "sidebar"
        sidebarItems(activeId)
      }
      main(classes = "flex-1 min-w-0 p-6") {
        id = "panel"
        panel()
      }
    }
  }
}

private fun FlowContent.sidebarItems(activeId: String?) {
  p(classes = "px-2 pb-2 text-xs uppercase tracking-wider text-slate-500") { +"Solvers" }
  ul(classes = "space-y-1") {
    SolverRegistry.entries.forEach { entry ->
      li {
        val active = entry.id == activeId
        a(href = "/solvers/${entry.id}") {
          classes = setOf(
            "block rounded-md px-3 py-2 text-sm transition",
            if (active) "bg-emerald-500/15 text-emerald-300 ring-1 ring-emerald-500/40"
            else "text-slate-300 hover:bg-slate-800/70",
          )
          hx("get", "/solvers/${entry.id}")
          hx("target", "#panel")
          hx("push-url", "true")
          +entry.label
        }
      }
    }
  }
}

/** Sidebar re-rendered out-of-band so the active highlight follows HTMX navigation. */
fun sidebarOob(activeId: String?): String = createHTML().nav(
  classes = "w-56 shrink-0 border-r border-slate-800 min-h-[calc(100vh-61px)] p-3",
) {
  id = "sidebar"
  hx("swap-oob", "true")
  sidebarItems(activeId)
}

fun fragment(block: FlowContent.() -> Unit): String = createHTML().div { block() }

// ---------- panels ----------

fun FlowContent.welcomePanel() {
  div(classes = "max-w-xl mt-16 mx-auto text-center space-y-3") {
    h2(classes = "text-2xl font-semibold") { +"Pick a solver" }
    p(classes = "text-slate-400") {
      +"Choose a day on the left to inspect its input and run part 1 or part 2. "
      +"Each run uses a fresh solver instance and captures timing and anything it prints."
    }
  }
}

fun FlowContent.solverPanel(
  entry: SolverEntry,
  inputLabel: String,
  customInput: List<String>?,
  preview: InputPreview,
  viz: VizState? = null,
  vizError: String? = null,
) {
  div(classes = "space-y-6") {
    div(classes = "flex flex-wrap items-end justify-between gap-4") {
      div {
        h2(classes = "text-2xl font-semibold") { +entry.label }
        p(classes = "text-sm font-mono " + if (customInput != null) "text-amber-300" else "text-slate-400") { +inputLabel }
      }
      div(classes = "flex items-center gap-2") {
        id = "run-buttons"
        runButton(entry, "1", "Run part 1")
        runButton(entry, "2", "Run part 2")
        runButton(entry, "both", "Run both")
        span(classes = "htmx-indicator ml-2 text-sm text-amber-300 animate-pulse") {
          id = "spinner"
          +"running…"
        }
      }
    }

    div(classes = "grid grid-cols-2 md:grid-cols-4 gap-3") {
      stat("Lines", preview.height.toString())
      stat("Characters", preview.totalChars.toString())
      stat("Shape", if (preview.isGrid) "${preview.width} × ${preview.height} grid" else "text")
      stat("Distinct chars", if (preview.isGrid) preview.charCounts.size.toString() else "–")
    }

    customInputForm(entry, customInput)

    if (viz != null || vizError != null) {
      section {
        h3(classes = "text-sm uppercase tracking-wider text-slate-500 mb-2") { +"Step-by-step" }
        if (viz != null) vizSection(viz) else vizError(vizError!!)
      }
    }

    section {
      div(classes = "flex items-center justify-between mb-2") {
        h3(classes = "text-sm uppercase tracking-wider text-slate-500") { +"Runs" }
        button(classes = "text-xs text-slate-500 hover:text-slate-300") {
          attributes["onclick"] = "document.getElementById('results').innerHTML=''"
          +"clear"
        }
      }
      div(classes = "space-y-3") {
        id = "results"
        p(classes = "text-sm text-slate-500 italic") {
          id = "results-empty"
          +"No runs yet."
        }
      }
    }

    section {
      h3(classes = "text-sm uppercase tracking-wider text-slate-500 mb-2") { +"Input" }
      if (preview.isGrid) gridView(preview) else textView(preview)
    }
  }
}

/** Paste or load an input to use instead of the solver's input file, for runs and the visualization. */
private fun FlowContent.customInputForm(entry: SolverEntry, customInput: List<String>?) {
  details(classes = "rounded-lg border border-slate-800 bg-slate-900/40") {
    if (customInput != null) attributes["open"] = ""
    summary(classes = "cursor-pointer select-none px-4 py-2 text-sm text-slate-300") {
      +"Custom input"
      if (customInput != null) {
        span(classes = "ml-2 rounded bg-amber-400/15 px-1.5 py-0.5 text-xs text-amber-200") { +"in use" }
      }
    }
    form(classes = "space-y-2 px-4 pb-4") {
      hx("post", "/solvers/${entry.id}/input")
      hx("target", "#panel")
      textArea(rows = "8", classes = "w-full rounded-md border border-slate-700 bg-slate-950 p-2 font-mono text-xs text-slate-200") {
        name = "input"
        placeholder = "Paste puzzle input here. Runs and the step-by-step view use it until you go back to the input file."
        attributes["spellcheck"] = "false"
        +customInput?.joinToString("\n").orEmpty()
      }
      div(classes = "flex flex-wrap items-center gap-2") {
        button(type = ButtonType.submit, classes = "rounded-md bg-emerald-600 hover:bg-emerald-500 px-3 py-1.5 text-sm font-medium text-white") {
          +"Use this input"
        }
        if (customInput != null) {
          button(type = ButtonType.button, classes = "rounded-md bg-slate-800 hover:bg-slate-700 px-3 py-1.5 text-sm") {
            hx("post", "/solvers/${entry.id}/input/reset")
            hx("target", "#panel")
            +"Back to input file"
          }
        }
        label(classes = "ml-auto cursor-pointer text-xs text-slate-400 hover:text-slate-200") {
          +"load file… "
          input(type = InputType.file, classes = "hidden") {
            attributes["onchange"] =
              "const f=this.files[0];if(f)f.text().then(t=>{this.form.elements.namedItem('input').value=t})"
          }
        }
      }
    }
  }
}

private fun FlowContent.runButton(entry: SolverEntry, part: String, label: String) {
  button(classes = "rounded-md bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 px-3 py-1.5 text-sm font-medium text-white") {
    hx("post", "/solvers/${entry.id}/run?part=$part")
    hx("target", "#results")
    hx("swap", "afterbegin")
    hx("indicator", "#spinner")
    hx("disabled-elt", "#run-buttons button")
    +label
  }
}

private fun FlowContent.stat(label: String, value: String) {
  div(classes = "rounded-lg border border-slate-800 bg-slate-900/60 px-4 py-3") {
    div(classes = "text-xs text-slate-500") { +label }
    div(classes = "text-lg font-mono") { +value }
  }
}

private fun FlowContent.gridView(preview: InputPreview) {
  val colors = preview.colors
  div(classes = "flex flex-wrap gap-2 mb-3") {
    preview.charCounts.forEach { (ch, count) ->
      span(classes = "inline-flex items-center gap-2 rounded border border-slate-800 bg-slate-900 px-2 py-1 text-xs font-mono") {
        span(classes = "inline-block w-3 h-3 rounded-sm") {
          style = "background:${colors.getValue(ch)}"
        }
        +"'$ch' × $count"
      }
    }
  }
  div(classes = "overflow-auto max-h-[70vh] rounded-lg border border-slate-800 bg-slate-900 p-3") {
    pre(classes = "font-mono text-[10px] leading-[11px] select-text") {
      preview.lines.take(MAX_GRID_ROWS).forEach { line ->
        // Group runs of the same char into one span to keep the DOM small.
        var i = 0
        while (i < line.length) {
          val ch = line[i]
          var j = i
          while (j < line.length && line[j] == ch) j++
          span {
            style = "color:${colors.getValue(ch)}"
            +line.substring(i, j)
          }
          i = j
        }
        +"\n"
      }
    }
  }
  truncatedNote(preview.height, MAX_GRID_ROWS, "rows")
}

private fun FlowContent.textView(preview: InputPreview) {
  div(classes = "overflow-auto max-h-[70vh] rounded-lg border border-slate-800 bg-slate-900") {
    table(classes = "font-mono text-xs w-full") {
      tbody {
        preview.lines.take(MAX_TEXT_LINES).forEachIndexed { index, line ->
          tr(classes = "hover:bg-slate-800/60") {
            td(classes = "select-none text-right text-slate-600 pr-3 pl-3 align-top w-12") { +"${index + 1}" }
            td(classes = "whitespace-pre-wrap break-all pr-3 text-slate-300") { +line }
          }
        }
      }
    }
  }
  truncatedNote(preview.height, MAX_TEXT_LINES, "lines")
}

private fun FlowContent.truncatedNote(total: Int, shown: Int, unit: String) {
  if (total > shown) {
    p(classes = "mt-2 text-xs text-slate-500") { +"Showing first $shown of $total $unit." }
  }
}

// ---------- run results ----------

fun FlowContent.runResult(entry: SolverEntry, result: RunResult) {
  val ok = result.error == null
  div(classes = "rounded-lg border ${if (ok) "border-slate-800" else "border-rose-700/60"} bg-slate-900/60 p-4 space-y-3") {
    div(classes = "flex flex-wrap items-center gap-3") {
      span(classes = "rounded bg-slate-800 px-2 py-0.5 text-xs font-medium") { +"${entry.label} · Part ${result.part}" }
      if (ok) {
        span(classes = "font-mono text-xl text-emerald-300 break-all") { +result.answer.orEmpty() }
        button(classes = "text-xs text-slate-500 hover:text-slate-300") {
          attributes["data-answer"] = result.answer.orEmpty()
          attributes["onclick"] = "navigator.clipboard.writeText(this.dataset.answer)"
          +"copy"
        }
      } else {
        span(classes = "font-mono text-rose-300") {
          +"${result.error!!::class.simpleName}: ${result.error.message.orEmpty()}"
        }
      }
      span(classes = "ml-auto text-xs text-slate-500 font-mono") {
        +"setup ${result.setupMillis.ms()} · solve ${result.solveMillis.ms()}"
      }
    }
    if (!ok) {
      details {
        summary(classes = "cursor-pointer text-xs text-slate-400") { +"stack trace" }
        pre(classes = "mt-2 overflow-auto max-h-64 text-xs text-rose-200/80") {
          +result.error!!.stackTraceToString()
        }
      }
    }
    if (result.stdout.isNotBlank()) {
      details {
        summary(classes = "cursor-pointer text-xs text-slate-400") {
          +"stdout (${result.stdout.lines().size} lines${if (result.stdoutTruncated) ", truncated" else ""})"
        }
        pre(classes = "mt-2 overflow-auto max-h-80 rounded bg-slate-950 p-3 text-xs text-slate-300") {
          +result.stdout
        }
      }
    }
  }
}
