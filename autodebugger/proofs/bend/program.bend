import Base
import ./graph.bend as G

# A small imperative language with a heap, method calls, exceptions and
# crossings to an outside world, its meaning, and the recorder.

def Heap() -> Data:
  List<&2, G.Node>

def Vals() -> Data:
  List<&2, G.Value>

# The language
# ------------
# Locals are numbered from the newest: Let and Try add local 0. A loop is a
# recursive method.

type Step is Data:
  Local{x: Nat}
  Number{n: Nat}
  Nothing{}
  Same{x: Nat, y: Nat}                    # Java's ==
  Plus{x: Nat, y: Nat}
  New{label: Nat, xs: List<&2, Nat>}      # a new object holding these locals
  Get{x: Nat, field: Nat}
  Put{x: Nat, field: Nat, y: Nat}
  Throw{x: Nat}

type Code is Data:
  Do{step: Step}
  Let{first: Code, then: Code}
  If{x: Nat, yes: Code, no: Code}
  Call{method: Nat, xs: List<&2, Nat>}
  Ask{op: Nat, x: Nat}                    # a crossing that passes local x
  Try{risky: Code, handler: Code}

# Method m is entry m.
def Program() -> Data:
  List<&2, Code>

def body(p: Program(), m: Nat) -> Code:
  match p m:
    case Nil{} _:
      Do{Nothing{}}
    case Con{c, t} 0n:
      c
    case Con{c, t} 1n+n:
      body(t, n)

# The outside world
# -----------------

# The world returns a number or throws one, and may write numbers into the
# object it was given, as InputStream.read(byte[]) does.
type Reply is Data:
  Reply{ok: Bool, code: Nat, data: List<&2, Nat>}

type Crossing is Data:
  Crossing{op: Nat, sent: G.Graph, reply: Reply}

# In `state`, asked `op` with an argument of shape `sent`, the world gives
# `reply` and moves to state `next`.
type Rule is Data:
  Rule{state: Nat, op: Nat, sent: G.Graph, reply: Reply, next: Nat}

# What answers crossings: a world with a memory, or the tape of a record.
type Source is Data:
  World{rules: List<&2, Rule>, state: Nat}
  Tape{left: List<&2, Crossing>}

def same_plain(v: G.Value, w: G.Value) -> Bool:
  G.identical(v, w)

def same_plains(vs: Vals(), ws: Vals()) -> Bool:
  match vs ws:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{w, wt}:
      False{}
    case Con{v, vt} Nil{}:
      False{}
    case Con{v, vt} Con{w, wt}:
      G.both(same_plain(v, w), same_plains(vt, wt))

def same_heap(ns: Heap(), os: Heap()) -> Bool:
  match ns os:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{o, ot}:
      False{}
    case Con{n, nt} Nil{}:
      False{}
    case Con{G.Node{k, vs}, nt} Con{G.Node{l, ws}, ot}:
      G.both(G.eq(k, l), G.both(same_plains(vs, ws), same_heap(nt, ot)))

# Literally the same graph; the recorder compares canonical ones.
def same_graph(g: G.Graph, h: G.Graph) -> Bool:
  match g h:
    case G.Graph{ns, rs} G.Graph{os, ss}:
      G.both(same_heap(ns, os), same_plains(rs, ss))

type Answer is Data:
  NoAnswer{}
  Answer{reply: Reply, source: Source}

def consult.at(hit: Bool, +rules: List<&2, Rule>, reply: Reply, next: Nat, rest: Answer) -> Answer:
  match hit:
    case False{}:
      rest
    case True{}:
      Answer{reply, World{rules, next}}

# The first rule that applies; a world without one throws 0.
def consult(todo: List<&2, Rule>, +rules: List<&2, Rule>, +state: Nat, +op: Nat, +sent: G.Graph) -> Answer:
  match todo:
    case Nil{}:
      Answer{Reply{False{}, 0n, Nil{}}, World{rules, state}}
    case Con{Rule{s, o, g, r, n}, t}:
      consult.at(G.both(G.eq(state, s), G.both(G.eq(op, o), same_graph(sent, g))), rules, r, n,
        consult(t, rules, state, op, sent))

def rewind(hit: Bool, reply: Reply, left: List<&2, Crossing>) -> Answer:
  match hit:
    case False{}:
      NoAnswer{}
    case True{}:
      Answer{reply, Tape{left}}

# The tape answers only the question it has recorded next.
def ask(source: Source, +op: Nat, +sent: G.Graph) -> Answer:
  match source:
    case World{+rules, state}:
      consult(rules, rules, state, op, sent)
    case Tape{Nil{}}:
      NoAnswer{}
    case Tape{Con{Crossing{o, g, r}, t}}:
      rewind(G.both(G.eq(op, o), same_graph(sent, g)), r, t)

# Meaning
# -------

type Out is Data:
  Returned{value: G.Value}
  Threw{value: G.Value}
  Unfinished{}                            # the run was cut short
  Strayed{}                               # a replay asked what its tape does not hold

type Res is Data:
  Res{out: Out, heap: Heap(), source: Source, crossings: List<&2, Crossing>}

type Act is Data:
  Act{out: Out, heap: Heap()}

def locals(xs: List<&2, Nat>, +env: Vals()) -> Vals():
  match xs:
    case Nil{}:
      Nil{}
    case Con{x, t}:
      G.pick(env, x) <> locals(t, env)

def bit(b: Bool) -> G.Value:
  match b:
    case False{}:
      G.Prim{0n}
    case True{}:
      G.Prim{1n}

def truthy(v: G.Value) -> Bool:
  match v:
    case G.Null{}:
      False{}
    case G.Prim{0n}:
      False{}
    case G.Prim{1n+p}:
      True{}
    case G.Ref{i}:
      True{}

def change(vs: Vals(), i: Nat, w: G.Value) -> Vals():
  match vs i:
    case Nil{} _:
      Nil{}
    case Con{v, t} 0n:
      w <> t
    case Con{v, t} 1n+p:
      v <> change(t, p, w)

# The heap in which node i holds vs.
def store(ns: Heap(), i: Nat, vs: Vals()) -> Heap():
  match ns i:
    case Nil{} _:
      Nil{}
    case Con{G.Node{l, old}, t} 0n:
      G.Node{l, vs} <> t
    case Con{n, t} 1n+p:
      n <> store(t, p, vs)

# Using null, or a number as an object, throws 0.
def plus(v: G.Value, w: G.Value) -> Out:
  match v w:
    case G.Prim{c} G.Prim{d}:
      Returned{G.Prim{Nat.add(c, d)}}
    case _ _:
      Threw{G.Prim{0n}}

def get(v: G.Value, +h: Heap(), i: Nat) -> Out:
  match v:
    case G.Null{}:
      Threw{G.Prim{0n}}
    case G.Prim{c}:
      Threw{G.Prim{0n}}
    case G.Ref{n}:
      Returned{G.pick(G.held(G.find(h, n)), i)}

def put(v: G.Value, +h: Heap(), i: Nat, +w: G.Value) -> Act:
  match v:
    case G.Null{}:
      Act{Threw{G.Prim{0n}}, h}
    case G.Prim{c}:
      Act{Threw{G.Prim{0n}}, h}
    case G.Ref{+n}:
      Act{Returned{w}, store(h, n, change(G.held(G.find(h, n)), i, w))}

def act(step: Step, +env: Vals(), +h: Heap()) -> Act:
  match step:
    case Local{x}:
      Act{Returned{G.pick(env, x)}, h}
    case Number{n}:
      Act{Returned{G.Prim{n}}, h}
    case Nothing{}:
      Act{Returned{G.Null{}}, h}
    case Same{x, y}:
      Act{Returned{bit(G.identical(G.pick(env, x), G.pick(env, y)))}, h}
    case Plus{x, y}:
      Act{plus(G.pick(env, x), G.pick(env, y)), h}
    case New{l, xs}:
      Act{Returned{G.Ref{G.size(G.Node, h)}}, G.join(G.Node, h, [G.Node{l, locals(xs, env)}])}
    case Get{x, i}:
      Act{get(G.pick(env, x), h, i), h}
    case Put{x, i, y}:
      put(G.pick(env, x), h, i, G.pick(env, y))
    case Throw{x}:
      Act{Threw{G.pick(env, x)}, h}

def done(a: Act, source: Source) -> Res:
  match a:
    case Act{o, h}:
      Res{o, h, source, Nil{}}

# Numbers written over the first fields.
def overwrite(vs: Vals(), data: List<&2, Nat>) -> Vals():
  match vs data:
    case Nil{} _:
      Nil{}
    case Con{v, t} Nil{}:
      v <> t
    case Con{v, t} Con{d, dt}:
      G.Prim{d} <> overwrite(t, dt)

def fill(v: G.Value, +h: Heap(), data: List<&2, Nat>) -> Heap():
  match v:
    case G.Null{}:
      h
    case G.Prim{c}:
      h
    case G.Ref{+n}:
      store(h, n, overwrite(G.held(G.find(h, n)), data))

def said(ok: Bool, code: Nat) -> Out:
  match ok:
    case False{}:
      Threw{G.Prim{code}}
    case True{}:
      Returned{G.Prim{code}}

def answered(a: Answer, +h: Heap(), v: G.Value, op: Nat, sent: G.Graph) -> Res:
  match a:
    case NoAnswer{}:
      Res{Strayed{}, h, Tape{Nil{}}, Nil{}}
    case Answer{Reply{+ok, +code, +data}, source}:
      Res{said(ok, code), fill(v, h, data), source, [Crossing{op, sent, Reply{ok, code, data}}]}

def prefix(xs: List<&2, Crossing>, r: Res) -> Res:
  match r:
    case Res{o, h, s, ys}:
      Res{o, h, s, G.join(Crossing, xs, ys)}

# Go on after a normal return ...
def next(r: Res, k: G.Value -> Heap() -> Source -> Res) -> Res:
  match r:
    case Res{Returned{v}, h, s, xs}:
      prefix(xs, k(v, h, s))
    case Res{Threw{v}, h, s, xs}:
      Res{Threw{v}, h, s, xs}
    case Res{Unfinished{}, h, s, xs}:
      Res{Unfinished{}, h, s, xs}
    case Res{Strayed{}, h, s, xs}:
      Res{Strayed{}, h, s, xs}

# ... or after an exception.
def rescue(r: Res, k: G.Value -> Heap() -> Source -> Res) -> Res:
  match r:
    case Res{Returned{v}, h, s, xs}:
      Res{Returned{v}, h, s, xs}
    case Res{Threw{v}, h, s, xs}:
      prefix(xs, k(v, h, s))
    case Res{Unfinished{}, h, s, xs}:
      Res{Unfinished{}, h, s, xs}
    case Res{Strayed{}, h, s, xs}:
      Res{Strayed{}, h, s, xs}

def branch(b: Bool, yes: Code, no: Code) -> Code:
  match b:
    case False{}:
      no
    case True{}:
      yes

# The program without a recorder. Fuel bounds the nesting depth; a run that
# needs more is Unfinished.
def run(fuel: Nat, code: Code, +p: Program(), +env: Vals(), +h: Heap(), source: Source) -> Res:
  match fuel code:
    case 0n _:
      Res{Unfinished{}, h, source, Nil{}}
    case 1n+f Do{s}:
      done(act(s, env, h), source)
    case 1n+f Let{a, b}:
      +g = f
      next(run(g, a, p, env, h, source), v => h2 => s2 => run(g, b, p, v <> env, h2, s2))
    case 1n+f If{x, a, b}:
      run(f, branch(truthy(G.pick(env, x)), a, b), p, env, h, source)
    case 1n+f Call{m, xs}:
      run(f, body(p, m), p, locals(xs, env), h, source)
    case 1n+f Ask{+op, x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      answered(ask(source, op, sent), h, v, op, sent)
    case 1n+f Try{a, b}:
      +g = f
      rescue(run(g, a, p, env, h, source), v => h2 => s2 => run(g, b, p, v <> env, h2, s2))

# Records
# -------

# Label 0 marks objects that cannot be saved, such as threads and sockets: the
# recorder keeps such a node but not what it holds.
def strip_node(n: G.Node) -> G.Node:
  match n:
    case G.Node{0n, vs}:
      G.Node{0n, Nil{}}
    case G.Node{1n+l, vs}:
      G.Node{1n+l, vs}

def strip(ns: Heap()) -> Heap():
  match ns:
    case Nil{}:
      Nil{}
    case Con{n, t}:
      strip_node(n) <> strip(t)

def lossless(ns: Heap()) -> Bool:
  match ns:
    case Nil{}:
      True{}
    case Con{G.Node{0n, vs}, t}:
      False{}
    case Con{G.Node{1n+l, vs}, t}:
      lossless(t)

def strip_graph(g: G.Graph) -> G.Graph:
  match g:
    case G.Graph{ns, rs}:
      G.Graph{strip(ns), rs}

def capture(h: Heap(), vs: Vals()) -> G.Graph:
  strip_graph(G.canonical(G.Graph{h, vs}))

type Ending is Data:
  Gave{result: G.Graph}
  Raised{thrown: G.Graph}
  CutShort{}
  WentAstray{}

def ending(o: Out, h: Heap()) -> Ending:
  match o:
    case Returned{v}:
      Gave{capture(h, [v])}
    case Threw{v}:
      Raised{capture(h, [v])}
    case Unfinished{}:
      CutShort{}
    case Strayed{}:
      WentAstray{}

type Record is Data:
  Record{method: Nat, before: G.Graph, crossings: List<&2, Crossing>, end: Ending, after: G.Graph}

# The record of a call that started with args on heap h and gave r.
def record(m: Nat, +args: Vals(), h: Heap(), r: Res) -> Record:
  match r:
    case Res{o, +h2, s, xs}:
      Record{m, capture(h, args), xs, ending(o, h2), capture(h2, args)}

def lossless_graph(g: G.Graph) -> Bool:
  match g:
    case G.Graph{ns, rs}:
      lossless(ns)

def lossless_end(e: Ending) -> Bool:
  match e:
    case Gave{g}:
      lossless_graph(g)
    case Raised{g}:
      lossless_graph(g)
    case CutShort{}:
      False{}
    case WentAstray{}:
      False{}

# Nothing is missing: the call ended and every object was saved.
def complete(k: Record) -> Bool:
  match k:
    case Record{m, b, xs, e, a}:
      G.both(lossless_graph(b), G.both(lossless_end(e), lossless_graph(a)))

# A replay as a run: the method on the recorded state, crossings from the tape.
def rerun(fuel: Nat, +p: Program(), k: Record) -> Res:
  match k:
    case Record{m, before, xs, e, a}:
      +b = before
      run(fuel, body(p, m), p, G.roots(b), G.nodes(b), Tape{xs})

# Run the method again from the record alone, and record that.
def replay(fuel: Nat, +p: Program(), k: Record) -> Record:
  match k:
    case Record{+m, +before, +xs, +e, +a}:
      record(m, G.roots(before), G.nodes(before), rerun(fuel, p, Record{m, before, xs, e, a}))

# The recorder
# ------------

type Entry is Data:
  Saved{record: Record}
  Dropped{method: Nat}

# One frame per probed call that is still running.
type Frame is Data:
  Keeping{method: Nat, args: Vals(), before: G.Graph, seen: List<&2, Crossing>}
  Skipping{method: Nat}

# `policy` decides, call by call, whether there is budget to save it. Any
# policy is a list of such decisions; when it ends, calls are dropped.
type Recorder is Data:
  Recorder{open: List<&2, Frame>, log: List<&2, Entry>, policy: List<&2, Bool>}

def enter(probed: Bool, +m: Nat, +args: Vals(), h: Heap(), r: Recorder) -> Recorder:
  match probed r:
    case False{} Recorder{o, l, p}:
      Recorder{o, l, p}
    case True{} Recorder{o, l, Nil{}}:
      Recorder{Skipping{m} <> o, l, Nil{}}
    case True{} Recorder{o, l, Con{False{}, p}}:
      Recorder{Skipping{m} <> o, l, p}
    case True{} Recorder{o, l, Con{True{}, p}}:
      Recorder{Keeping{m, args, capture(h, args), Nil{}} <> o, l, p}

# A crossing belongs to every call that is running.
def note_open(open: List<&2, Frame>, +xs: List<&2, Crossing>) -> List<&2, Frame>:
  match open:
    case Nil{}:
      Nil{}
    case Con{Keeping{m, a, b, seen}, t}:
      Keeping{m, a, b, G.join(Crossing, seen, xs)} <> note_open(t, xs)
    case Con{Skipping{m}, t}:
      Skipping{m} <> note_open(t, xs)

def note(r: Recorder, xs: List<&2, Crossing>) -> Recorder:
  match r:
    case Recorder{o, l, p}:
      Recorder{note_open(o, xs), l, p}

def leave(probed: Bool, out: Out, +h: Heap(), r: Recorder) -> Recorder:
  match probed r:
    case False{} Recorder{o, l, p}:
      Recorder{o, l, p}
    case True{} Recorder{Nil{}, l, p}:
      Recorder{Nil{}, l, p}
    case True{} Recorder{Con{Keeping{m, args, b, seen}, t}, l, p}:
      Recorder{t, G.join(Entry, l, [Saved{Record{m, b, seen, ending(out, h), capture(h, args)}}]), p}
    case True{} Recorder{Con{Skipping{m}, t}, l, p}:
      Recorder{t, G.join(Entry, l, [Dropped{m}]), p}

type Traced is Data:
  Traced{res: Res, recorder: Recorder}

def noted(r: Res, k: Recorder) -> Traced:
  match r:
    case Res{o, h, s, +xs}:
      Traced{Res{o, h, s, xs}, note(k, xs)}

def left(probed: Bool, t: Traced) -> Traced:
  match t:
    case Traced{Res{+o, +h, s, xs}, k}:
      Traced{Res{o, h, s, xs}, leave(probed, o, h, k)}

def prefix_traced(xs: List<&2, Crossing>, t: Traced) -> Traced:
  match t:
    case Traced{r, k}:
      Traced{prefix(xs, r), k}

def next_traced(t: Traced, k: G.Value -> Heap() -> Source -> Recorder -> Traced) -> Traced:
  match t:
    case Traced{Res{Returned{v}, h, s, xs}, r}:
      prefix_traced(xs, k(v, h, s, r))
    case Traced{Res{Threw{v}, h, s, xs}, r}:
      Traced{Res{Threw{v}, h, s, xs}, r}
    case Traced{Res{Unfinished{}, h, s, xs}, r}:
      Traced{Res{Unfinished{}, h, s, xs}, r}
    case Traced{Res{Strayed{}, h, s, xs}, r}:
      Traced{Res{Strayed{}, h, s, xs}, r}

def rescue_traced(t: Traced, k: G.Value -> Heap() -> Source -> Recorder -> Traced) -> Traced:
  match t:
    case Traced{Res{Returned{v}, h, s, xs}, r}:
      Traced{Res{Returned{v}, h, s, xs}, r}
    case Traced{Res{Threw{v}, h, s, xs}, r}:
      prefix_traced(xs, k(v, h, s, r))
    case Traced{Res{Unfinished{}, h, s, xs}, r}:
      Traced{Res{Unfinished{}, h, s, xs}, r}
    case Traced{Res{Strayed{}, h, s, xs}, r}:
      Traced{Res{Strayed{}, h, s, xs}, r}

# The program with probes on the methods in `probes`: the recorder acts when a
# probed method is entered, when it ends in any way, and on every crossing.
def traced(fuel: Nat, code: Code, +p: Program(), +env: Vals(), +h: Heap(), source: Source,
    +probes: List<&2, Nat>, k: Recorder) -> Traced:
  match fuel code:
    case 0n _:
      Traced{Res{Unfinished{}, h, source, Nil{}}, k}
    case 1n+f Do{s}:
      Traced{done(act(s, env, h), source), k}
    case 1n+f Let{a, b}:
      +g = f
      next_traced(traced(g, a, p, env, h, source, probes, k),
        v => h2 => s2 => k2 => traced(g, b, p, v <> env, h2, s2, probes, k2))
    case 1n+f If{x, a, b}:
      traced(f, branch(truthy(G.pick(env, x)), a, b), p, env, h, source, probes, k)
    case 1n+f Call{+m, xs}:
      +args = locals(xs, env)
      left(G.has(probes, m), traced(f, body(p, m), p, args, h, source, probes,
        enter(G.has(probes, m), m, args, h, k)))
    case 1n+f Ask{+op, x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      noted(answered(ask(source, op, sent), h, v, op, sent), k)
    case 1n+f Try{a, b}:
      +g = f
      rescue_traced(traced(g, a, p, env, h, source, probes, k),
        v => h2 => s2 => k2 => traced(g, b, p, v <> env, h2, s2, probes, k2))

# What really happened
# --------------------

# A call that took place: what it started with and how it went.
type Truth is Data:
  Truth{method: Nat, args: Vals(), heap: Heap(), res: Res}

def next_calls(r: Res, k: G.Value -> Heap() -> Source -> List<&2, Truth>) -> List<&2, Truth>:
  match r:
    case Res{Returned{v}, h, s, xs}:
      k(v, h, s)
    case Res{Threw{v}, h, s, xs}:
      Nil{}
    case Res{Unfinished{}, h, s, xs}:
      Nil{}
    case Res{Strayed{}, h, s, xs}:
      Nil{}

def rescue_calls(r: Res, k: G.Value -> Heap() -> Source -> List<&2, Truth>) -> List<&2, Truth>:
  match r:
    case Res{Returned{v}, h, s, xs}:
      Nil{}
    case Res{Threw{v}, h, s, xs}:
      k(v, h, s)
    case Res{Unfinished{}, h, s, xs}:
      Nil{}
    case Res{Strayed{}, h, s, xs}:
      Nil{}

# Every method call of a run, in the order in which they end. Defined from the
# plain program only: no recorder is involved.
def calls(fuel: Nat, code: Code, +p: Program(), +env: Vals(), +h: Heap(), +source: Source) -> List<&2, Truth>:
  match fuel code:
    case 0n _:
      Nil{}
    case 1n+f Do{s}:
      Nil{}
    case 1n+f Let{+a, b}:
      +g = f
      G.join(Truth, calls(g, a, p, env, h, source),
        next_calls(run(g, a, p, env, h, source), v => +h2 => +s2 => calls(g, b, p, v <> env, h2, s2)))
    case 1n+f If{x, a, b}:
      calls(f, branch(truthy(G.pick(env, x)), a, b), p, env, h, source)
    case 1n+f Call{+m, xs}:
      +g = f
      +args = locals(xs, env)
      G.join(Truth, calls(g, body(p, m), p, args, h, source),
        [Truth{m, args, h, run(g, body(p, m), p, args, h, source)}])
    case 1n+f Ask{op, x}:
      Nil{}
    case 1n+f Try{+a, b}:
      +g = f
      G.join(Truth, calls(g, a, p, env, h, source),
        rescue_calls(run(g, a, p, env, h, source), v => +h2 => +s2 => calls(g, b, p, v <> env, h2, s2)))

# Reading a recorded run
# ----------------------

def result(t: Traced) -> Res:
  match t:
    case Traced{r, k}:
      r

def recorder(t: Traced) -> Recorder:
  match t:
    case Traced{r, k}:
      k

def crossings(r: Res) -> List<&2, Crossing>:
  match r:
    case Res{o, h, s, xs}:
      xs

def keep(hit: Bool, t: Truth, rest: List<&2, Truth>) -> List<&2, Truth>:
  match hit:
    case False{}:
      rest
    case True{}:
      t <> rest

# The calls of probed methods.
def probed(+probes: List<&2, Nat>, ts: List<&2, Truth>) -> List<&2, Truth>:
  match ts:
    case Nil{}:
      Nil{}
    case Con{Truth{+m, a, h, r}, t}:
      keep(G.has(probes, m), Truth{m, a, h, r}, probed(probes, t))

# A saved entry holds exactly what happened; a dropped one names the method.
def HonestEntry(e: Entry, t: Truth) -> Data:
  match e t:
    case Saved{k} Truth{m, args, h, r}:
      {k == record(m, args, h, r) : Record}
    case Dropped{n} Truth{m, args, h, r}:
      {n == m : Nat}

# The log and the calls agree, one by one.
def Honest(es: List<&2, Entry>, ts: List<&2, Truth>) -> Data:
  match es ts:
    case Nil{} Nil{}:
      Unit
    case Nil{} Con{t, tt}:
      Empty
    case Con{e, et} Nil{}:
      Empty
    case Con{e, et} Con{t, tt}:
      Sigma<&2, &2, HonestEntry(e, t), _ => Honest(et, tt)>

def open(k: Recorder) -> List<&2, Frame>:
  match k:
    case Recorder{o, l, p}:
      o

def log(k: Recorder) -> List<&2, Entry>:
  match k:
    case Recorder{o, l, p}:
      l

# Verdicts
# --------

def same_numbers(xs: List<&2, Nat>, ys: List<&2, Nat>) -> Bool:
  match xs ys:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{y, yt}:
      False{}
    case Con{x, xt} Nil{}:
      False{}
    case Con{x, xt} Con{y, yt}:
      G.both(G.eq(x, y), same_numbers(xt, yt))

def same_reply(a: Reply, b: Reply) -> Bool:
  match a b:
    case Reply{ok, c, d} Reply{ok2, c2, d2}:
      G.both(G.iff(ok, ok2), G.both(G.eq(c, c2), same_numbers(d, d2)))

def same_crossings(xs: List<&2, Crossing>, ys: List<&2, Crossing>) -> Bool:
  match xs ys:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{y, yt}:
      False{}
    case Con{x, xt} Nil{}:
      False{}
    case Con{Crossing{o, g, r}, xt} Con{Crossing{o2, g2, r2}, yt}:
      G.both(G.eq(o, o2), G.both(same_graph(g, g2), G.both(same_reply(r, r2), same_crossings(xt, yt))))

def same_end(e: Ending, f: Ending) -> Bool:
  match e f:
    case Gave{g} Gave{h}:
      same_graph(g, h)
    case Raised{g} Raised{h}:
      same_graph(g, h)
    case CutShort{} CutShort{}:
      True{}
    case WentAstray{} WentAstray{}:
      True{}
    case _ _:
      False{}

def same_record(k: Record, j: Record) -> Bool:
  match k j:
    case Record{m, b, xs, e, a} Record{m2, b2, ys, e2, a2}:
      G.both(G.eq(m, m2), G.both(same_graph(b, b2), G.both(same_crossings(xs, ys),
        G.both(same_end(e, e2), same_graph(a, a2)))))

type Verdict is Data:
  Reproduced{}
  Diverged{}
  NotComparable{}

def cut_short(k: Record) -> Bool:
  match k:
    case Record{m, b, xs, CutShort{}, a}:
      True{}
    case Record{m, b, xs, Gave{g}, a}:
      False{}
    case Record{m, b, xs, Raised{g}, a}:
      False{}
    case Record{m, b, xs, WentAstray{}, a}:
      False{}

def judge(complete: Bool, cut: Bool, same: Bool) -> Verdict:
  match complete cut same:
    case False{} _ _:
      NotComparable{}
    case True{} True{} _:
      NotComparable{}
    case True{} False{} False{}:
      Diverged{}
    case True{} False{} True{}:
      Reproduced{}

# An incomplete record, or a replay that ran out of fuel, decides nothing.
def verdict(+fuel: Nat, +p: Program(), +k: Record) -> Verdict:
  +again = replay(fuel, p, k)
  judge(complete(k), cut_short(again), same_record(again, k))

def reproduced(v: Verdict) -> Bool:
  match v:
    case Reproduced{}:
      True{}
    case Diverged{}:
      False{}
    case NotComparable{}:
      False{}

# Does every complete record of the log reproduce?
def entry_reproduces(+fuel: Nat, +p: Program(), e: Entry) -> Bool:
  match e:
    case Saved{+k}:
      G.either(Bool.not(complete(k)), reproduced(verdict(fuel, p, k)))
    case Dropped{m}:
      True{}

def all_reproduce(+fuel: Nat, +p: Program(), log: List<&2, Entry>) -> Bool:
  match log:
    case Nil{}:
      True{}
    case Con{e, t}:
      G.both(entry_reproduces(fuel, p, e), all_reproduce(fuel, p, t))

# Counting
# --------

def tick(hit: Bool, n: Nat) -> Nat:
  match hit:
    case False{}:
      n
    case True{}:
      1n+n

# How often method m was called.
def times(+m: Nat, ts: List<&2, Truth>) -> Nat:
  match ts:
    case Nil{}:
      0n
    case Con{Truth{n, a, h, r}, t}:
      tick(G.eq(m, n), times(m, t))

# How many of its calls were saved, and how many were declared as dropped.
def saved(+m: Nat, log: List<&2, Entry>) -> Nat:
  match log:
    case Nil{}:
      0n
    case Con{Saved{Record{n, b, xs, e, a}}, t}:
      tick(G.eq(m, n), saved(m, t))
    case Con{Dropped{n}, t}:
      saved(m, t)

def dropped(+m: Nat, log: List<&2, Entry>) -> Nat:
  match log:
    case Nil{}:
      0n
    case Con{Saved{k}, t}:
      dropped(m, t)
    case Con{Dropped{n}, t}:
      tick(G.eq(m, n), dropped(m, t))

# Same shape
# ----------

# There is a matching that shows that g and h have the same shape.
def SameShape(+g: G.Graph, +h: G.Graph) -> Data:
  Sigma<&2, &2, List<&2, G.Link>, m => {G.isomorphic(m, g, h) == True{} : Bool}>

# Both runs returned, or both threw, values of the same shape.
def SameOutcome(a: Res, b: Res) -> Data:
  match a b:
    case Res{Returned{v}, h, s, xs} Res{Returned{w}, k, t, ys}:
      SameShape(G.Graph{h, [v]}, G.Graph{k, [w]})
    case Res{Threw{v}, h, s, xs} Res{Threw{w}, k, t, ys}:
      SameShape(G.Graph{h, [v]}, G.Graph{k, [w]})
    case _ _:
      Empty

def heap_after(r: Res) -> Heap():
  match r:
    case Res{o, h, s, xs}:
      h

def start(k: Record) -> G.Graph:
  match k:
    case Record{m, before, xs, e, a}:
      before

def method_of(k: Record) -> Nat:
  match k:
    case Record{m, b, xs, e, a}:
      m
