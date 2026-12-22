import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./program.bend as P
import ./recording.bend as R

# Running the same code again: with a tape instead of the world, and with more
# fuel.

# Equality tests on graphs
# ------------------------

def plain_refl(v: G.Value) -> L.Is(G.identical(v, v)):
  match v:
    case G.Null{}:
      {==}
    case G.Prim{c}:
      L.eq_refl(c)
    case G.Ref{i}:
      L.eq_refl(i)

def plains_refl(vs: P.Vals()) -> L.Is(P.same_plains(vs, vs)):
  match vs:
    case Nil{}:
      {==}
    case Con{+v, +t}:
      L.both_i(G.identical(v, v), P.same_plains(t, t), plain_refl(v), plains_refl(t))

def heap_refl(ns: P.Heap()) -> L.Is(P.same_heap(ns, ns)):
  match ns:
    case Nil{}:
      {==}
    case Con{G.Node{+l, +vs}, +t}:
      L.both_i(G.eq(l, l), G.both(P.same_plains(vs, vs), P.same_heap(t, t)), L.eq_refl(l),
        L.both_i(P.same_plains(vs, vs), P.same_heap(t, t), plains_refl(vs), heap_refl(t)))

def graph_refl(g: G.Graph) -> L.Is(P.same_graph(g, g)):
  match g:
    case G.Graph{+ns, +rs}:
      L.both_i(P.same_heap(ns, ns), P.same_plains(rs, rs), heap_refl(ns), plains_refl(rs))

# The tape stands in for the world
# --------------------------------

def live(s: P.Source) -> Bool:
  match s:
    case P.World{rules, state}:
      True{}
    case P.Tape{xs}:
      False{}

def source(r: P.Res) -> P.Source:
  match r:
    case P.Res{o, h, s, xs}:
      s

def live_answer(a: P.Answer) -> Bool:
  match a:
    case P.NoAnswer{}:
      False{}
    case P.Answer{r, s}:
      live(s)

def consult_live.at(hit: Bool, -rules: List<&2, P.Rule>, -r: P.Reply, -n: Nat, -a: P.Answer, e: L.Is(live_answer(a)))
  -> L.Is(live_answer(P.consult.at(hit, rules, r, n, a))):
  match hit:
    case False{}:
      e
    case True{}:
      {==}

def consult_live(todo: List<&2, P.Rule>, +rules: List<&2, P.Rule>, +state: Nat, +op: Nat, +sent: G.Graph)
  -> L.Is(live_answer(P.consult(todo, rules, state, op, sent))):
  match todo:
    case Nil{}:
      {==}
    case Con{P.Rule{+s, +o, +g, r, n}, +t}:
      consult_live.at(G.both(G.eq(state, s), G.both(G.eq(op, o), P.same_graph(sent, g))), rules, r, n,
        P.consult(t, rules, state, op, sent), consult_live(t, rules, state, op, sent))

def ask_live(s: P.Source, +op: Nat, +sent: G.Graph, e: L.Is(live(s))) -> L.Is(live_answer(P.ask(s, op, sent))):
  match s:
    case P.World{+rules, +state}:
      consult_live(rules, rules, state, op, sent)
    case P.Tape{xs}:
      L.clash(L.Is(live_answer(P.ask(P.Tape{xs}, op, sent))), e)

# The same result, at the point of the tape where `rest` is left.
def retape(r: P.Res, rest: R.Xs()) -> P.Res:
  match r:
    case P.Res{o, h, s, xs}:
      P.Res{o, h, P.Tape{rest}, xs}

def answered_live(a: P.Answer, -h: P.Heap(), -v: G.Value, -op: Nat, -sent: G.Graph, e: L.Is(live_answer(a)))
  -> L.Is(live(source(P.answered(a, h, v, op, sent)))):
  match a:
    case P.NoAnswer{}:
      e
    case P.Answer{P.Reply{ok, c, d}, s}:
      e

def answered_taped(a: P.Answer, +h: P.Heap(), +v: G.Value, +op: Nat, +sent: G.Graph, +rest: R.Xs(),
    e: L.Is(live_answer(a)))
  -> {P.answered(P.ask(P.Tape{G.join(P.Crossing, P.crossings(P.answered(a, h, v, op, sent)), rest)}, op, sent),
          h, v, op, sent) == retape(P.answered(a, h, v, op, sent), rest) : P.Res}:
  match a:
    case P.NoAnswer{}:
      L.clash({P.answered(P.ask(P.Tape{rest}, op, sent), h, v, op, sent)
        == retape(P.answered(P.NoAnswer{}, h, v, op, sent), rest) : P.Res}, e)
    case P.Answer{P.Reply{+ok, +c, +d}, +s}:
      %Equal.sym(Bool, G.both(G.eq(op, op), P.same_graph(sent, sent)), True{},
          L.both_i(G.eq(op, op), P.same_graph(sent, sent), L.eq_refl(op), graph_refl(sent)))
        : {P.answered(P.rewind(_, P.Reply{ok, c, d}, rest), h, v, op, sent)
            == retape(P.answered(P.Answer{P.Reply{ok, c, d}, s}, h, v, op, sent), rest) : P.Res}
      {==}

def prefix_live(-xs: R.Xs(), r: P.Res, e: L.Is(live(source(r)))) -> L.Is(live(source(P.prefix(xs, r)))):
  match r:
    case P.Res{o, h, s, ys}:
      e

def KeepsLive(j: R.Next()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @e: L.Is(live(s)) -> L.Is(live(source(j(v, h, s))))

def next_live(r: P.Res, j: R.Next(), e: L.Is(live(source(r))), k: KeepsLive(j)) -> L.Is(live(source(P.next(r, j)))):
  match r:
    case P.Res{P.Returned{+v}, +h, +s, xs}:
      prefix_live(xs, j(v, h, s), k(v, h, s, e))
    case P.Res{P.Threw{v}, h, s, xs}:
      e
    case P.Res{P.Unfinished{}, h, s, xs}:
      e
    case P.Res{P.Strayed{}, h, s, xs}:
      e

def rescue_live(r: P.Res, j: R.Next(), e: L.Is(live(source(r))), k: KeepsLive(j)) -> L.Is(live(source(P.rescue(r, j)))):
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      e
    case P.Res{P.Threw{+v}, +h, +s, xs}:
      prefix_live(xs, j(v, h, s), k(v, h, s, e))
    case P.Res{P.Unfinished{}, h, s, xs}:
      e
    case P.Res{P.Strayed{}, h, s, xs}:
      e

def done_live(a: P.Act, -s: P.Source, e: L.Is(live(s))) -> L.Is(live(source(P.done(a, s)))):
  match a:
    case P.Act{o, h}:
      e

# A run against a world ends with a world.
def run_live(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source, +e: L.Is(live(s)))
  -> L.Is(live(source(P.run(fuel, code, p, env, h, s)))):
  match fuel code:
    case 0n code:
      e
    case 1n+f P.Do{+d}:
      done_live(P.act(d, env, h), s, e)
    case 1n+f P.Let{+a, +b}:
      +g = f
      next_live(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        run_live(g, a, p, env, h, s, e), +v => +h2 => +s2 => e2 => run_live(g, b, p, v <> env, h2, s2, e2))
    case 1n+f P.If{+x, +a, +b}:
      run_live(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s, e)
    case 1n+f P.Call{+m, +xs}:
      run_live(f, P.body(p, m), p, P.locals(xs, env), h, s, e)
    case 1n+f P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      answered_live(P.ask(s, op, sent), h, v, op, sent, ask_live(s, op, sent, e))
    case 1n+f P.Try{+a, +b}:
      +g = f
      rescue_live(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2),
        run_live(g, a, p, env, h, s, e), +v => +h2 => +s2 => e2 => run_live(g, b, p, v <> env, h2, s2, e2))

def prefix_retape(-xs: R.Xs(), r: P.Res, -rest: R.Xs())
  -> {P.prefix(xs, retape(r, rest)) == retape(P.prefix(xs, r), rest) : P.Res}:
  match r:
    case P.Res{o, h, s, ys}:
      {==}

def OnTape() -> Type:
  R.Xs() -> P.Res

def Taped(t: OnTape(), r: P.Res) -> Type:
  @+rest: R.Xs() -> {t(G.join(P.Crossing, P.crossings(r), rest)) == retape(r, rest) : P.Res}

def TapedNext(j: R.Next()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @e: L.Is(live(s)) -> @+rest: R.Xs()
    -> {j(v, h, P.Tape{G.join(P.Crossing, P.crossings(j(v, h, s)), rest)}) == retape(j(v, h, s), rest) : P.Res}

# The first part leaves on the tape what the second part, which gave q, needs.
def first_part(+xs: R.Xs(), +q: P.Res, +rest: R.Xs(), -o: P.Out, -h: P.Heap(), -s: P.Source, -t: OnTape(),
    a: Taped(t, P.Res{o, h, s, xs}))
  -> {t(G.join(P.Crossing, P.crossings(P.prefix(xs, q)), rest))
      == P.Res{o, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}, xs} : P.Res}:
  %Equal.sym(R.Xs(), P.crossings(P.prefix(xs, q)), G.join(P.Crossing, xs, P.crossings(q)), R.crossings_prefix(xs, q))
    : {t(G.join(P.Crossing, _, rest)) == P.Res{o, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}, xs} : P.Res}
  %Equal.sym(R.Xs(), G.join(P.Crossing, G.join(P.Crossing, xs, P.crossings(q)), rest),
      G.join(P.Crossing, xs, G.join(P.Crossing, P.crossings(q), rest)),
      L.join_assoc(P.Crossing, xs, P.crossings(q), rest))
    : {t(_) == P.Res{o, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}, xs} : P.Res}
  a(G.join(P.Crossing, P.crossings(q), rest))

def both_parts(+xs: R.Xs(), +q: P.Res, +rest: R.Xs(), -j: P.Source -> P.Res,
    b: {j(P.Tape{G.join(P.Crossing, P.crossings(q), rest)}) == retape(q, rest) : P.Res})
  -> {P.prefix(xs, j(P.Tape{G.join(P.Crossing, P.crossings(q), rest)})) == retape(P.prefix(xs, q), rest) : P.Res}:
  %Equal.sym(P.Res, j(P.Tape{G.join(P.Crossing, P.crossings(q), rest)}), retape(q, rest), b)
    : {P.prefix(xs, _) == retape(P.prefix(xs, q), rest) : P.Res}
  prefix_retape(xs, q, rest)

def next_taped.at(+xs: R.Xs(), +q: P.Res, +rest: R.Xs(), -v: G.Value, -h: P.Heap(), -s: P.Source, -t: OnTape(),
    -j: R.Next(), a: Taped(t, P.Res{P.Returned{v}, h, s, xs}),
    b: {j(v, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}) == retape(q, rest) : P.Res})
  -> {P.next(t(G.join(P.Crossing, P.crossings(P.prefix(xs, q)), rest)), j) == retape(P.prefix(xs, q), rest) : P.Res}:
  %Equal.sym(P.Res, t(G.join(P.Crossing, P.crossings(P.prefix(xs, q)), rest)),
      P.Res{P.Returned{v}, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}, xs},
      first_part(xs, q, rest, P.Returned{v}, h, s, t, a))
    : {P.next(_, j) == retape(P.prefix(xs, q), rest) : P.Res}
  both_parts(xs, q, rest, x => j(v, h, x), b)

def rescue_taped.at(+xs: R.Xs(), +q: P.Res, +rest: R.Xs(), -v: G.Value, -h: P.Heap(), -s: P.Source, -t: OnTape(),
    -j: R.Next(), a: Taped(t, P.Res{P.Threw{v}, h, s, xs}),
    b: {j(v, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}) == retape(q, rest) : P.Res})
  -> {P.rescue(t(G.join(P.Crossing, P.crossings(P.prefix(xs, q)), rest)), j) == retape(P.prefix(xs, q), rest) : P.Res}:
  %Equal.sym(P.Res, t(G.join(P.Crossing, P.crossings(P.prefix(xs, q)), rest)),
      P.Res{P.Threw{v}, h, P.Tape{G.join(P.Crossing, P.crossings(q), rest)}, xs},
      first_part(xs, q, rest, P.Threw{v}, h, s, t, a))
    : {P.rescue(_, j) == retape(P.prefix(xs, q), rest) : P.Res}
  both_parts(xs, q, rest, x => j(v, h, x), b)

# If a first part that ends the run is the same on tape, so is the whole.
def stop_taped(-c: P.Res -> P.Res, -r: P.Res, -rest: R.Xs(), -t: OnTape(), a: Taped(t, r), +rest2: R.Xs(),
    same: {c(retape(r, rest2)) == retape(r, rest2) : P.Res})
  -> {c(t(G.join(P.Crossing, P.crossings(r), rest2))) == retape(r, rest2) : P.Res}:
  %Equal.sym(P.Res, t(G.join(P.Crossing, P.crossings(r), rest2)), retape(r, rest2), a(rest2))
    : {c(_) == retape(r, rest2) : P.Res}
  same

def next_taped(r: P.Res, +rest: R.Xs(), -t: OnTape(), j: R.Next(), e: L.Is(live(source(r))), a: Taped(t, r),
    b: TapedNext(j))
  -> {P.next(t(G.join(P.Crossing, P.crossings(P.next(r, j)), rest)), j) == retape(P.next(r, j), rest) : P.Res}:
  match r:
    case P.Res{P.Returned{+v}, +h, +s, +xs}:
      next_taped.at(xs, j(v, h, s), rest, v, h, s, t, j, a, b(v, h, s, e, rest))
    case P.Res{P.Threw{v}, h, s, xs}:
      stop_taped(x => P.next(x, j), P.Res{P.Threw{v}, h, s, xs}, rest, t, a, rest, {==})
    case P.Res{P.Unfinished{}, h, s, xs}:
      stop_taped(x => P.next(x, j), P.Res{P.Unfinished{}, h, s, xs}, rest, t, a, rest, {==})
    case P.Res{P.Strayed{}, h, s, xs}:
      stop_taped(x => P.next(x, j), P.Res{P.Strayed{}, h, s, xs}, rest, t, a, rest, {==})

def rescue_taped(r: P.Res, +rest: R.Xs(), -t: OnTape(), j: R.Next(), e: L.Is(live(source(r))), a: Taped(t, r),
    b: TapedNext(j))
  -> {P.rescue(t(G.join(P.Crossing, P.crossings(P.rescue(r, j)), rest)), j) == retape(P.rescue(r, j), rest) : P.Res}:
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      stop_taped(x => P.rescue(x, j), P.Res{P.Returned{v}, h, s, xs}, rest, t, a, rest, {==})
    case P.Res{P.Threw{+v}, +h, +s, +xs}:
      rescue_taped.at(xs, j(v, h, s), rest, v, h, s, t, j, a, b(v, h, s, e, rest))
    case P.Res{P.Unfinished{}, h, s, xs}:
      stop_taped(x => P.rescue(x, j), P.Res{P.Unfinished{}, h, s, xs}, rest, t, a, rest, {==})
    case P.Res{P.Strayed{}, h, s, xs}:
      stop_taped(x => P.rescue(x, j), P.Res{P.Strayed{}, h, s, xs}, rest, t, a, rest, {==})

def done_taped(a: P.Act, -s: P.Source, +rest: R.Xs())
  -> {P.done(a, P.Tape{G.join(P.Crossing, P.crossings(P.done(a, s)), rest)}) == retape(P.done(a, s), rest) : P.Res}:
  match a:
    case P.Act{o, h}:
      {==}

# Answering from the recorded crossings gives the same result as the world did.
def taped(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source, +rest: R.Xs(),
    +e: L.Is(live(s)))
  -> {P.run(fuel, code, p, env, h, P.Tape{G.join(P.Crossing, P.crossings(P.run(fuel, code, p, env, h, s)), rest)})
      == retape(P.run(fuel, code, p, env, h, s), rest) : P.Res}:
  match fuel code:
    case 0n code:
      {==}
    case 1n+f P.Do{+d}:
      done_taped(P.act(d, env, h), s, rest)
    case 1n+f P.Let{+a, +b}:
      +g = f
      next_taped(P.run(g, a, p, env, h, s), rest, x => P.run(g, a, p, env, h, P.Tape{x}),
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2), run_live(g, a, p, env, h, s, e),
        +r2 => taped(g, a, p, env, h, s, r2, e),
        +v => +h2 => +s2 => +e2 => +r2 => taped(g, b, p, v <> env, h2, s2, r2, e2))
    case 1n+f P.If{+x, +a, +b}:
      taped(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s, rest, e)
    case 1n+f P.Call{+m, +xs}:
      taped(f, P.body(p, m), p, P.locals(xs, env), h, s, rest, e)
    case 1n+f P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +sent = G.canonical(G.Graph{h, [v]})
      answered_taped(P.ask(s, op, sent), h, v, op, sent, rest, ask_live(s, op, sent, e))
    case 1n+f P.Try{+a, +b}:
      +g = f
      rescue_taped(P.run(g, a, p, env, h, s), rest, x => P.run(g, a, p, env, h, P.Tape{x}),
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2), run_live(g, a, p, env, h, s, e),
        +r2 => taped(g, a, p, env, h, s, r2, e),
        +v => +h2 => +s2 => +e2 => +r2 => taped(g, b, p, v <> env, h2, s2, r2, e2))

# More fuel changes nothing once a run has ended
# ----------------------------------------------

def ended(r: P.Res) -> Bool:
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      True{}
    case P.Res{P.Threw{v}, h, s, xs}:
      True{}
    case P.Res{P.Unfinished{}, h, s, xs}:
      False{}
    case P.Res{P.Strayed{}, h, s, xs}:
      True{}

def ended_prefix(-xs: R.Xs(), r: P.Res, e: L.Is(ended(P.prefix(xs, r)))) -> L.Is(ended(r)):
  match r:
    case P.Res{P.Returned{v}, h, s, ys}:
      e
    case P.Res{P.Threw{v}, h, s, ys}:
      e
    case P.Res{P.Unfinished{}, h, s, ys}:
      e
    case P.Res{P.Strayed{}, h, s, ys}:
      e

def next_ended(r: P.Res, -j: R.Next(), e: L.Is(ended(P.next(r, j)))) -> L.Is(ended(r)):
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h, s, xs}:
      e
    case P.Res{P.Strayed{}, h, s, xs}:
      {==}

def rescue_ended(r: P.Res, -j: R.Next(), e: L.Is(ended(P.rescue(r, j)))) -> L.Is(ended(r)):
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h, s, xs}:
      e
    case P.Res{P.Strayed{}, h, s, xs}:
      {==}

def SameEnd(k: R.Next(), j: R.Next()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @e: L.Is(ended(j(v, h, s))) -> {k(v, h, s) == j(v, h, s) : P.Res}

def next_longer(r: P.Res, -k: R.Next(), j: R.Next(), e: L.Is(ended(P.next(r, j))), a: SameEnd(k, j))
  -> {P.next(r, k) == P.next(r, j) : P.Res}:
  match r:
    case P.Res{P.Returned{+v}, +h, +s, +xs}:
      Equal.cong(P.Res, P.Res, x => P.prefix(xs, x), k(v, h, s), j(v, h, s),
        a(v, h, s, ended_prefix(xs, j(v, h, s), e)))
    case P.Res{P.Threw{v}, h, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h, s, xs}:
      {==}
    case P.Res{P.Strayed{}, h, s, xs}:
      {==}

def rescue_longer(r: P.Res, -k: R.Next(), j: R.Next(), e: L.Is(ended(P.rescue(r, j))), a: SameEnd(k, j))
  -> {P.rescue(r, k) == P.rescue(r, j) : P.Res}:
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      {==}
    case P.Res{P.Threw{+v}, +h, +s, +xs}:
      Equal.cong(P.Res, P.Res, x => P.prefix(xs, x), k(v, h, s), j(v, h, s),
        a(v, h, s, ended_prefix(xs, j(v, h, s), e)))
    case P.Res{P.Unfinished{}, h, s, xs}:
      {==}
    case P.Res{P.Strayed{}, h, s, xs}:
      {==}

def longer(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source,
    +e: L.Is(ended(P.run(fuel, code, p, env, h, s))))
  -> {P.run(1n+fuel, code, p, env, h, s) == P.run(fuel, code, p, env, h, s) : P.Res}:
  match fuel code:
    case 0n code:
      L.clash({P.run(1n, code, p, env, h, s) == P.run(0n, code, p, env, h, s) : P.Res}, e)
    case 1n+f P.Do{d}:
      {==}
    case 1n+f P.Let{+a, +b}:
      +g = f
      %Equal.sym(P.Res, P.run(1n+g, a, p, env, h, s), P.run(g, a, p, env, h, s),
          longer(g, a, p, env, h, s,
            next_ended(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2), e)))
        : {P.next(_, v => h2 => s2 => P.run(1n+g, b, p, v <> env, h2, s2))
            == P.next(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2)) : P.Res}
      next_longer(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(1n+g, b, p, v <> env, h2, s2),
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2), e,
        +v => +h2 => +s2 => e2 => longer(g, b, p, v <> env, h2, s2, e2))
    case 1n+f P.If{+x, +a, +b}:
      longer(f, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s, e)
    case 1n+f P.Call{+m, +xs}:
      longer(f, P.body(p, m), p, P.locals(xs, env), h, s, e)
    case 1n+f P.Ask{op, x}:
      {==}
    case 1n+f P.Try{+a, +b}:
      +g = f
      %Equal.sym(P.Res, P.run(1n+g, a, p, env, h, s), P.run(g, a, p, env, h, s),
          longer(g, a, p, env, h, s,
            rescue_ended(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2), e)))
        : {P.rescue(_, v => h2 => s2 => P.run(1n+g, b, p, v <> env, h2, s2))
            == P.rescue(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2)) : P.Res}
      rescue_longer(P.run(g, a, p, env, h, s), v => h2 => s2 => P.run(1n+g, b, p, v <> env, h2, s2),
        v => h2 => s2 => P.run(g, b, p, v <> env, h2, s2), e,
        +v => +h2 => +s2 => e2 => longer(g, b, p, v <> env, h2, s2, e2))
