package org.example.visualizer.viz

import kotlinx.html.*
import org.example.solver.Day10Solver
import org.example.solver.Day10Solver.Direction
import org.example.solver.Day10Solver.Maze
import org.example.solver.Day10Solver.Position

/**
 * Day 10, played by hand: one frame per maze, under part 2 rules. Every key press moves all robots the same way, and
 * a robot facing a crystal, or a robot that stays put, stays put too (as in [Day10Solver.stepRobots]). The goal is each robot on the shelter part 1 assigned it.
 *
 * The moves are recorded in the browser (localStorage, per maze), so a recording survives switching mazes or reloading.
 * A recording can be undone move by move, replayed, copied, and compared with the solver's shortest sequence, which can
 * be replayed too. All of this runs client side; the server only renders each maze once.
 */
class Day10PlayVisualization(private val solver: Day10Solver) : Visualization {

  private class Level(
    val index: Int,
    val maze: Maze,
    val grid: String,
    val start: IntArray,
    val targets: IntArray,
    val hues: List<Int>,
    /** The solver's shortest command sequence, as `U`/`D`/`L`/`R`. */
    val solution: String,
  ) {
    val n get() = start.size

    /** localStorage key; mazes with the same layout share a recording. */
    val storageKey = "d10-play:" + Integer.toHexString((grid + start.joinToString(",")).hashCode())
  }

  private val levels: List<Level> = solver.mazes.mapIndexed { k, maze ->
    val cols = maze.cols
    fun idx(p: Position) = p.row * cols + p.col
    val assignment = solver.findMinimumAssignment(maze) ?: error("Maze ${k + 1} has no robot-to-shelter assignment")
    check(assignment.pairs.map { it.first } == maze.robots) { "Assignment is not in robot order" }
    val n = maze.robots.size
    Level(
      index = k,
      maze = maze,
      grid = buildString { for (row in maze.map) for (t in row) append(t.symbol) },
      start = IntArray(n) { idx(maze.robots[it]) },
      targets = IntArray(n) { idx(assignment.pairs[it].second) },
      hues = List(n) { (HUE_START + it * 360 / maxOf(1, n)) % 360 },
      solution = solver.solvePart2Moves(maze).joinToString("") { letter(it) },
    )
  }

  init {
    require(levels.isNotEmpty()) { "Day 10 needs at least one maze to play" }
  }

  override val frameCount: Int = levels.size

  override val phases: List<VizPhase> = levels.map { VizPhase("Maze ${it.index + 1}", it.index) }

  /** Playback is for walk-throughs; here it only moves on to the next maze and stops there. */
  override val breaks: List<VizBreak> = (1 until levels.size).map { VizBreak(it, "Maze ${it + 1} of ${levels.size}: your turn") }

  override fun FlowContent.renderFrame(step: Int, playing: Boolean) {
    val level = levels[step]
    val id = "p${level.index}"
    p(classes = "text-sm text-slate-300 min-h-10") {
      +"Maze ${level.index + 1} of ${levels.size}, part 2 rules: every move sends all ${level.n} robots one cell the same way. "
      +"A robot facing a crystal stays put, and so does a robot facing a robot that stays put: robots never share a cell. "
      +"Bring each robot to the shelter outlined in its color. "
      span(classes = "text-amber-300") { +"The fewest moves possible: ${level.solution.length}." }
    }
    p(classes = "text-xs text-slate-500") {
      kbd("←↑→↓"); +" or "; kbd("W A S D"); +" move · "
      kbd("Backspace"); +" or "; kbd("Z"); +" undoes · "
      kbd("Esc"); +" stops a replay. Your moves are recorded and kept in this browser, per maze."
    }
    div(classes = "space-y-3") {
      attributes["data-d10p"] = id
      div(classes = "flex justify-center rounded-md bg-slate-950/60 p-2") {
        val cell = (BOARD_PX / maxOf(level.maze.rows, level.maze.cols)).coerceIn(3, 26)
        unsafe {
          +(
            """<canvas width="${level.maze.cols * cell * SCALE}" height="${level.maze.rows * cell * SCALE}" """ +
              """style="display:block;width:${level.maze.cols * cell}px;max-width:100%;height:auto;max-height:72vh" """ +
              """role="img" aria-label="maze ${level.index + 1}, playable with the arrow keys"></canvas>"""
            )
        }
      }
      p(classes = "text-sm") { attributes["data-el"] = "status" }
      div(classes = "flex flex-wrap items-center gap-2") {
        for (d in Direction.entries) actionButton(letter(d), arrow(d), "Move ${d.name.lowercase()}")
        span(classes = "mx-1 h-5 w-px bg-slate-700") {}
        actionButton("undo", "Undo", "Undo the last move (Backspace)")
        actionButton("reset", "Reset", "Erase the recording")
        actionButton("mine", "Replay mine", "Replay your recorded moves from the start")
        actionButton("solver", "Show solver's", "Replay the solver's shortest sequence")
        actionButton("copy", "Copy", "Copy your moves as U/D/L/R letters")
      }
      div(classes = "rounded-md border border-slate-800 bg-slate-950/40 p-2") {
        div(classes = "mb-1 text-[11px] text-slate-500") { +"Recorded moves" }
        div(classes = "max-h-32 overflow-y-auto break-all font-mono text-xs leading-4 text-slate-300") {
          attributes["data-el"] = "seq"
        }
      }
      div(classes = "flex flex-wrap items-baseline gap-x-6 gap-y-1 font-mono text-xs text-slate-500") {
        span { +"moves "; span(classes = "text-sky-300") { attributes["data-el"] = "moves" } }
        span { +"on shelter "; span(classes = "text-emerald-300") { attributes["data-el"] = "home" } }
        span { +"your best "; span(classes = "text-amber-300") { attributes["data-el"] = "best" } }
        span { +"fewest possible ${level.solution.length}" }
      }
    }
    script {
      unsafe {
        val tick = (REPLAY_MS / maxOf(1, level.solution.length)).coerceIn(REPLAY_TICK_MIN_MS, REPLAY_TICK_MAX_MS)
        +(
          "(()=>{const o={id:'$id',r:${level.maze.rows},c:${level.maze.cols},g:'${level.grid}'," +
            "R:${ints(level.start)},T:${ints(level.targets)},H:${level.hues},sol:'${level.solution}'," +
            "best:${level.solution.length},key:'${level.storageKey}',slide:$SLIDE_MS,tick:$tick};"
          )
        +PLAY_JS
        +"})();"
      }
    }
  }

  private fun FlowContent.actionButton(action: String, label: String, tip: String) {
    button(classes = "rounded-md bg-slate-800 px-2.5 py-1 text-sm hover:bg-slate-700") {
      type = ButtonType.button
      title = tip
      attributes["aria-label"] = tip
      attributes["data-act"] = action
      +label
    }
  }

  private fun P.kbd(text: String) {
    span(classes = "rounded border border-slate-700 bg-slate-800 px-1 font-mono text-[11px] text-slate-300") { +text }
  }

  private fun ints(a: IntArray) = a.joinToString(",", "[", "]")

  private companion object {
    /** Same robot colors as [Day10Visualization]. */
    const val HUE_START = 190

    fun letter(d: Direction) = d.name.take(1)

    fun arrow(d: Direction) = when (d) {
      Direction.UP -> "↑"
      Direction.DOWN -> "↓"
      Direction.LEFT -> "←"
      Direction.RIGHT -> "→"
    }

    const val BOARD_PX = 840
    const val SCALE = 2

    /** A robot's slide after a key press. */
    const val SLIDE_MS = 110L

    /** A replay of the solver's sequence takes about this long, each move between the tick limits. */
    const val REPLAY_MS = 9_000L
    const val REPLAY_TICK_MIN_MS = 35L
    const val REPLAY_TICK_MAX_MS = 220L

    /**
     * The game, for the maze in `o`. Moves are replayed from the start on every change, so undo is just dropping the
     * last letter. The keydown listener removes itself once HTMX has swapped its maze out.
     */
    const val PLAY_JS = """
const root=document.querySelector('#viz [data-d10p="'+o.id+'"]');if(!root)return;
const cv=root.querySelector('canvas'),x=cv.getContext('2d'),C=o.c,N=o.r*C,s=cv.width/C,n=o.R.length;
const D={U:[-1,0],D:[1,0],L:[0,-1],R:[0,1]},A={U:'↑',D:'↓',L:'←',R:'→'};
const el=k=>root.querySelector('[data-el="'+k+'"]');
const ls={get:k=>{try{return localStorage.getItem(k);}catch(e){return null;}},set:(k,v)=>{try{localStorage.setItem(k,v);}catch(e){}}};
let rec=(ls.get(o.key)||'').replace(/[^UDLR]/g,''),best=+(ls.get(o.key+':best')||0),replay=null,raf=0,note='';
const go=(p,d)=>{const r=Math.floor(p/C)+D[d][0],c=p%C+D[d][1];return r<0||r>=o.r||c<0||c>=C||o.g[r*C+c]==='#'?p:r*C+c;};
// Like Day10Solver.stepRobots: a robot heading into a robot that stays put stays put too, until nothing changes.
const stepAll=(cur,d)=>{const nx=cur.map(p=>go(p,d));let changed=true;
 while(changed){changed=false;for(let i=0;i<n;i++){if(nx[i]===cur[i])continue;
  for(let j=0;j<n;j++)if(j!==i&&nx[j]===cur[j]&&nx[i]===cur[j]){nx[i]=cur[i];changed=true;break;}}}
 return nx;};
const walk=q=>{const h=[o.R.slice()];for(const d of q)h.push(stepAll(h[h.length-1],d));return h;};
let hist=walk(rec);
const hc=(h,a)=>'hsla('+h+',80%,62%,'+(a===undefined?1:a)+')';
const X=i=>(i%C)*s,Y=i=>Math.floor(i/C)*s,mid=i=>[X(i)+s/2,Y(i)+s/2];
function draw(h,u){
 x.fillStyle='#0b1220';x.fillRect(0,0,cv.width,cv.height);x.fillStyle='#334155';
 for(let i=0;i<N;i++)if(o.g[i]==='#')x.fillRect(X(i),Y(i),s,s);
 x.fillStyle='#fbbf24';for(let i=0;i<N;i++)if(o.g[i]==='S')x.fillRect(X(i)+s*.22,Y(i)+s*.22,s*.56,s*.56);
 x.lineWidth=Math.max(1.5,s*.14);o.T.forEach((t,k)=>{x.strokeStyle=hc(o.H[k]);x.strokeRect(X(t)+s*.08,Y(t)+s*.08,s*.84,s*.84);});
 x.lineJoin='round';x.lineCap='round';x.lineWidth=Math.max(1.5,s*.26);
 for(let k=0;k<n;k++){x.strokeStyle=hc(o.H[k],.35);x.beginPath();let last=-1;
  for(const st of h){const p=st[k];if(p===last)continue;const q=mid(p);if(last<0)x.moveTo(q[0],q[1]);else x.lineTo(q[0],q[1]);last=p;}
  x.stroke();}
 const cur=h[h.length-1],prev=h.length>1?h[h.length-2]:cur,e=1-Math.pow(1-u,3);
 for(let k=0;k<n;k++){const a=mid(prev[k]),b=mid(cur[k]),stuck=h.length>1&&prev[k]===cur[k];
  x.beginPath();x.arc(a[0]+(b[0]-a[0])*e,a[1]+(b[1]-a[1])*e,s*.36,0,7);x.fillStyle=hc(o.H[k]);x.fill();
  x.lineWidth=Math.max(1,s*(stuck?.16:.1));x.strokeStyle=stuck?'#f43f5e':'#020617';x.stroke();}
}
function show(h,ms){cancelAnimationFrame(raf);if(!ms){draw(h,1);return;}const t0=performance.now();
 const f=now=>{if(!cv.isConnected)return;const u=Math.min(1,(now-t0)/ms);draw(h,u);if(u<1)raf=requestAnimationFrame(f);};
 raf=requestAnimationFrame(f);}
function say(text,color){const st=el('status');st.textContent=text;st.style.color=color;}
function status(){
 const cur=hist[hist.length-1];let home=0;for(let k=0;k<n;k++)if(cur[k]===o.T[k])home++;
 const done=home===n;
 if(done&&(!best||rec.length<best)){best=rec.length;ls.set(o.key+':best',''+best);}
 el('moves').textContent=rec.length;el('home').textContent=home+' / '+n;el('best').textContent=best?best:'—';
 el('seq').textContent=rec?[...rec].map(d=>A[d]).join(''):'No moves recorded yet.';
 if(replay)say(replay.label+' · move '+replay.i+' / '+replay.q.length+' · Esc stops','#fcd34d');
 else if(note)say(note,'#94a3b8');
 else if(done&&rec.length===o.best)say('Solved in '+rec.length+' moves: as few as possible.','#6ee7b7');
 else if(done)say('Solved in '+rec.length+' moves, '+(rec.length-o.best)+' more than the fewest ('+o.best+').','#7dd3fc');
 else if(!rec)say('Press an arrow key or W A S D to move every robot.','#94a3b8');
 else say(home+' of '+n+' robots on their shelter.','#cbd5e1');
 note='';
}
function commit(ms){ls.set(o.key,rec);hist=walk(rec);show(hist,ms);status();}
function stop(){if(!replay)return;clearTimeout(replay.timer);replay=null;show(hist,0);status();}
function move(d){stop();rec+=d;commit(o.slide);}
function undo(){stop();if(!rec)return;rec=rec.slice(0,-1);commit(0);}
function reset(){stop();if(!rec||!confirm('Erase your '+rec.length+' recorded moves for this maze?'))return;rec='';commit(0);}
function play(q,label){stop();if(!q){note='Nothing to replay.';status();return;}const h=walk(q);replay={q,label,i:0,timer:0};
 const next=()=>{if(!replay||!cv.isConnected)return;replay.i++;show(h.slice(0,replay.i+1),Math.min(o.slide,o.tick*.8));status();
  replay.timer=setTimeout(replay.i<q.length?next:()=>{replay=null;show(hist,0);status();},replay.i<q.length?o.tick:1500);};
 show(h.slice(0,1),0);status();replay.timer=setTimeout(next,o.tick);}
function copy(){if(!rec){note='Nothing to copy yet.';status();return;}
 const ok=()=>{note='Copied '+rec.length+' moves.';status();},fail=()=>{note='Copy failed: select the moves and copy them by hand.';status();};
 if(navigator.clipboard)navigator.clipboard.writeText(rec).then(ok,fail);else fail();}
root.querySelectorAll('[data-act]').forEach(b=>b.addEventListener('click',()=>{const a=b.dataset.act;
 if(D[a])move(a);else if(a==='undo')undo();else if(a==='reset')reset();
 else if(a==='mine')play(rec,'Replaying your moves');else if(a==='solver')play(o.sol,"Solver's moves");else if(a==='copy')copy();}));
const keys={ArrowUp:'U',ArrowDown:'D',ArrowLeft:'L',ArrowRight:'R',w:'U',s:'D',a:'L',d:'R',W:'U',S:'D',A:'L',D:'R'};
const onKey=e=>{
 if(!root.isConnected){window.removeEventListener('keydown',onKey);return;}
 if(e.ctrlKey||e.metaKey||e.altKey)return;
 const t=e.target;if(t&&(t.tagName==='INPUT'||t.tagName==='TEXTAREA'||t.tagName==='SELECT'||t.isContentEditable))return;
 const d=keys[e.key];
 if(d){e.preventDefault();move(d);}
 else if(e.key==='Backspace'||e.key==='z'||e.key==='Z'){e.preventDefault();undo();}
 else if(e.key==='Escape')stop();
};
window.addEventListener('keydown',onKey);
show(hist,0);status();
"""
  }
}
