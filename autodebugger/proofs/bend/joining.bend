import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./canonical.bend as C
import ./matching.bend as M
import ./program.bend as P
import ./recording.bend as R
import ./rerunning.bend as T
import ./staying.bend as S
import ./moving.bend as W
import ./shapes.bend as H
import ./stripping.bend as K
import ./replaying.bend as Y
import ./watching.bend as A
import ./veiling.bend as Z
import ./evidence.bend as E
import ./evidencing.bend as D

# What a replay shows, the program itself does from the full state.

# A run that the watch does not stop is the run of the program
# ------------------------------------------------------------

def strayed(o: P.Out) -> Bool:
  match o:
    case P.Returned{v}:
      False{}
    case P.Threw{v}:
      False{}
    case P.Unfinished{}:
      False{}
    case P.Strayed{}:
      True{}

def Calm(r: P.Res) -> Data:
  L.Not(strayed(S.out(r)))

def calm_prefix(-xs: R.Xs(), r: P.Res, e: Calm(P.prefix(xs, r))) -> Calm(r):
  match r:
    case P.Res{o, h, s, ys}:
      e

def calm_next(r: P.Res, -j: R.Next(), e: Calm(P.next(r, j))) -> Calm(r):
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h, s, xs}:
      {==}
    case P.Res{P.Strayed{}, h, s, xs}:
      e

def calm_rescue(r: P.Res, -j: R.Next(), e: Calm(P.rescue(r, j))) -> Calm(r):
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h, s, xs}:
      {==}
    case P.Res{P.Strayed{}, h, s, xs}:
      e

# j is what follows under watch, i what follows without.
def CalmNext(j: R.Next(), i: R.Next(), +env: P.Vals()) -> Type:
  @+v: G.Value -> @+h: P.Heap() -> @+s: P.Source -> @w: L.Is(G.well_formed(G.Graph{h, v <> env})) -> @c: Calm(j(v, h, s))
    -> {i(v, h, s) == j(v, h, s) : P.Res}

def next_calm(+n: Nat, +env: P.Vals(), r: P.Res, j: R.Next(), -i: R.Next(), +b: L.Is(G.bounded(env, n)), s: S.SaneRes(n, r),
    +c: Calm(P.next(r, j)), k: CalmNext(j, i, env)) -> {P.next(r, i) == P.next(r, j) : P.Res}:
  match r s:
    case P.Res{P.Returned{+v}, +h, +q, +xs} S.Sane{+x, +y, +z}:
      Equal.cong(P.Res, P.Res, a => P.prefix(xs, a), i(v, h, q), j(v, h, q),
        k(v, h, q, S.second_wf(n, env, v, h, x, y, z, b), calm_prefix(xs, j(v, h, q), c)))
    case P.Res{P.Threw{v}, h, q, xs} s:
      {==}
    case P.Res{P.Unfinished{}, h, q, xs} s:
      {==}
    case P.Res{P.Strayed{}, h, q, xs} s:
      {==}

def rescue_calm(+n: Nat, +env: P.Vals(), r: P.Res, j: R.Next(), -i: R.Next(), +b: L.Is(G.bounded(env, n)), s: S.SaneRes(n, r),
    +c: Calm(P.rescue(r, j)), k: CalmNext(j, i, env)) -> {P.rescue(r, i) == P.rescue(r, j) : P.Res}:
  match r s:
    case P.Res{P.Returned{v}, h, q, xs} s:
      {==}
    case P.Res{P.Threw{+v}, +h, +q, +xs} S.Sane{+x, +y, +z}:
      Equal.cong(P.Res, P.Res, a => P.prefix(xs, a), i(v, h, q), j(v, h, q),
        k(v, h, q, S.second_wf(n, env, v, h, x, y, z, b), calm_prefix(xs, j(v, h, q), c)))
    case P.Res{P.Unfinished{}, h, q, xs} s:
      {==}
    case P.Res{P.Strayed{}, h, q, xs} s:
      {==}

def step_calm(stop: Bool, -h: P.Heap(), -s: P.Source, -r: P.Res, c: Calm(A.guard(stop, h, s, r))) -> {r == A.guard(stop, h, s, r) : P.Res}:
  match stop:
    case False{}:
      {==}
    case True{}:
      L.clash2({r == P.Res{P.Strayed{}, h, s, Nil{}} : P.Res}, c)

def ask_calm(saved: Bool, +op: Nat, +v: G.Value, +h: P.Heap(), +s: P.Source, +w: L.Is(G.well_formed(G.Graph{h, [v]})),
    +q: {P.lossless_graph(P.capture(h, [v])) == saved : Bool},
    c: Calm(A.guard(Bool.not(saved), h, s, P.answered(P.ask(s, op, P.capture(h, [v])), h, v, op, P.capture(h, [v])))))
  -> {P.answered(P.ask(s, op, G.canonical(G.Graph{h, [v]})), h, v, op, G.canonical(G.Graph{h, [v]}))
      == A.guard(Bool.not(saved), h, s, P.answered(P.ask(s, op, P.capture(h, [v])), h, v, op, P.capture(h, [v]))) : P.Res}:
  match saved:
    case False{}:
      L.clash2({P.answered(P.ask(s, op, G.canonical(G.Graph{h, [v]})), h, v, op, G.canonical(G.Graph{h, [v]}))
        == P.Res{P.Strayed{}, h, s, Nil{}} : P.Res}, c)
    case True{}:
      %K.capture_true(h, [v], w, q)
        : {P.answered(P.ask(s, op, _), h, v, op, _)
            == P.answered(P.ask(s, op, P.capture(h, [v])), h, v, op, P.capture(h, [v])) : P.Res}
      {==}

def calm_run(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), +s: P.Source,
    +w: L.Is(G.well_formed(G.Graph{h, env})), +c: Calm(A.watch(fuel, code, p, env, h, s)))
  -> {P.run(fuel, code, p, env, h, s) == A.watch(fuel, code, p, env, h, s) : P.Res}:
  match fuel code:
    case 0n code:
      {==}
    case 1n+g P.Do{+d}:
      step_calm(A.touches(d, env, h), h, s, P.done(P.act(d, env, h), s), c)
    case 1n+g P.Let{+a, +b}:
      +f = g
      +r = A.watch(f, a, p, env, h, s)
      +q = {calm_run(f, a, p, env, h, s, w, calm_next(r, v => +h2 => +s2 => A.watch(f, b, p, v <> env, h2, s2), c))
        : {P.run(f, a, p, env, h, s) == r : P.Res}}
      %Equal.sym(P.Res, P.run(f, a, p, env, h, s), r, q)
        : {P.next(_, v => h2 => s2 => P.run(f, b, p, v <> env, h2, s2)) == P.next(r, v => +h2 => +s2 => A.watch(f, b, p, v <> env, h2, s2)) : P.Res}
      next_calm(G.size(G.Node, h), env, r, v => +h2 => +s2 => A.watch(f, b, p, v <> env, h2, s2), v => h2 => s2 => P.run(f, b, p, v <> env, h2, s2),
        S.wf_env(env, h, w), (%q : S.SaneRes(G.size(G.Node, h), _); S.sane(f, a, p, env, h, s, w)), c,
        +v => +h2 => +s2 => w2 => c2 => calm_run(f, b, p, v <> env, h2, s2, w2, c2))
    case 1n+g P.If{+x, +a, +b}:
      calm_run(g, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s, w, c)
    case 1n+g P.Call{+m, +xs}:
      calm_run(g, P.body(p, m), p, P.locals(xs, env), h, s, S.call_wf(xs, env, h, w), c)
    case 1n+g P.Ask{+op, +x}:
      +v = G.pick(env, x)
      ask_calm(P.lossless_graph(P.capture(h, [v])), op, v, h, s,
        S.wf_i([v], h, S.pick_bounded(env, x, G.size(G.Node, h), S.wf_env(env, h, w)), S.wf_heap(env, h, w)), {==}, c)
    case 1n+g P.Try{+a, +b}:
      +f = g
      +r = A.watch(f, a, p, env, h, s)
      +q = {calm_run(f, a, p, env, h, s, w, calm_rescue(r, v => +h2 => +s2 => A.watch(f, b, p, v <> env, h2, s2), c))
        : {P.run(f, a, p, env, h, s) == r : P.Res}}
      %Equal.sym(P.Res, P.run(f, a, p, env, h, s), r, q)
        : {P.rescue(_, v => h2 => s2 => P.run(f, b, p, v <> env, h2, s2)) == P.rescue(r, v => +h2 => +s2 => A.watch(f, b, p, v <> env, h2, s2)) : P.Res}
      rescue_calm(G.size(G.Node, h), env, r, v => +h2 => +s2 => A.watch(f, b, p, v <> env, h2, s2), v => h2 => s2 => P.run(f, b, p, v <> env, h2, s2),
        S.wf_env(env, h, w), (%q : S.SaneRes(G.size(G.Node, h), _); S.sane(f, a, p, env, h, s, w)), c,
        +v => +h2 => +s2 => w2 => c2 => calm_run(f, b, p, v <> env, h2, s2, w2, c2))

# From the recorded state to the full one
# ---------------------------------------

def links(+ng: P.Heap(), +rg: P.Vals(), +nf: P.Heap(), +rf: P.Vals()) -> List<&2, G.Link>:
  M.pairs(G.order(G.Graph{ng, rg}), G.order(G.Graph{nf, rf}))

def form_near(+ng: P.Heap(), +rg: P.Vals(), +nf: P.Heap(), +rf: P.Vals(), +wg: L.Is(G.well_formed(G.Graph{ng, rg})),
    +wf: L.Is(G.well_formed(G.Graph{nf, rf})), +same: {G.canonical(G.Graph{ng, rg}) == G.canonical(G.Graph{nf, rf}) : G.Graph})
  -> L.Is(W.near(links(ng, rg, nf, rf), ng, nf)):
  +m = links(ng, rg, nf, rf)
  +g = {G.Graph{ng, rg} : G.Graph}
  +f = {G.Graph{nf, rf} : G.Graph}
  +i = H.form_shape(g, f, wg, wf, same)
  L.both_i(G.one_to_one(m, m), G.same_nodes(m, m, ng, nf), C.iso_unique(m, g, f, i), C.iso_nodes(m, g, f, i))

def form_roots(+ng: P.Heap(), +rg: P.Vals(), +nf: P.Heap(), +rf: P.Vals(), +wg: L.Is(G.well_formed(G.Graph{ng, rg})),
    +wf: L.Is(G.well_formed(G.Graph{nf, rf})), +same: {G.canonical(G.Graph{ng, rg}) == G.canonical(G.Graph{nf, rf}) : G.Graph})
  -> L.Is(G.same_values(links(ng, rg, nf, rf), rg, rf)):
  C.iso_roots(links(ng, rg, nf, rf), G.Graph{ng, rg}, G.Graph{nf, rf}, H.form_shape(G.Graph{ng, rg}, G.Graph{nf, rf}, wg, wf, same))

def ended_calm(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, e: L.Is(E.ended(P.record(c, args, h, r)))) -> Calm(r):
  match r:
    case P.Res{P.Returned{v}, h2, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h2, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h2, s, xs}:
      {==}
    case P.Res{P.Strayed{}, h2, s, xs}:
      L.clash(L.Not(True{}), e)

def complete_ended(k: P.Record, e: L.Is(P.complete(k))) -> L.Is(E.ended(k)):
  match k:
    case P.Record{m, b, xs, P.Gave{g}, a}:
      {==}
    case P.Record{m, b, xs, P.Raised{g}, a}:
      {==}
    case P.Record{m, +b, xs, P.CutShort{}, +a}:
      Y.unfinished_incomplete(P.lossless_graph(b), P.lossless_graph(a), L.Is(False{}), e)
    case P.Record{m, +b, xs, P.WentAstray{}, +a}:
      Y.unfinished_incomplete(P.lossless_graph(b), P.lossless_graph(a), L.Is(False{}), e)

def usable_ended(gaps: Bool, +k: P.Record, e: L.Is(E.usable(gaps, k))) -> L.Is(E.ended(k)):
  match gaps:
    case False{}:
      complete_ended(k, e)
    case True{}:
      e

# Without gaps: the snapshot has all objects, so both states have the same shape.
def plain_same(+fuel: Nat, +p: P.Program(), +c: Nat, +t: P.Source, +ng: P.Heap(), +rg: P.Vals(), +nf: P.Heap(), +rf: P.Vals(),
    +wg: L.Is(G.well_formed(G.Graph{ng, rg})), +wf: L.Is(G.well_formed(G.Graph{nf, rf})),
    +same: {P.capture(nf, rf) == P.capture(ng, rg) : G.Graph},
    +u: L.Is(P.complete(P.record(c, rg, ng, P.run(fuel, P.body(p, c), p, rg, ng, t)))))
  -> {P.record(c, rg, ng, P.run(fuel, P.body(p, c), p, rg, ng, t)) == P.record(c, rf, nf, P.run(fuel, P.body(p, c), p, rf, nf, t)) : P.Record}:
  +lg = Y.record_lossless(c, rg, ng, P.run(fuel, P.body(p, c), p, rg, ng, t), u)
  +lf = {(%Equal.sym(G.Graph, P.capture(nf, rf), P.capture(ng, rg), same) : L.Is(P.lossless_graph(_)); lg) : L.Is(P.lossless_graph(P.capture(nf, rf)))}
  +q = {(%K.capture_true(ng, rg, wg, lg) : {_ == G.canonical(G.Graph{nf, rf}) : G.Graph}
    %K.capture_true(nf, rf, wf, lf) : {P.capture(ng, rg) == _ : G.Graph}
    Equal.sym(G.Graph, P.capture(nf, rf), P.capture(ng, rg), same)) : {G.canonical(G.Graph{ng, rg}) == G.canonical(G.Graph{nf, rf}) : G.Graph}}
  +m = links(ng, rg, nf, rf)
  +e = form_near(ng, rg, nf, rf, wg, wf, q)
  +v = form_roots(ng, rg, nf, rf, wg, wf, q)
  Y.record_same(False{}, c, m, rg, rf, ng, nf, P.run(fuel, P.body(p, c), p, rg, ng, t), P.run(fuel, P.body(p, c), p, rf, nf, t), e, v,
    W.moved(fuel, P.body(p, c), p, m, rg, rf, ng, nf, t, e, v))

# With gaps: the states look the same without what unsaved objects hold, and the
# watch saw that nothing of that was needed.
def watched_same(+fuel: Nat, +p: P.Program(), +c: Nat, +t: P.Source, +ng: P.Heap(), +rg: P.Vals(), +nf: P.Heap(), +rf: P.Vals(),
    +wg: L.Is(G.well_formed(G.Graph{ng, rg})), +wf: L.Is(G.well_formed(G.Graph{nf, rf})),
    +same: {P.capture(nf, rf) == P.capture(ng, rg) : G.Graph},
    +u: L.Is(E.ended(P.record(c, rg, ng, A.watch(fuel, P.body(p, c), p, rg, ng, t)))))
  -> {P.record(c, rg, ng, A.watch(fuel, P.body(p, c), p, rg, ng, t)) == P.record(c, rf, nf, P.run(fuel, P.body(p, c), p, rf, nf, t)) : P.Record}:
  +sg = P.strip(ng)
  +sf = P.strip(nf)
  +q = Equal.sym(G.Graph, P.capture(nf, rf), P.capture(ng, rg), same)
  +m = links(sg, rg, sf, rf)
  +e = form_near(sg, rg, sf, rf, K.strip_wf(ng, rg, wg), K.strip_wf(nf, rf, wf), q)
  +v = form_roots(sg, rg, sf, rf, K.strip_wf(ng, rg, wg), K.strip_wf(nf, rf, wf), q)
  +x = A.watch(fuel, P.body(p, c), p, rg, ng, t)
  +y = A.watch(fuel, P.body(p, c), p, rf, nf, t)
  +z = Y.record_same(True{}, c, m, rg, rf, ng, nf, x, y, e, v, Z.moved(fuel, P.body(p, c), p, m, rg, rf, ng, nf, t, e, v))
  %Equal.sym(P.Res, P.run(fuel, P.body(p, c), p, rf, nf, t), y,
      calm_run(fuel, P.body(p, c), p, rf, nf, t, wf, ended_calm(c, rf, nf, y, (%z : L.Is(E.ended(_)); u))))
    : {P.record(c, rg, ng, x) == P.record(c, rf, nf, _) : P.Record}
  z

def same_again(gaps: Bool, +fuel: Nat, +p: P.Program(), +k: P.Record, g: G.Graph, f: G.Graph, +wg: L.Is(G.well_formed(g)),
    fits: E.Completes(f, g), +u: L.Is(E.usable(gaps, E.again(gaps, fuel, p, k, g))))
  -> {E.again(gaps, fuel, p, k, g) == E.again(False{}, fuel, p, k, f) : P.Record}:
  match gaps g f fits:
    case False{} G.Graph{+ng, +rg} G.Graph{+nf, +rf} Tuple{+wf, +same}:
      plain_same(fuel, p, P.method_of(k), P.Tape{E.crossings(E.behaviour(k))}, ng, rg, nf, rf, wg, wf, same, u)
    case True{} G.Graph{+ng, +rg} G.Graph{+nf, +rf} Tuple{+wf, +same}:
      watched_same(fuel, p, P.method_of(k), P.Tape{E.crossings(E.behaviour(k))}, ng, rg, nf, rf, wg, wf, same, u)

def shows_ok(+gaps: Bool, +fuel: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph, -b: E.Behaviour,
    e: {E.shows(gaps, fuel, p, k, g) == Some{b} : D.Seen()})
  -> L.Is(G.both(G.well_formed(g), G.both(E.usable(gaps, E.again(gaps, fuel, p, k, g)), E.same_questions(E.again(gaps, fuel, p, k, g), k)))):
  D.concluded(G.both(G.well_formed(g), G.both(E.usable(gaps, E.again(gaps, fuel, p, k, g)), E.same_questions(E.again(gaps, fuel, p, k, g), k))),
    E.again(gaps, fuel, p, k, g), D.some(E.shows(gaps, fuel, p, k, g), b, e))

def really_same(+gaps: Bool, +fuel: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph, +b: E.Behaviour, +f: G.Graph,
    +fits: E.Completes(f, g), +e: {E.shows(gaps, fuel, p, k, g) == Some{b} : D.Seen()}) -> {E.really(fuel, p, k, f) == Some{b} : D.Seen()}:
  +j = E.again(gaps, fuel, p, k, g)
  +t = G.both(E.usable(gaps, j), E.same_questions(j, k))
  +ok = shows_ok(gaps, fuel, p, k, g, b, e)
  +wg = L.both_l(G.well_formed(g), t, ok)
  +r = L.both_r(G.well_formed(g), t, ok)
  +u = L.both_l(E.usable(gaps, j), E.same_questions(j, k), r)
  +o = L.both_i(E.ended(j), E.same_questions(j, k), usable_ended(gaps, j, u), L.both_r(E.usable(gaps, j), E.same_questions(j, k), r))
  %same_again(gaps, fuel, p, k, g, f, wg, fits, u) : {E.conclude(G.both(E.ended(_), E.same_questions(_, k)), _) == Some{b} : D.Seen()}
  %Equal.sym(Bool, G.both(E.ended(j), E.same_questions(j, k)), True{}, o) : {E.conclude(_, j) == Some{b} : D.Seen()}
  (%ok : {E.conclude(_, j) == Some{b} : D.Seen()}
  e)

# One answer
# ----------

def record_ended(-c: Nat, -args: P.Vals(), -h: P.Heap(), r: P.Res, e: L.Is(E.ended(P.record(c, args, h, r)))) -> L.Is(T.ended(r)):
  match r:
    case P.Res{P.Returned{v}, h2, s, xs}:
      {==}
    case P.Res{P.Threw{v}, h2, s, xs}:
      {==}
    case P.Res{P.Unfinished{}, h2, s, xs}:
      e
    case P.Res{P.Strayed{}, h2, s, xs}:
      {==}

# With more fuel the program does the same.
def longer_really(+d: Nat, +n: Nat, +p: P.Program(), +k: P.Record, +f: G.Graph, +s: L.Is(D.is_some(E.really(n, p, k, f))))
  -> {E.really(Nat.add(d, n), p, k, f) == E.really(n, p, k, f) : D.Seen()}:
  +c = P.method_of(k)
  +j = E.again(False{}, n, p, k, f)
  +t = {P.Tape{E.crossings(E.behaviour(k))} : P.Source}
  +r = P.run(n, P.body(p, c), p, G.roots(f), G.nodes(f), t)
  +ok = L.both_l(E.ended(j), E.same_questions(j, k), D.concluded(G.both(E.ended(j), E.same_questions(j, k)), j, s))
  %Equal.sym(P.Res, P.run(Nat.add(d, n), P.body(p, c), p, G.roots(f), G.nodes(f), t), r,
      Y.longer_by(d, n, P.body(p, c), p, G.roots(f), G.nodes(f), t, record_ended(c, G.roots(f), G.nodes(f), r, ok)))
    : {E.conclude(G.both(E.ended(P.record(c, G.roots(f), G.nodes(f), _)), E.same_questions(P.record(c, G.roots(f), G.nodes(f), _), k)),
          P.record(c, G.roots(f), G.nodes(f), _)) == E.really(n, p, k, f) : D.Seen()}
  {==}

def one_answer(+n1: Nat, +n2: Nat, +p: P.Program(), +k: P.Record, +f: G.Graph, +a: E.Behaviour, +b: E.Behaviour,
    +e1: {E.really(n1, p, k, f) == Some{a} : D.Seen()}, +e2: {E.really(n2, p, k, f) == Some{b} : D.Seen()}) -> {a == b : E.Behaviour}:
  +one = Equal.trans(D.Seen(), E.really(Nat.add(n2, n1), p, k, f), E.really(n1, p, k, f), Some{a},
    longer_really(n2, n1, p, k, f, D.some(E.really(n1, p, k, f), a, e1)), e1)
  +two = Equal.trans(D.Seen(), E.really(Nat.add(n1, n2), p, k, f), E.really(n2, p, k, f), Some{b},
    longer_really(n1, n2, p, k, f, D.some(E.really(n2, p, k, f), b, e2)), e2)
  +same = Equal.trans(D.Seen(), Some{a}, E.really(Nat.add(n2, n1), p, k, f), Some{b},
    Equal.sym(D.Seen(), E.really(Nat.add(n2, n1), p, k, f), Some{a}, one),
    {(%D.add_comm(n1, n2) : {E.really(_, p, k, f) == Some{b} : D.Seen()}
      two) : {E.really(Nat.add(n2, n1), p, k, f) == Some{b} : D.Seen()}})
  Equal.cong(D.Seen(), E.Behaviour, m => D.seen_or(m, a), Some{a}, Some{b}, same)

def never_disagree(+gaps: Bool, +also: Bool, +n1: Nat, +n2: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph, +h: G.Graph,
    +a: E.Behaviour, +b: E.Behaviour, +f: G.Graph, +fg: E.Completes(f, g), +fh: E.Completes(f, h),
    +e1: {E.shows(gaps, n1, p, k, g) == Some{a} : D.Seen()}, +e2: {E.shows(also, n2, p, k, h) == Some{b} : D.Seen()}) -> {a == b : E.Behaviour}:
  one_answer(n1, n2, p, k, f, a, b, really_same(gaps, n1, p, k, g, a, f, fg, e1), really_same(also, n2, p, k, h, b, f, fh, e2))

# Claims about replays are claims about the program
# -------------------------------------------------

def Replayed(gaps: Bool) -> E.Relation():
  p => k => g => b => E.Shows(gaps, p, k, g, b)

def Real() -> E.Meaning():
  p => k => g => b => E.Really(p, k, g, b)

def shown_really(+gaps: Bool, +p: P.Program(), +k: P.Record, +g: G.Graph, +b: E.Behaviour, +s: E.Shows(gaps, p, k, g, b))
  -> E.Really(p, k, g, b):
  match s:
    case Tuple{+fuel, +e}:
      +f => fits => (fuel, really_same(gaps, fuel, p, k, g, b, f, fits, e))

def fact_really(+gaps: Bool, -judge: E.Judge(), +p: P.Program(), +k: P.Record, +g: G.Graph, +w: E.Want, +c: Maybe<&2, E.Class>,
    x: E.Fact(judge, Replayed(gaps), p, k, g, w, c)) -> E.Fact(judge, Real(), p, k, g, w, c):
  match x:
    case Tuple{+b, Tuple{+s, rest}}:
      (b, (shown_really(gaps, p, k, g, b, s), rest))

def repeats_really(+gaps: Bool, -judge: E.Judge(), +p: P.Program(), +k: P.Record, x: E.Repeats(gaps, judge, Replayed(gaps), p, k))
  -> E.Repeats(gaps, judge, Real(), p, k):
  match x:
    case Tuple{u, f}:
      (u, fact_really(gaps, judge, p, k, E.state(E.unchanged(k)), E.Exactly{E.behaviour(k)}, None{}, f))

def ends_really(+gaps: Bool, -judge: E.Judge(), +p: P.Program(), +c: E.Change, +d: E.Class, x: E.Ends(judge, Replayed(gaps), p, c, d))
  -> E.Ends(judge, Real(), p, c, d):
  fact_really(gaps, judge, p, E.call(c), E.state(c), E.Anything{}, Some{d}, x)

def flip_really(+gaps: Bool, -judge: E.Judge(), +p: P.Program(), +c: E.Change, x: E.Flip(gaps, judge, Replayed(gaps), p, c))
  -> E.Flip(gaps, judge, Real(), p, c):
  match x:
    case Tuple{r, Tuple{a, Tuple{m, h}}}:
      (repeats_really(gaps, judge, p, E.call(c), r),
        (a, (ends_really(gaps, judge, p, E.unchanged(E.call(c)), E.Miss{}, m), ends_really(gaps, judge, p, c, E.Hit{}, h))))

def reversal_really(+gaps: Bool, -judge: E.Judge(), +p: P.Program(), +k: P.Record, +e: E.Edit, +o: P.Record, +b: E.Behaviour,
    x: E.Reversal(gaps, judge, Replayed(gaps), p, k, e, o, b)) -> E.Reversal(gaps, judge, Real(), p, k, e, o, b):
  match x:
    case Tuple{f, Tuple{q, Tuple{r, Tuple{a, Tuple{h, Tuple{m, rest}}}}}}:
      (flip_really(gaps, judge, p, E.one_edit(k, e), f), (q, (repeats_really(gaps, judge, p, o, r), (a,
        (ends_really(gaps, judge, p, E.unchanged(o), E.Hit{}, h),
          (fact_really(gaps, judge, p, o, E.state(E.one_edit(o, E.reverse(e))), E.Exactly{b}, Some{E.Miss{}}, m), rest))))))

def compared_really(ks: List<&2, P.Record>, ms: List<&2, Bool>, +gaps: Bool, -judge: E.Judge(), +old: P.Program(), +new: P.Program(),
    x: E.Compared(ks, ms, gaps, judge, Replayed(gaps), old, new)) -> E.Compared(ks, ms, gaps, judge, Real(), old, new):
  match ks ms x:
    case Nil{} Nil{} x:
      x
    case Nil{} Con{m, mt} x:
      x
    case Con{k, kt} Nil{} x:
      x
    case Con{+k, +kt} Con{+m, +mt} Tuple{r, Tuple{f, rest}}:
      (repeats_really(gaps, judge, old, k, r),
        (fact_really(gaps, judge, new, k, E.state(E.unchanged(k)), E.expected(m, E.behaviour(k)), None{}, f),
          compared_really(kt, mt, gaps, judge, old, new, rest)))

# Every kind of claim carries over.
def holds_really(claim: E.Claim, +gaps: Bool, -judge: E.Judge(), +vs: E.Versions(), x: E.Holds(claim, gaps, judge, Replayed(gaps), vs))
  -> E.Holds(claim, gaps, judge, Real(), vs):
  match claim x:
    case E.Reproduces{+v, +k} x:
      repeats_really(gaps, judge, E.version(vs, v), k, x)
    case E.Flips{+v, +c} x:
      flip_really(gaps, judge, E.version(vs, v), c, x)
    case E.FlipsMinimally{+v, +c} Tuple{f, d}:
      (flip_really(gaps, judge, E.version(vs, v), c, f),
        +i => r => ends_really(gaps, judge, E.version(vs, v), E.without(c, i), E.Miss{}, d(i, r)))
    case E.Reverses{+v, +k, +e, +o, +b} x:
      reversal_really(gaps, judge, E.version(vs, v), k, e, o, b, x)
    case E.ChangesExactly{+old, +new, +ks, +ms} x:
      compared_really(ks, ms, gaps, judge, E.version(vs, old), E.version(vs, new), x)

def accepted_really(+claim: E.Claim, +gaps: Bool, +ts: D.Trials(), -judge: E.Judge(), +fuel: Nat, +vs: E.Versions(),
    +again: L.Is(E.rerun(ts, gaps, fuel, vs)), +cl: E.Classified(ts, judge), +e: L.Is(E.accepts(claim, gaps, ts)))
  -> E.Holds(claim, gaps, judge, Real(), vs):
  holds_really(claim, gaps, judge, vs, D.accepted(claim, gaps, ts, judge, Replayed(gaps), vs, D.rerun_true(ts, gaps, fuel, vs, again), cl, e))

# The state in which a call really started is one that its record stands for.
def true_start(+c: Nat, +args: P.Vals(), +h: P.Heap(), r: P.Res, +w: L.Is(G.well_formed(G.Graph{h, args})))
  -> E.Completes(G.Graph{h, args}, E.state(E.unchanged(P.record(c, args, h, r)))):
  match r:
    case P.Res{o, h2, s, xs}:
      +g = P.capture(h, args)
      (w,
        (%Equal.sym(P.Heap(), G.join(G.Node, G.nodes(g), Nil{}), G.nodes(g), L.join_nil(G.Node, G.nodes(g)))
          : {g == P.capture(G.nodes(G.canonical(G.Graph{_, G.roots(g)})), G.roots(G.canonical(G.Graph{_, G.roots(g)}))) : G.Graph}
        %Equal.sym(G.Graph, G.canonical(g), g, K.capture_canonical(h, args, w)) : {g == P.capture(G.nodes(_), G.roots(_)) : G.Graph}
        Equal.sym(G.Graph, P.capture(G.nodes(g), G.roots(g)), g, K.capture_twice(h, args, w))))
