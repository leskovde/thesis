import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./covering.bend as V
import ./matching.bend as M
import ./program.bend as P
import ./recording.bend as R
import ./rerunning.bend as T
import ./staying.bend as S
import ./moving.bend as W
import ./shapes.bend as H

# A complete record reproduces, and a reproduced record was true.

# Nothing lost
# ------------

def unstrip(ns: P.Heap(), e: L.Is(P.lossless(P.strip(ns)))) -> {P.strip(ns) == ns : P.Heap()}:
  match ns:
    case Nil{}:
      {==}
    case Con{G.Node{0n, vs}, t}:
      L.clash({G.Node{0n, Nil{}} <> P.strip(t) == G.Node{0n, vs} <> t : P.Heap()}, e)
    case Con{G.Node{1n+l, vs}, +t}:
      L.cons(G.Node, G.Node{1n+l, vs}, P.strip(t), t, unstrip(t, e))

def unstrip_graph(g: G.Graph, e: L.Is(P.lossless_graph(P.strip_graph(g)))) -> {P.strip_graph(g) == g : G.Graph}:
  match g:
    case G.Graph{+ns, +rs}:
      Equal.cong(P.Heap(), G.Graph, x => G.Graph{x, rs}, P.strip(ns), ns, unstrip(ns, e))

# A snapshot without losses is the canonical form of the real state.
def capture_true(+h: P.Heap(), +vs: P.Vals(), e: L.Is(P.lossless_graph(P.capture(h, vs))))
  -> {P.capture(h, vs) == G.canonical(G.Graph{h, vs}) : G.Graph}:
  unstrip_graph(G.canonical(G.Graph{h, vs}), e)

# Records of matched runs
# -----------------------

def capture_same(+m: List<&2, G.Link>, +h: P.Heap(), +k: P.Heap(), +vs: P.Vals(), +ws: P.Vals(), +e: L.Is(W.near(m, h, k)),
    r: L.Is(G.same_values(m, vs, ws))) -> {P.capture(h, vs) == P.capture(k, ws) : G.Graph}:
  Equal.cong(G.Graph, G.Graph, P.strip_graph, G.canonical(G.Graph{h, vs}), G.canonical(G.Graph{k, ws}),
    W.near_form(m, h, k, vs, ws, e, r))

def ending_same(o: P.Out, u: P.Out, +m: List<&2, G.Link>, +h: P.Heap(), +k: P.Heap(), +e: L.Is(W.near(m, h, k)),
    f: L.Is(W.same_out(m, o, u))) -> {P.ending(o, h) == P.ending(u, k) : P.Ending}:
  match o u:
    case P.Returned{+v} P.Returned{+w}:
      Equal.cong(G.Graph, P.Ending, x => P.Gave{x}, P.capture(h, [v]), P.capture(k, [w]),
        capture_same(m, h, k, [v], [w], e, W.one_value(m, v, w, f)))
    case P.Threw{+v} P.Threw{+w}:
      Equal.cong(G.Graph, P.Ending, x => P.Raised{x}, P.capture(h, [v]), P.capture(k, [w]),
        capture_same(m, h, k, [v], [w], e, W.one_value(m, v, w, f)))
    case P.Unfinished{} P.Unfinished{}:
      {==}
    case P.Strayed{} P.Strayed{}:
      {==}
    case P.Returned{v} P.Threw{w}:
      L.clash({P.ending(P.Returned{v}, h) == P.ending(P.Threw{w}, k) : P.Ending}, f)
    case P.Returned{v} P.Unfinished{}:
      L.clash({P.ending(P.Returned{v}, h) == P.ending(P.Unfinished{}, k) : P.Ending}, f)
    case P.Returned{v} P.Strayed{}:
      L.clash({P.ending(P.Returned{v}, h) == P.ending(P.Strayed{}, k) : P.Ending}, f)
    case P.Threw{v} P.Returned{w}:
      L.clash({P.ending(P.Threw{v}, h) == P.ending(P.Returned{w}, k) : P.Ending}, f)
    case P.Threw{v} P.Unfinished{}:
      L.clash({P.ending(P.Threw{v}, h) == P.ending(P.Unfinished{}, k) : P.Ending}, f)
    case P.Threw{v} P.Strayed{}:
      L.clash({P.ending(P.Threw{v}, h) == P.ending(P.Strayed{}, k) : P.Ending}, f)
    case P.Unfinished{} P.Returned{w}:
      L.clash({P.ending(P.Unfinished{}, h) == P.ending(P.Returned{w}, k) : P.Ending}, f)
    case P.Unfinished{} P.Threw{w}:
      L.clash({P.ending(P.Unfinished{}, h) == P.ending(P.Threw{w}, k) : P.Ending}, f)
    case P.Unfinished{} P.Strayed{}:
      L.clash({P.ending(P.Unfinished{}, h) == P.ending(P.Strayed{}, k) : P.Ending}, f)
    case P.Strayed{} P.Returned{w}:
      L.clash({P.ending(P.Strayed{}, h) == P.ending(P.Returned{w}, k) : P.Ending}, f)
    case P.Strayed{} P.Threw{w}:
      L.clash({P.ending(P.Strayed{}, h) == P.ending(P.Threw{w}, k) : P.Ending}, f)
    case P.Strayed{} P.Unfinished{}:
      L.clash({P.ending(P.Strayed{}, h) == P.ending(P.Unfinished{}, k) : P.Ending}, f)

def record_same(+c: Nat, +m: List<&2, G.Link>, +args: P.Vals(), +brgs: P.Vals(), +h: P.Heap(), +k: P.Heap(), r: P.Res, q: P.Res,
    +e: L.Is(W.near(m, h, k)), +f: L.Is(G.same_values(m, args, brgs)), s: W.Sim<m, r, q>)
  -> {P.record(c, args, h, r) == P.record(c, brgs, k, q) : P.Record}:
  match r q s:
    case P.Res{+o, +h2, a, +xs} P.Res{+u, +k2, b, +ys} W.Sim{+pre, +heaps, +outs, srcs, +logs}:
      %capture_same(m, h, k, args, brgs, e, f)
        : {P.Record{c, P.capture(h, args), xs, P.ending(o, h2), P.capture(h2, args)}
            == P.Record{c, _, ys, P.ending(u, k2), P.capture(k2, brgs)} : P.Record}
      %logs
        : {P.Record{c, P.capture(h, args), xs, P.ending(o, h2), P.capture(h2, args)}
            == P.Record{c, P.capture(h, args), _, P.ending(u, k2), P.capture(k2, brgs)} : P.Record}
      %ending_same(o, u, W.more(pre, m), h2, k2, heaps, outs)
        : {P.Record{c, P.capture(h, args), xs, P.ending(o, h2), P.capture(h2, args)}
            == P.Record{c, P.capture(h, args), xs, _, P.capture(k2, brgs)} : P.Record}
      %capture_same(W.more(pre, m), h2, k2, args, brgs, heaps, W.values_more(pre, m, args, brgs, f))
        : {P.Record{c, P.capture(h, args), xs, P.ending(o, h2), P.capture(h2, args)}
            == P.Record{c, P.capture(h, args), xs, P.ending(o, h2), _} : P.Record}
      {==}

def record_parts(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res)
  -> {P.record(c, args, h, r)
      == P.Record{c, P.capture(h, args), P.crossings(r), P.ending(S.out(r), S.heap(r)), P.capture(S.heap(r), args)} : P.Record}:
  match r:
    case P.Res{o, h2, s, xs}:
      {==}

def record_retape(-c: Nat, -args: P.Vals(), -h: P.Heap(), r: P.Res, -rest: R.Xs())
  -> {P.record(c, args, h, T.retape(r, rest)) == P.record(c, args, h, r) : P.Record}:
  match r:
    case P.Res{o, h2, s, xs}:
      {==}

# Replaying from the canonical state
# ----------------------------------

def replay_moved(+f: Nat, +p: P.Program(), +c: Nat, +args: P.Vals(), +h: P.Heap(), +xs: R.Xs(),
    +w: L.Is(G.well_formed(G.Graph{h, args})))
  -> {P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, P.Tape{xs}))
      == P.record(c, G.roots(G.canonical(G.Graph{h, args})), G.nodes(G.canonical(G.Graph{h, args})),
          P.run(f, P.body(p, c), p, G.roots(G.canonical(G.Graph{h, args})), G.nodes(G.canonical(G.Graph{h, args})), P.Tape{xs}))
      : P.Record}:
  +g = {G.Graph{h, args} : G.Graph}
  +o = G.order(g)
  +m = M.own(o, o)
  +k = G.canonical(g)
  +c1 = V.order_covers(g, w)
  +e = L.both_i(G.one_to_one(m, m), G.same_nodes(m, m, h, G.nodes(k)), M.own_unique(o, o, M.listed_self(o)),
    M.own_nodes(o, o, h, M.listed_self(o), M.covers_nodes(o, g, c1)))
  +v = M.own_values(args, o, M.covers_roots(o, g, c1))
  record_same(c, m, args, G.roots(k), h, G.nodes(k), P.run(f, P.body(p, c), p, args, h, P.Tape{xs}),
    P.run(f, P.body(p, c), p, G.roots(k), G.nodes(k), P.Tape{xs}), e, v,
    W.moved(f, P.body(p, c), p, m, args, G.roots(k), h, G.nodes(k), P.Tape{xs}, e, v))

def taped_all(+f: Nat, +code: P.Code, +p: P.Program(), +args: P.Vals(), +h: P.Heap(), +s: P.Source, +l: L.Is(T.live(s)))
  -> {P.run(f, code, p, args, h, P.Tape{P.crossings(P.run(f, code, p, args, h, s))})
      == T.retape(P.run(f, code, p, args, h, s), Nil{}) : P.Res}:
  %L.join_nil(P.Crossing, P.crossings(P.run(f, code, p, args, h, s)))
    : {P.run(f, code, p, args, h, P.Tape{_}) == T.retape(P.run(f, code, p, args, h, s), Nil{}) : P.Res}
  T.taped(f, code, p, args, h, s, Nil{}, l)

def replay_true.parts(+f: Nat, +p: P.Program(), +c: Nat, +args: P.Vals(), +h: P.Heap(), +r: P.Res, +e: P.Ending, +a: G.Graph,
    +w: L.Is(G.well_formed(G.Graph{h, args})), +n: L.Is(P.lossless_graph(P.capture(h, args))),
    +t: {P.run(f, P.body(p, c), p, args, h, P.Tape{P.crossings(r)}) == T.retape(r, Nil{}) : P.Res})
  -> {P.replay(f, p, P.Record{c, P.capture(h, args), P.crossings(r), e, a}) == P.record(c, args, h, r) : P.Record}:
  %Equal.sym(G.Graph, P.capture(h, args), G.canonical(G.Graph{h, args}), capture_true(h, args, n))
    : {P.replay(f, p, P.Record{c, _, P.crossings(r), e, a}) == P.record(c, args, h, r) : P.Record}
  %replay_moved(f, p, c, args, h, P.crossings(r), w) : {_ == P.record(c, args, h, r) : P.Record}
  %Equal.sym(P.Res, P.run(f, P.body(p, c), p, args, h, P.Tape{P.crossings(r)}), T.retape(r, Nil{}), t)
    : {P.record(c, args, h, _) == P.record(c, args, h, r) : P.Record}
  record_retape(c, args, h, r, Nil{})

# Replaying the record of a real call gives the same record.
def replay_true(+f: Nat, +p: P.Program(), +c: Nat, +args: P.Vals(), +h: P.Heap(), +s: P.Source, +l: L.Is(T.live(s)),
    +w: L.Is(G.well_formed(G.Graph{h, args})), +n: L.Is(P.lossless_graph(P.capture(h, args))))
  -> {P.replay(f, p, P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s)))
      == P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s)) : P.Record}:
  +r = P.run(f, P.body(p, c), p, args, h, s)
  %Equal.sym(P.Record, P.record(c, args, h, r),
      P.Record{c, P.capture(h, args), P.crossings(r), P.ending(S.out(r), S.heap(r)), P.capture(S.heap(r), args)},
      record_parts(c, args, h, r))
    : {P.replay(f, p, _) == P.record(c, args, h, r) : P.Record}
  replay_true.parts(f, p, c, args, h, r, P.ending(S.out(r), S.heap(r)), P.capture(S.heap(r), args), w, n,
    taped_all(f, P.body(p, c), p, args, h, s, l))

# With any amount of extra fuel
# -----------------------------

def longer_by(d: Nat, +f: Nat, +code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source,
    +e: L.Is(T.ended(P.run(f, code, p, env, h, s))))
  -> {P.run(Nat.add(d, f), code, p, env, h, s) == P.run(f, code, p, env, h, s) : P.Res}:
  match d:
    case 0n:
      {==}
    case 1n+c:
      +b = c
      +i = longer_by(b, f, code, p, env, h, s, e)
      Equal.trans(P.Res, P.run(1n+Nat.add(b, f), code, p, env, h, s), P.run(Nat.add(b, f), code, p, env, h, s),
        P.run(f, code, p, env, h, s),
        T.longer(Nat.add(b, f), code, p, env, h, s,
          (%Equal.sym(P.Res, P.run(Nat.add(b, f), code, p, env, h, s), P.run(f, code, p, env, h, s), i) : L.Is(T.ended(_))
          e)),
        i)

def unfinished_incomplete(a: Bool, -b: Bool, -P: Type, e: L.Is(G.both(a, G.both(False{}, b)))) -> P:
  match a:
    case False{}:
      L.clash(P, e)
    case True{}:
      L.clash(P, e)

def record_ended(-c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, e: L.Is(P.complete(P.record(c, args, h, r)))) -> L.Is(T.ended(r)):
  match r:
    case P.Res{P.Returned{v}, h2, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h2, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, +h2, s, xs}:
      unfinished_incomplete(P.lossless_graph(P.capture(h, args)), P.lossless_graph(P.capture(h2, args)), L.Is(False{}), e)
    case P.Res{P.Strayed{}, h2, s, xs}:
      {==}

def record_lossless(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, e: L.Is(P.complete(P.record(c, args, h, r))))
  -> L.Is(P.lossless_graph(P.capture(h, args))):
  match r:
    case P.Res{+o, +h2, s, xs}:
      L.both_l(P.lossless_graph(P.capture(h, args)),
        G.both(P.lossless_end(P.ending(o, h2)), P.lossless_graph(P.capture(h2, args))), e)

def record_after(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, e: L.Is(P.complete(P.record(c, args, h, r))))
  -> L.Is(P.lossless_graph(P.capture(S.heap(r), args))):
  match r:
    case P.Res{+o, +h2, s, xs}:
      L.both_r(P.lossless_end(P.ending(o, h2)), P.lossless_graph(P.capture(h2, args)),
        L.both_r(P.lossless_graph(P.capture(h, args)),
          G.both(P.lossless_end(P.ending(o, h2)), P.lossless_graph(P.capture(h2, args))), e))

def record_end(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, e: L.Is(P.complete(P.record(c, args, h, r))))
  -> L.Is(P.lossless_end(P.ending(S.out(r), S.heap(r)))):
  match r:
    case P.Res{+o, +h2, s, xs}:
      L.both_l(P.lossless_end(P.ending(o, h2)), P.lossless_graph(P.capture(h2, args)),
        L.both_r(P.lossless_graph(P.capture(h, args)),
          G.both(P.lossless_end(P.ending(o, h2)), P.lossless_graph(P.capture(h2, args))), e))

def replay_longer(+d: Nat, +f: Nat, +p: P.Program(), +c: Nat, +args: P.Vals(), +h: P.Heap(), +s: P.Source, +l: L.Is(T.live(s)),
    +w: L.Is(G.well_formed(G.Graph{h, args})),
    +e: L.Is(P.complete(P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s)))))
  -> {P.replay(Nat.add(d, f), p, P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s)))
      == P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s)) : P.Record}:
  +r = P.run(f, P.body(p, c), p, args, h, s)
  %longer_by(d, f, P.body(p, c), p, args, h, s, record_ended(c, args, h, r, e))
    : {P.replay(Nat.add(d, f), p, P.record(c, args, h, _)) == P.record(c, args, h, _) : P.Record}
  replay_true(Nat.add(d, f), p, c, args, h, s, l, w, record_lossless(c, args, h, r, e))

# The equality test on records
# ----------------------------

def numbers_refl(xs: L.Nats()) -> L.Is(P.same_numbers(xs, xs)):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.eq(x, x), P.same_numbers(t, t), L.eq_refl(x), numbers_refl(t))

def reply_refl(r: P.Reply) -> L.Is(P.same_reply(r, r)):
  match r:
    case P.Reply{+ok, +c, +d}:
      L.both_i(G.iff(ok, ok), G.both(G.eq(c, c), P.same_numbers(d, d)), L.iff_refl(ok),
        L.both_i(G.eq(c, c), P.same_numbers(d, d), L.eq_refl(c), numbers_refl(d)))

def crossings_refl(xs: R.Xs()) -> L.Is(P.same_crossings(xs, xs)):
  match xs:
    case Nil{}:
      {==}
    case Con{P.Crossing{+o, +g, +r}, +t}:
      L.both_i(G.eq(o, o), G.both(P.same_graph(g, g), G.both(P.same_reply(r, r), P.same_crossings(t, t))), L.eq_refl(o),
        L.both_i(P.same_graph(g, g), G.both(P.same_reply(r, r), P.same_crossings(t, t)), T.graph_refl(g),
          L.both_i(P.same_reply(r, r), P.same_crossings(t, t), reply_refl(r), crossings_refl(t))))

def end_refl(e: P.Ending) -> L.Is(P.same_end(e, e)):
  match e:
    case P.Gave{g}:
      T.graph_refl(g)
    case P.Raised{g}:
      T.graph_refl(g)
    case P.CutShort{}:
      {==}
    case P.WentAstray{}:
      {==}

def record_refl(k: P.Record) -> L.Is(P.same_record(k, k)):
  match k:
    case P.Record{+m, +b, +xs, +e, +a}:
      L.both_i(G.eq(m, m), G.both(P.same_graph(b, b), G.both(P.same_crossings(xs, xs), G.both(P.same_end(e, e), P.same_graph(a, a)))),
        L.eq_refl(m),
        L.both_i(P.same_graph(b, b), G.both(P.same_crossings(xs, xs), G.both(P.same_end(e, e), P.same_graph(a, a))), T.graph_refl(b),
          L.both_i(P.same_crossings(xs, xs), G.both(P.same_end(e, e), P.same_graph(a, a)), crossings_refl(xs),
            L.both_i(P.same_end(e, e), P.same_graph(a, a), end_refl(e), T.graph_refl(a)))))

def complete_not_cut(k: P.Record, e: L.Is(P.complete(k))) -> L.Not(P.cut_short(k)):
  match k:
    case P.Record{m, b, xs, P.CutShort{}, a}:
      unfinished_incomplete(P.lossless_graph(b), P.lossless_graph(a), L.Not(True{}), e)
    case P.Record{m, b, xs, P.Gave{g}, a}:
      {==}
    case P.Record{m, b, xs, P.Raised{g}, a}:
      {==}
    case P.Record{m, b, xs, P.WentAstray{}, a}:
      {==}

# A complete record that replays to itself gets the verdict Reproduced.
def verdict_yes(+fuel: Nat, +p: P.Program(), +k: P.Record, +e: L.Is(P.complete(k)), +q: {P.replay(fuel, p, k) == k : P.Record})
  -> {P.verdict(fuel, p, k) == P.Reproduced{} : P.Verdict}:
  %Equal.sym(Bool, P.complete(k), True{}, e)
    : {P.judge(_, P.cut_short(P.replay(fuel, p, k)), P.same_record(P.replay(fuel, p, k), k)) == P.Reproduced{} : P.Verdict}
  %Equal.sym(P.Record, P.replay(fuel, p, k), k, q)
    : {P.judge(True{}, P.cut_short(_), P.same_record(_, k)) == P.Reproduced{} : P.Verdict}
  %Equal.sym(Bool, P.cut_short(k), False{}, complete_not_cut(k, e))
    : {P.judge(True{}, _, P.same_record(k, k)) == P.Reproduced{} : P.Verdict}
  %Equal.sym(Bool, P.same_record(k, k), True{}, record_refl(k))
    : {P.judge(True{}, False{}, _) == P.Reproduced{} : P.Verdict}
  {==}

# Every record of a run
# ---------------------

def saved_ok.at(b: Bool, +fuel: Nat, +p: P.Program(), +k: P.Record, +h: {P.complete(k) == b : Bool},
    f: @e: L.Is(P.complete(k)) -> {P.replay(fuel, p, k) == k : P.Record})
  -> L.Is(G.either(Bool.not(b), P.reproduced(P.verdict(fuel, p, k)))):
  match b:
    case False{}:
      {==}
    case True{}:
      %Equal.sym(P.Verdict, P.verdict(fuel, p, k), P.Reproduced{}, verdict_yes(fuel, p, k, h, f(h)))
        : L.Is(P.reproduced(_))
      {==}

def truths_ok(+fuel: Nat, +p: P.Program(), ts: R.Truths()) -> Bool:
  match ts:
    case Nil{}:
      True{}
    case Con{P.Truth{m, +args, h, r}, t}:
      G.both(P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)}), truths_ok(fuel, p, t))

def ok_join(ts: R.Truths(), +us: R.Truths(), +fuel: Nat, +p: P.Program(), +a: L.Is(truths_ok(fuel, p, ts)),
    +b: L.Is(truths_ok(fuel, p, us))) -> L.Is(truths_ok(fuel, p, G.join(P.Truth, ts, us))):
  match ts:
    case Nil{}:
      b
    case Con{P.Truth{+m, +args, +h, +r}, +t}:
      +x = P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)})
      L.both_i(x, truths_ok(fuel, p, G.join(P.Truth, t, us)), L.both_l(x, truths_ok(fuel, p, t), a),
        ok_join(t, us, fuel, p, L.both_r(x, truths_ok(fuel, p, t), a), b))

def OkNext(+fuel: Nat, +p: P.Program(), +env: P.Vals(), c: R.NextCalls()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @w: L.Is(G.well_formed(G.Graph{h, v <> env})) -> @l: L.Is(T.live(s))
    -> L.Is(truths_ok(fuel, p, c(v, h, s)))

def ok_next(r: P.Res, +fuel: Nat, +p: P.Program(), +env: P.Vals(), +n: Nat, -c: R.NextCalls(), +e: L.Is(G.bounded(env, n)),
    s: S.SaneRes(n, r), l: L.Is(T.live(T.source(r))), k: OkNext(fuel, p, env, c)) -> L.Is(truths_ok(fuel, p, P.next_calls(r, c))):
  match r s:
    case P.Res{P.Returned{+v}, +h, +q, xs} S.Sane{+a, +b, +d}:
      k(v, h, q, S.second_wf(n, env, v, h, a, b, d, e), l)
    case P.Res{P.Threw{v}, h, q, xs} s:
      {==}
    case P.Res{P.Unfinished{}, h, q, xs} s:
      {==}
    case P.Res{P.Strayed{}, h, q, xs} s:
      {==}

def ok_rescue(r: P.Res, +fuel: Nat, +p: P.Program(), +env: P.Vals(), +n: Nat, -c: R.NextCalls(), +e: L.Is(G.bounded(env, n)),
    s: S.SaneRes(n, r), l: L.Is(T.live(T.source(r))), k: OkNext(fuel, p, env, c)) -> L.Is(truths_ok(fuel, p, P.rescue_calls(r, c))):
  match r s:
    case P.Res{P.Returned{v}, h, q, xs} s:
      {==}
    case P.Res{P.Threw{+v}, +h, +q, xs} S.Sane{+a, +b, +d}:
      k(v, h, q, S.second_wf(n, env, v, h, a, b, d, e), l)
    case P.Res{P.Unfinished{}, h, q, xs} s:
      {==}
    case P.Res{P.Strayed{}, h, q, xs} s:
      {==}

def one_ok(+fuel: Nat, +d: Nat, +f: Nat, +q: {fuel == Nat.add(d, f) : Nat}, +p: P.Program(), +c: Nat, +args: P.Vals(), +h: P.Heap(),
    +s: P.Source, +l: L.Is(T.live(s)), +w: L.Is(G.well_formed(G.Graph{h, args})))
  -> L.Is(truths_ok(fuel, p, [P.Truth{c, args, h, P.run(f, P.body(p, c), p, args, h, s)}])):
  +k = P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s))
  L.both_i(P.entry_reproduces(fuel, p, P.Saved{k}), True{},
    saved_ok.at(P.complete(k), fuel, p, k, {==},
      +e => (%Equal.sym(Nat, fuel, Nat.add(d, f), q) : {P.replay(_, p, k) == k : P.Record}
      replay_longer(d, f, p, c, args, h, s, l, w, e))),
    {==})

def less_fuel(+fuel: Nat, +d: Nat, +g: Nat, q: {fuel == Nat.add(d, 1n+g) : Nat}) -> {fuel == Nat.add(1n+d, g) : Nat}:
  Equal.trans(Nat, fuel, Nat.add(d, 1n+g), 1n+Nat.add(d, g), q, L.add_succ(d, g))

def calls_ok(f: Nat, code: P.Code, +fuel: Nat, +d: Nat, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source,
    +q: {fuel == Nat.add(d, f) : Nat}, +l: L.Is(T.live(s)), +w: L.Is(G.well_formed(G.Graph{h, env})))
  -> L.Is(truths_ok(fuel, p, P.calls(f, code, p, env, h, s))):
  match f code:
    case 0n code:
      {==}
    case 1n+g P.Do{x}:
      {==}
    case 1n+g P.Let{+a, +b}:
      +g1 = g
      +q1 = less_fuel(fuel, d, g1, q)
      ok_join(P.calls(g1, a, p, env, h, s),
        P.next_calls(P.run(g1, a, p, env, h, s), v => +h2 => +s2 => P.calls(g1, b, p, v <> env, h2, s2)), fuel, p,
        calls_ok(g1, a, fuel, 1n+d, p, env, h, s, q1, l, w),
        ok_next(P.run(g1, a, p, env, h, s), fuel, p, env, G.size(G.Node, h),
          v => +h2 => +s2 => P.calls(g1, b, p, v <> env, h2, s2), S.wf_env(env, h, w), S.sane(g1, a, p, env, h, s, w),
          T.run_live(g1, a, p, env, h, s, l),
          +v => +h2 => +s2 => w2 => l2 => calls_ok(g1, b, fuel, 1n+d, p, v <> env, h2, s2, q1, l2, w2)))
    case 1n+g P.If{+x, +a, +b}:
      +g1 = g
      calls_ok(g1, P.branch(P.truthy(G.pick(env, x)), a, b), fuel, 1n+d, p, env, h, s, less_fuel(fuel, d, g1, q), l, w)
    case 1n+g P.Call{+m, +xs}:
      +g1 = g
      +args = P.locals(xs, env)
      +q1 = less_fuel(fuel, d, g1, q)
      +w1 = S.call_wf(xs, env, h, w)
      ok_join(P.calls(g1, P.body(p, m), p, args, h, s), [P.Truth{m, args, h, P.run(g1, P.body(p, m), p, args, h, s)}], fuel, p,
        calls_ok(g1, P.body(p, m), fuel, 1n+d, p, args, h, s, q1, l, w1),
        one_ok(fuel, 1n+d, g1, q1, p, m, args, h, s, l, w1))
    case 1n+g P.Ask{o, x}:
      {==}
    case 1n+g P.Try{+a, +b}:
      +g1 = g
      +q1 = less_fuel(fuel, d, g1, q)
      ok_join(P.calls(g1, a, p, env, h, s),
        P.rescue_calls(P.run(g1, a, p, env, h, s), v => +h2 => +s2 => P.calls(g1, b, p, v <> env, h2, s2)), fuel, p,
        calls_ok(g1, a, fuel, 1n+d, p, env, h, s, q1, l, w),
        ok_rescue(P.run(g1, a, p, env, h, s), fuel, p, env, G.size(G.Node, h),
          v => +h2 => +s2 => P.calls(g1, b, p, v <> env, h2, s2), S.wf_env(env, h, w), S.sane(g1, a, p, env, h, s, w),
          T.run_live(g1, a, p, env, h, s, l),
          +v => +h2 => +s2 => w2 => l2 => calls_ok(g1, b, fuel, 1n+d, p, v <> env, h2, s2, q1, l2, w2)))

def keep_ok(b: Bool, +fuel: Nat, +p: P.Program(), +m: Nat, +args: P.Vals(), +h: P.Heap(), +r: P.Res, +t: R.Truths(),
    +a: L.Is(P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)})), +e: L.Is(truths_ok(fuel, p, t)))
  -> L.Is(truths_ok(fuel, p, P.keep(b, P.Truth{m, args, h, r}, t))):
  match b:
    case False{}:
      e
    case True{}:
      L.both_i(P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)}), truths_ok(fuel, p, t), a, e)

def probed_ok(+probes: L.Nats(), ts: R.Truths(), +fuel: Nat, +p: P.Program(), +e: L.Is(truths_ok(fuel, p, ts)))
  -> L.Is(truths_ok(fuel, p, P.probed(probes, ts))):
  match ts:
    case Nil{}:
      {==}
    case Con{P.Truth{+m, +args, +h, +r}, +t}:
      +x = P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)})
      keep_ok(G.has(probes, m), fuel, p, m, args, h, r, P.probed(probes, t), L.both_l(x, truths_ok(fuel, p, t), e),
        probed_ok(probes, t, fuel, p, L.both_r(x, truths_ok(fuel, p, t), e)))

def log_ok(es: R.Entries(), ts: R.Truths(), +fuel: Nat, +p: P.Program(), a: P.Honest(es, ts), +e: L.Is(truths_ok(fuel, p, ts)))
  -> L.Is(P.all_reproduce(fuel, p, es)):
  match es ts a:
    case Nil{} Nil{} a:
      {==}
    case Nil{} Con{t, tt} a:
      {==}
    case Con{x, et} Nil{} a:
      Empty.absurd(L.Is(P.all_reproduce(fuel, p, x <> et)), a)
    case Con{P.Saved{+k}, +et} Con{P.Truth{+m, +args, +h, +r}, +tt} Tuple{+x, +y}:
      +z = P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)})
      %Equal.sym(P.Record, k, P.record(m, args, h, r), x)
        : L.Is(G.both(P.entry_reproduces(fuel, p, P.Saved{_}), P.all_reproduce(fuel, p, et)))
      L.both_i(z, P.all_reproduce(fuel, p, et), L.both_l(z, truths_ok(fuel, p, tt), e),
        log_ok(et, tt, fuel, p, y, L.both_r(z, truths_ok(fuel, p, tt), e)))
    case Con{P.Dropped{n}, +et} Con{P.Truth{+m, +args, +h, +r}, +tt} Tuple{x, +y}:
      +z = P.entry_reproduces(fuel, p, P.Saved{P.record(m, args, h, r)})
      log_ok(et, tt, fuel, p, y, L.both_r(z, truths_ok(fuel, p, tt), e))

# What the verdict Reproduced means
# ---------------------------------

def judged(a: Bool, b: Bool, c: Bool, e: L.Is(P.reproduced(P.judge(a, b, c)))) -> L.Is(G.both(a, c)):
  match a b c:
    case False{} b c:
      e
    case True{} True{} c:
      L.clash(L.Is(c), e)
    case True{} False{} False{}:
      e
    case True{} False{} True{}:
      {==}

def plain_sound(v: G.Value, w: G.Value, e: L.Is(G.identical(v, w))) -> {v == w : G.Value}:
  match v w:
    case G.Null{} G.Null{}:
      {==}
    case G.Null{} G.Prim{d}:
      L.clash({G.Null{} == G.Prim{d} : G.Value}, e)
    case G.Null{} G.Ref{j}:
      L.clash({G.Null{} == G.Ref{j} : G.Value}, e)
    case G.Prim{c} G.Null{}:
      L.clash({G.Prim{c} == G.Null{} : G.Value}, e)
    case G.Prim{+c} G.Prim{+d}:
      Equal.cong(Nat, G.Value, x => G.Prim{x}, c, d, L.eq_sound(c, d, e))
    case G.Prim{c} G.Ref{j}:
      L.clash({G.Prim{c} == G.Ref{j} : G.Value}, e)
    case G.Ref{i} G.Null{}:
      L.clash({G.Ref{i} == G.Null{} : G.Value}, e)
    case G.Ref{i} G.Prim{d}:
      L.clash({G.Ref{i} == G.Prim{d} : G.Value}, e)
    case G.Ref{+i} G.Ref{+j}:
      Equal.cong(Nat, G.Value, x => G.Ref{x}, i, j, L.eq_sound(i, j, e))

def plains_sound(vs: P.Vals(), ws: P.Vals(), +e: L.Is(P.same_plains(vs, ws))) -> {vs == ws : P.Vals()}:
  match vs ws:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{w, wt}:
      L.clash({Nil{} == w <> wt : P.Vals()}, e)
    case Con{v, vt} Nil{}:
      L.clash({v <> vt == Nil{} : P.Vals()}, e)
    case Con{+v, +vt} Con{+w, +wt}:
      L.cons2(G.Value, v, w, vt, wt, plain_sound(v, w, L.both_l(G.identical(v, w), P.same_plains(vt, wt), e)),
        plains_sound(vt, wt, L.both_r(G.identical(v, w), P.same_plains(vt, wt), e)))

def heap_sound(ns: P.Heap(), os: P.Heap(), +e: L.Is(P.same_heap(ns, os))) -> {ns == os : P.Heap()}:
  match ns os:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{o, ot}:
      L.clash({Nil{} == o <> ot : P.Heap()}, e)
    case Con{G.Node{k, vs}, nt} Nil{}:
      L.clash({G.Node{k, vs} <> nt == Nil{} : P.Heap()}, e)
    case Con{G.Node{+k, +vs}, +nt} Con{G.Node{+l, +ws}, +ot}:
      +r = L.both_r(G.eq(k, l), G.both(P.same_plains(vs, ws), P.same_heap(nt, ot)), e)
      %L.eq_sound(k, l, L.both_l(G.eq(k, l), G.both(P.same_plains(vs, ws), P.same_heap(nt, ot)), e))
        : {G.Node{k, vs} <> nt == G.Node{_, ws} <> ot : P.Heap()}
      %plains_sound(vs, ws, L.both_l(P.same_plains(vs, ws), P.same_heap(nt, ot), r))
        : {G.Node{k, vs} <> nt == G.Node{k, _} <> ot : P.Heap()}
      L.cons(G.Node, G.Node{k, vs}, nt, ot, heap_sound(nt, ot, L.both_r(P.same_plains(vs, ws), P.same_heap(nt, ot), r)))

def graph_sound(g: G.Graph, h: G.Graph, +e: L.Is(P.same_graph(g, h))) -> {g == h : G.Graph}:
  match g h:
    case G.Graph{+ns, +rs} G.Graph{+os, +ss}:
      %heap_sound(ns, os, L.both_l(P.same_heap(ns, os), P.same_plains(rs, ss), e))
        : {G.Graph{ns, rs} == G.Graph{_, ss} : G.Graph}
      Equal.cong(P.Vals(), G.Graph, x => G.Graph{ns, x}, rs, ss,
        plains_sound(rs, ss, L.both_r(P.same_heap(ns, os), P.same_plains(rs, ss), e)))

# Equal snapshots, one of them without losses, come from states of one shape.
def shapes(+h: P.Heap(), +vs: P.Vals(), +k: P.Heap(), +ws: P.Vals(), +wh: L.Is(G.well_formed(G.Graph{h, vs})),
    +wk: L.Is(G.well_formed(G.Graph{k, ws})), +n: L.Is(P.lossless_graph(P.capture(h, vs))),
    +e: L.Is(P.same_graph(P.capture(k, ws), P.capture(h, vs)))) -> P.SameShape(G.Graph{h, vs}, G.Graph{k, ws}):
  +q = graph_sound(P.capture(k, ws), P.capture(h, vs), e)
  +n2 = {(%Equal.sym(G.Graph, P.capture(k, ws), P.capture(h, vs), q) : L.Is(P.lossless_graph(_)); n)
    : L.Is(P.lossless_graph(P.capture(k, ws)))}
  H.same_shape(G.Graph{h, vs}, G.Graph{k, ws}, wh, wk,
    (%capture_true(h, vs, n) : {_ == G.canonical(G.Graph{k, ws}) : G.Graph}
    %capture_true(k, ws, n2) : {P.capture(h, vs) == _ : G.Graph}
    Equal.sym(G.Graph, P.capture(k, ws), P.capture(h, vs), q)))

type Same<-r: P.Res, -args: List<&2, G.Value>, -q: P.Res, -brgs: List<&2, G.Value>> is Data:
  Same{after: P.SameShape(G.Graph{P.heap_after(r), args}, G.Graph{P.heap_after(q), brgs}), outcome: P.SameOutcome(r, q)}

def alone_wf(+v: G.Value, +h: P.Heap(), a: L.Is(G.bounded([v], G.size(G.Node, h))),
    b: L.Is(G.bounded_nodes(h, G.size(G.Node, h)))) -> L.Is(G.well_formed(G.Graph{h, [v]})):
  S.wf_i([v], h, a, b)

def outcomes(o: P.Out, u: P.Out, +h: P.Heap(), +k: P.Heap(), -s: P.Source, -t: P.Source, -xs: R.Xs(), -ys: R.Xs(),
    +a: L.Is(S.out_bounded(o, G.size(G.Node, h))), +b: L.Is(G.bounded_nodes(h, G.size(G.Node, h))),
    +c: L.Is(S.out_bounded(u, G.size(G.Node, k))), +d: L.Is(G.bounded_nodes(k, G.size(G.Node, k))),
    +n: L.Is(P.lossless_end(P.ending(o, h))), +e: L.Is(P.same_end(P.ending(u, k), P.ending(o, h))))
  -> P.SameOutcome(P.Res{o, h, s, xs}, P.Res{u, k, t, ys}):
  match o u:
    case P.Returned{+v} P.Returned{+w}:
      shapes(h, [v], k, [w], alone_wf(v, h, a, b), alone_wf(w, k, c, d), n, e)
    case P.Threw{+v} P.Threw{+w}:
      shapes(h, [v], k, [w], alone_wf(v, h, a, b), alone_wf(w, k, c, d), n, e)
    case P.Unfinished{} u:
      L.clash(P.SameOutcome(P.Res{P.Unfinished{}, h, s, xs}, P.Res{u, k, t, ys}), n)
    case P.Strayed{} u:
      L.clash(P.SameOutcome(P.Res{P.Strayed{}, h, s, xs}, P.Res{u, k, t, ys}), n)
    case P.Returned{v} P.Threw{w}:
      L.clash(P.SameOutcome(P.Res{P.Returned{v}, h, s, xs}, P.Res{P.Threw{w}, k, t, ys}), e)
    case P.Returned{v} P.Unfinished{}:
      L.clash(P.SameOutcome(P.Res{P.Returned{v}, h, s, xs}, P.Res{P.Unfinished{}, k, t, ys}), e)
    case P.Returned{v} P.Strayed{}:
      L.clash(P.SameOutcome(P.Res{P.Returned{v}, h, s, xs}, P.Res{P.Strayed{}, k, t, ys}), e)
    case P.Threw{v} P.Returned{w}:
      L.clash(P.SameOutcome(P.Res{P.Threw{v}, h, s, xs}, P.Res{P.Returned{w}, k, t, ys}), e)
    case P.Threw{v} P.Unfinished{}:
      L.clash(P.SameOutcome(P.Res{P.Threw{v}, h, s, xs}, P.Res{P.Unfinished{}, k, t, ys}), e)
    case P.Threw{v} P.Strayed{}:
      L.clash(P.SameOutcome(P.Res{P.Threw{v}, h, s, xs}, P.Res{P.Strayed{}, k, t, ys}), e)

def same_runs(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, +brgs: P.Vals(), +k: P.Heap(), q: P.Res,
    +wa: L.Is(G.bounded(args, G.size(G.Node, h))), +wb: L.Is(G.bounded(brgs, G.size(G.Node, k))),
    sr: S.SaneRes(G.size(G.Node, h), r), sq: S.SaneRes(G.size(G.Node, k), q),
    +na: L.Is(P.lossless_graph(P.capture(S.heap(r), args))), +ne: L.Is(P.lossless_end(P.ending(S.out(r), S.heap(r)))),
    +e: L.Is(P.same_record(P.record(c, brgs, k, q), P.record(c, args, h, r)))) -> Same<r, args, q, brgs>:
  match r q sr sq:
    case P.Res{+o, +h2, +s, +xs} P.Res{+u, +k2, +t, +ys} S.Sane{+m1, +v1, +b1} S.Sane{+m2, +v2, +b2}:
      +ends = P.same_end(P.ending(u, k2), P.ending(o, h2))
      +afters = P.same_graph(P.capture(k2, brgs), P.capture(h2, args))
      +e1 = L.both_r(P.same_crossings(ys, xs), G.both(ends, afters),
        L.both_r(P.same_graph(P.capture(k, brgs), P.capture(h, args)), G.both(P.same_crossings(ys, xs), G.both(ends, afters)),
          L.both_r(G.eq(c, c), G.both(P.same_graph(P.capture(k, brgs), P.capture(h, args)),
            G.both(P.same_crossings(ys, xs), G.both(ends, afters))), e)))
      Same{
        shapes(h2, args, k2, brgs,
          S.wf_i(args, h2, S.bounded_more(args, G.size(G.Node, h), G.size(G.Node, h2), wa, m1), b1),
          S.wf_i(brgs, k2, S.bounded_more(brgs, G.size(G.Node, k), G.size(G.Node, k2), wb, m2), b2),
          na, L.both_r(ends, afters, e1)),
        outcomes(o, u, h2, k2, s, t, xs, ys, v1, b1, v2, b2, ne, L.both_l(ends, afters, e1))}

def start_true(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, e: L.Is(P.complete(P.record(c, args, h, r))))
  -> {P.start(P.record(c, args, h, r)) == G.canonical(G.Graph{h, args}) : G.Graph}:
  match r:
    case P.Res{+o, +h2, s, xs}:
      capture_true(h, args, L.both_l(P.lossless_graph(P.capture(h, args)),
        G.both(P.lossless_end(P.ending(o, h2)), P.lossless_graph(P.capture(h2, args))), e))

def replay_parts(k: P.Record, +f: Nat, +p: P.Program(), +c: Nat, e: {P.method_of(k) == c : Nat})
  -> {P.replay(f, p, k) == P.record(c, G.roots(P.start(k)), G.nodes(P.start(k)), P.rerun(f, p, k)) : P.Record}:
  match k:
    case P.Record{+m, +b, +xs, +n, +a}:
      %e : {P.replay(f, p, P.Record{m, b, xs, n, a})
        == P.record(_, G.roots(b), G.nodes(b), P.rerun(f, p, P.Record{m, b, xs, n, a})) : P.Record}
      {==}

def record_method(+c: Nat, -args: P.Vals(), -h: P.Heap(), r: P.Res) -> {P.method_of(P.record(c, args, h, r)) == c : Nat}:
  match r:
    case P.Res{o, h2, s, xs}:
      {==}

def rerun_sane(k: P.Record, +f: Nat, +p: P.Program(), +w: L.Is(G.well_formed(P.start(k))))
  -> S.SaneRes(G.size(G.Node, G.nodes(P.start(k))), P.rerun(f, p, k)):
  match k:
    case P.Record{+m, G.Graph{+ns, +rs}, +xs, e, a}:
      S.sane(f, P.body(p, m), p, rs, ns, P.Tape{xs}, w)

def start_roots(g: G.Graph, w: L.Is(G.well_formed(g))) -> L.Is(G.bounded(G.roots(g), G.size(G.Node, G.nodes(g)))):
  match g:
    case G.Graph{+ns, +rs}:
      S.wf_env(rs, ns, w)

def reproduced_true(+g: Nat, +f: Nat, +p: P.Program(), +c: Nat, +args: P.Vals(), +h: P.Heap(), +s: P.Source,
    +w: L.Is(G.well_formed(G.Graph{h, args})),
    +e: L.Is(P.reproduced(P.verdict(g, p, P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s))))))
  -> Same<P.run(f, P.body(p, c), p, args, h, s), args,
      P.rerun(g, p, P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s))),
      G.roots(P.start(P.record(c, args, h, P.run(f, P.body(p, c), p, args, h, s))))>:
  +r = P.run(f, P.body(p, c), p, args, h, s)
  +k = P.record(c, args, h, r)
  +j = judged(P.complete(k), P.cut_short(P.replay(g, p, k)), P.same_record(P.replay(g, p, k), k), e)
  +full = L.both_l(P.complete(k), P.same_record(P.replay(g, p, k), k), j)
  +ws = {(%Equal.sym(G.Graph, P.start(k), G.canonical(G.Graph{h, args}), start_true(c, args, h, r, full)) : L.Is(G.well_formed(_))
    H.canonical_wf(G.Graph{h, args}, w)) : L.Is(G.well_formed(P.start(k)))}
  same_runs(c, args, h, r, G.roots(P.start(k)), G.nodes(P.start(k)), P.rerun(g, p, k), S.wf_env(args, h, w),
    start_roots(P.start(k), ws), S.sane(f, P.body(p, c), p, args, h, s, w), rerun_sane(k, g, p, ws),
    record_after(c, args, h, r, full), record_end(c, args, h, r, full),
    (%replay_parts(k, g, p, c, record_method(c, args, h, r)) : L.Is(P.same_record(_, k))
    L.both_r(P.complete(k), P.same_record(P.replay(g, p, k), k), j)))
