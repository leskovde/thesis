import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./program.bend as P
import ./rerunning.bend as T
import ./replaying.bend as Y
import ./evidence.bend as E

# Accepted evidence implies the claim.

# The comparisons are exact
# -------------------------

def numbers_sound(xs: L.Nats(), ys: L.Nats(), +e: L.Is(P.same_numbers(xs, ys))) -> {xs == ys : L.Nats()}:
  match xs ys:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{y, yt}:
      L.clash({Nil{} == y <> yt : L.Nats()}, e)
    case Con{x, xt} Nil{}:
      L.clash({x <> xt == Nil{} : L.Nats()}, e)
    case Con{+x, +xt} Con{+y, +yt}:
      L.cons2(Nat, x, y, xt, yt, L.eq_sound(x, y, L.both_l(G.eq(x, y), P.same_numbers(xt, yt), e)),
        numbers_sound(xt, yt, L.both_r(G.eq(x, y), P.same_numbers(xt, yt), e)))

def reply_sound(a: P.Reply, b: P.Reply, +e: L.Is(P.same_reply(a, b))) -> {a == b : P.Reply}:
  match a b:
    case P.Reply{+o, +c, +d} P.Reply{+o2, +c2, +d2}:
      +r = L.both_r(G.iff(o, o2), G.both(G.eq(c, c2), P.same_numbers(d, d2)), e)
      %L.iff_eq(o, o2, L.both_l(G.iff(o, o2), G.both(G.eq(c, c2), P.same_numbers(d, d2)), e))
        : {P.Reply{o, c, d} == P.Reply{_, c2, d2} : P.Reply}
      %L.eq_sound(c, c2, L.both_l(G.eq(c, c2), P.same_numbers(d, d2), r))
        : {P.Reply{o, c, d} == P.Reply{o, _, d2} : P.Reply}
      %numbers_sound(d, d2, L.both_r(G.eq(c, c2), P.same_numbers(d, d2), r))
        : {P.Reply{o, c, d} == P.Reply{o, c, _} : P.Reply}
      {==}

def crossings_sound(xs: List<&2, P.Crossing>, ys: List<&2, P.Crossing>, +e: L.Is(P.same_crossings(xs, ys)))
  -> {xs == ys : List<&2, P.Crossing>}:
  match xs ys:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{y, yt}:
      L.clash({Nil{} == y <> yt : List<&2, P.Crossing>}, e)
    case Con{x, xt} Nil{}:
      L.clash({x <> xt == Nil{} : List<&2, P.Crossing>}, e)
    case Con{P.Crossing{+o, +g, +r}, +xt} Con{P.Crossing{+o2, +g2, +r2}, +yt}:
      +e2 = L.both_r(G.eq(o, o2), G.both(P.same_graph(g, g2), G.both(P.same_reply(r, r2), P.same_crossings(xt, yt))), e)
      +e3 = L.both_r(P.same_graph(g, g2), G.both(P.same_reply(r, r2), P.same_crossings(xt, yt)), e2)
      %L.eq_sound(o, o2, L.both_l(G.eq(o, o2), G.both(P.same_graph(g, g2), G.both(P.same_reply(r, r2), P.same_crossings(xt, yt))), e))
        : {P.Crossing{o, g, r} <> xt == P.Crossing{_, g2, r2} <> yt : List<&2, P.Crossing>}
      %Y.graph_sound(g, g2, L.both_l(P.same_graph(g, g2), G.both(P.same_reply(r, r2), P.same_crossings(xt, yt)), e2))
        : {P.Crossing{o, g, r} <> xt == P.Crossing{o, _, r2} <> yt : List<&2, P.Crossing>}
      %reply_sound(r, r2, L.both_l(P.same_reply(r, r2), P.same_crossings(xt, yt), e3))
        : {P.Crossing{o, g, r} <> xt == P.Crossing{o, g, _} <> yt : List<&2, P.Crossing>}
      L.cons(P.Crossing, P.Crossing{o, g, r}, xt, yt,
        crossings_sound(xt, yt, L.both_r(P.same_reply(r, r2), P.same_crossings(xt, yt), e3)))

def end_sound(a: P.Ending, b: P.Ending, +e: L.Is(P.same_end(a, b))) -> {a == b : P.Ending}:
  match a b:
    case P.Gave{+g} P.Gave{+h}:
      Equal.cong(G.Graph, P.Ending, x => P.Gave{x}, g, h, Y.graph_sound(g, h, e))
    case P.Gave{g} P.Raised{h}:
      L.clash({P.Gave{g} == P.Raised{h} : P.Ending}, e)
    case P.Gave{g} P.CutShort{}:
      L.clash({P.Gave{g} == P.CutShort{} : P.Ending}, e)
    case P.Gave{g} P.WentAstray{}:
      L.clash({P.Gave{g} == P.WentAstray{} : P.Ending}, e)
    case P.Raised{g} P.Gave{h}:
      L.clash({P.Raised{g} == P.Gave{h} : P.Ending}, e)
    case P.Raised{+g} P.Raised{+h}:
      Equal.cong(G.Graph, P.Ending, x => P.Raised{x}, g, h, Y.graph_sound(g, h, e))
    case P.Raised{g} P.CutShort{}:
      L.clash({P.Raised{g} == P.CutShort{} : P.Ending}, e)
    case P.Raised{g} P.WentAstray{}:
      L.clash({P.Raised{g} == P.WentAstray{} : P.Ending}, e)
    case P.CutShort{} P.Gave{h}:
      L.clash({P.CutShort{} == P.Gave{h} : P.Ending}, e)
    case P.CutShort{} P.Raised{h}:
      L.clash({P.CutShort{} == P.Raised{h} : P.Ending}, e)
    case P.CutShort{} P.CutShort{}:
      {==}
    case P.CutShort{} P.WentAstray{}:
      L.clash({P.CutShort{} == P.WentAstray{} : P.Ending}, e)
    case P.WentAstray{} P.Gave{h}:
      L.clash({P.WentAstray{} == P.Gave{h} : P.Ending}, e)
    case P.WentAstray{} P.Raised{h}:
      L.clash({P.WentAstray{} == P.Raised{h} : P.Ending}, e)
    case P.WentAstray{} P.CutShort{}:
      L.clash({P.WentAstray{} == P.CutShort{} : P.Ending}, e)
    case P.WentAstray{} P.WentAstray{}:
      {==}

def behaviour_sound(a: E.Behaviour, b: E.Behaviour, +e: L.Is(E.same_behaviour(a, b))) -> {a == b : E.Behaviour}:
  match a b:
    case E.Behaviour{+xs, +x, +g} E.Behaviour{+ys, +y, +h}:
      +r = L.both_r(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(g, h)), e)
      %crossings_sound(xs, ys, L.both_l(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(g, h)), e))
        : {E.Behaviour{xs, x, g} == E.Behaviour{_, y, h} : E.Behaviour}
      %end_sound(x, y, L.both_l(P.same_end(x, y), P.same_graph(g, h), r))
        : {E.Behaviour{xs, x, g} == E.Behaviour{xs, _, h} : E.Behaviour}
      %Y.graph_sound(g, h, L.both_r(P.same_end(x, y), P.same_graph(g, h), r))
        : {E.Behaviour{xs, x, g} == E.Behaviour{xs, x, _} : E.Behaviour}
      {==}

def behaviour_refl(b: E.Behaviour) -> L.Is(E.same_behaviour(b, b)):
  match b:
    case E.Behaviour{+xs, +x, +g}:
      L.both_i(P.same_crossings(xs, xs), G.both(P.same_end(x, x), P.same_graph(g, g)), Y.crossings_refl(xs),
        L.both_i(P.same_end(x, x), P.same_graph(g, g), Y.end_refl(x), T.graph_refl(g)))

def record_sound(j: P.Record, k: P.Record, +e: L.Is(P.same_record(j, k))) -> {j == k : P.Record}:
  match j k:
    case P.Record{+m, +b, +xs, +x, +a} P.Record{+n, +c, +ys, +y, +d}:
      +e2 = L.both_r(G.eq(m, n), G.both(P.same_graph(b, c), G.both(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(a, d)))), e)
      +e3 = L.both_r(P.same_graph(b, c), G.both(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(a, d))), e2)
      +e4 = L.both_r(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(a, d)), e3)
      %L.eq_sound(m, n, L.both_l(G.eq(m, n), G.both(P.same_graph(b, c), G.both(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(a, d)))), e))
        : {P.Record{m, b, xs, x, a} == P.Record{_, c, ys, y, d} : P.Record}
      %Y.graph_sound(b, c, L.both_l(P.same_graph(b, c), G.both(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(a, d))), e2))
        : {P.Record{m, b, xs, x, a} == P.Record{m, _, ys, y, d} : P.Record}
      %crossings_sound(xs, ys, L.both_l(P.same_crossings(xs, ys), G.both(P.same_end(x, y), P.same_graph(a, d)), e3))
        : {P.Record{m, b, xs, x, a} == P.Record{m, b, _, y, d} : P.Record}
      %end_sound(x, y, L.both_l(P.same_end(x, y), P.same_graph(a, d), e4))
        : {P.Record{m, b, xs, x, a} == P.Record{m, b, xs, _, d} : P.Record}
      %Y.graph_sound(a, d, L.both_r(P.same_end(x, y), P.same_graph(a, d), e4))
        : {P.Record{m, b, xs, x, a} == P.Record{m, b, xs, x, _} : P.Record}
      {==}

def class_sound(a: E.Class, b: E.Class, e: L.Is(E.same_class(a, b))) -> {a == b : E.Class}:
  match a b:
    case E.Hit{} E.Hit{}:
      {==}
    case E.Hit{} E.Miss{}:
      L.clash({E.Hit{} == E.Miss{} : E.Class}, e)
    case E.Hit{} E.Unclear{}:
      L.clash({E.Hit{} == E.Unclear{} : E.Class}, e)
    case E.Miss{} E.Hit{}:
      L.clash({E.Miss{} == E.Hit{} : E.Class}, e)
    case E.Miss{} E.Miss{}:
      {==}
    case E.Miss{} E.Unclear{}:
      L.clash({E.Miss{} == E.Unclear{} : E.Class}, e)
    case E.Unclear{} E.Hit{}:
      L.clash({E.Unclear{} == E.Hit{} : E.Class}, e)
    case E.Unclear{} E.Miss{}:
      L.clash({E.Unclear{} == E.Miss{} : E.Class}, e)
    case E.Unclear{} E.Unclear{}:
      {==}

def differ_behaviour(+a: E.Behaviour, +b: E.Behaviour, +n: L.Is(Bool.not(E.same_behaviour(a, b)))) -> {a != b : E.Behaviour}:
  e => L.clash3(Empty, E.same_behaviour(a, b),
    (%e : L.Is(E.same_behaviour(a, _)); behaviour_refl(a)), L.not_not(E.same_behaviour(a, b), n))

def differ_graph(+a: G.Graph, +b: G.Graph, +n: L.Is(Bool.not(P.same_graph(a, b)))) -> {a != b : G.Graph}:
  e => L.clash3(Empty, P.same_graph(a, b),
    (%e : L.Is(P.same_graph(a, _)); T.graph_refl(a)), L.not_not(P.same_graph(a, b), n))

# Replays never disagree
# ----------------------

def Seen() -> Data:
  Maybe<&2, E.Behaviour>

def is_some(m: Seen()) -> Bool:
  match m:
    case None{}:
      False{}
    case Some{b}:
      True{}

def seen_or(m: Seen(), d: E.Behaviour) -> E.Behaviour:
  match m:
    case None{}:
      d
    case Some{b}:
      b

def concluded(ok: Bool, -k: P.Record, e: L.Is(is_some(E.conclude(ok, k)))) -> L.Is(ok):
  match ok:
    case False{}:
      L.clash(L.Is(False{}), e)
    case True{}:
      {==}

def add_comm(a: Nat, +b: Nat) -> {Nat.add(a, b) == Nat.add(b, a) : Nat}:
  match a:
    case 0n:
      Equal.sym(Nat, Nat.add(b, 0n), b, L.add_zero(b))
    case 1n+p:
      +q = p
      Equal.trans(Nat, 1n+Nat.add(q, b), 1n+Nat.add(b, q), Nat.add(b, 1n+q),
        Equal.cong(Nat, Nat, x => 1n+x, Nat.add(q, b), Nat.add(b, q), add_comm(q, b)),
        Equal.sym(Nat, Nat.add(b, 1n+q), 1n+Nat.add(b, q), L.add_succ(b, q)))

# More fuel shows the same.
def longer_shows(+d: Nat, +f: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph, +s: L.Is(is_some(E.shows(f, p, k, g))))
  -> {E.shows(Nat.add(d, f), p, k, g) == E.shows(f, p, k, g) : Seen()}:
  match k:
    case P.Record{+m, +b, +xs, +e, +a}:
      +r = P.run(f, P.body(p, m), p, G.roots(g), G.nodes(g), P.Tape{xs})
      +again = P.record(m, G.roots(g), G.nodes(g), r)
      +ok = L.both_l(P.complete(again), P.same_crossings(E.crossings(E.behaviour(again)), xs),
        concluded(G.both(P.complete(again), P.same_crossings(E.crossings(E.behaviour(again)), xs)), again, s))
      %Equal.sym(P.Res, P.run(Nat.add(d, f), P.body(p, m), p, G.roots(g), G.nodes(g), P.Tape{xs}), r,
          Y.longer_by(d, f, P.body(p, m), p, G.roots(g), G.nodes(g), P.Tape{xs}, Y.record_ended(m, G.roots(g), G.nodes(g), r, ok)))
        : {E.conclude(G.both(P.complete(P.record(m, G.roots(g), G.nodes(g), _)),
              P.same_crossings(E.crossings(E.behaviour(P.record(m, G.roots(g), G.nodes(g), _))), xs)),
              P.record(m, G.roots(g), G.nodes(g), _))
            == E.shows(f, p, P.Record{m, b, xs, e, a}, g) : Seen()}
      {==}

def some(-m: Seen(), -b: E.Behaviour, e: {m == Some{b} : Seen()}) -> L.Is(is_some(m)):
  Equal.cong(Seen(), Bool, is_some, m, Some{b}, e)

def never_disagree(+f1: Nat, +f2: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph, +a: E.Behaviour, +b: E.Behaviour,
    +e1: {E.shows(f1, p, k, g) == Some{a} : Seen()}, +e2: {E.shows(f2, p, k, g) == Some{b} : Seen()}) -> {a == b : E.Behaviour}:
  +one = Equal.trans(Seen(), E.shows(Nat.add(f2, f1), p, k, g), E.shows(f1, p, k, g), Some{a},
    longer_shows(f2, f1, p, k, g, some(E.shows(f1, p, k, g), a, e1)), e1)
  +two = Equal.trans(Seen(), E.shows(Nat.add(f1, f2), p, k, g), E.shows(f2, p, k, g), Some{b},
    longer_shows(f1, f2, p, k, g, some(E.shows(f2, p, k, g), b, e2)), e2)
  +same = Equal.trans(Seen(), Some{a}, E.shows(Nat.add(f2, f1), p, k, g), Some{b},
    Equal.sym(Seen(), E.shows(Nat.add(f2, f1), p, k, g), Some{a}, one),
    {(%add_comm(f1, f2) : {E.shows(_, p, k, g) == Some{b} : Seen()}
      two) : {E.shows(Nat.add(f2, f1), p, k, g) == Some{b} : Seen()}})
  Equal.cong(Seen(), E.Behaviour, m => seen_or(m, a), Some{a}, Some{b}, same)

# From trials to facts
# --------------------

def Versions() -> Data:
  E.Versions()

def Trials() -> Data:
  List<&2, E.Trial>

def meets_sound(+b: E.Behaviour, w: E.Want, +e: L.Is(E.meets(b, w))) -> E.Meets(b, w):
  match w:
    case E.Anything{}:
      Unit{}
    case E.Exactly{+a}:
      behaviour_sound(b, a, e)
    case E.OtherThan{+a}:
      differ_behaviour(b, a, e)

def class_in(-x: E.Class, d: E.Class, c: Maybe<&2, E.Class>, +j: {x == d : E.Class}, +e: L.Is(E.in_class(d, c))) -> E.InClass(x, c):
  match d c:
    case d None{}:
      Unit{}
    case +d Some{+w}:
      Equal.trans(E.Class, x, d, w, j, class_sound(d, w, e))

# A trial that matches the question answers it.
def matching(-judge: E.Judge(), +vs: Versions(), +u: Nat, +j: P.Record, +h: G.Graph, +b: E.Behaviour, +d: E.Class,
    +v: Nat, +k: P.Record, +g: G.Graph, +w: E.Want, +c: Maybe<&2, E.Class>,
    +s: E.Shows(E.version(vs, u), j, h, b), +cl: {judge(h, E.end(b)) == d : E.Class},
    +e: L.Is(G.both(G.eq(u, v), G.both(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c)))))))
  -> E.Fact(judge, E.version(vs, v), k, g, w, c):
  +e2 = L.both_r(G.eq(u, v), G.both(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c)))), e)
  +e3 = L.both_r(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c))), e2)
  +e4 = L.both_r(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c)), e3)
  %L.eq_sound(u, v, L.both_l(G.eq(u, v), G.both(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c)))), e))
    : E.Fact(judge, E.version(vs, _), k, g, w, c)
  %record_sound(j, k, L.both_l(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c))), e2))
    : E.Fact(judge, E.version(vs, u), _, g, w, c)
  %Y.graph_sound(h, g, L.both_l(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c)), e3))
    : E.Fact(judge, E.version(vs, u), j, _, w, c)
  (b, (s, (meets_sound(b, w, L.both_l(E.meets(b, w), E.in_class(d, c), e4)),
    class_in(judge(h, E.end(b)), d, c, cl, L.both_r(E.meets(b, w), E.in_class(d, c), e4)))))

def either_way(hit: Bool, -b: Bool, -P: Type, e: L.Is(G.either(hit, b)), this: @x: L.Is(hit) -> P, that: @x: L.Is(b) -> P) -> P:
  match hit:
    case True{}:
      this({==})
    case False{}:
      that(e)

def found(ts: Trials(), -judge: E.Judge(), +vs: Versions(), hap: E.Happened(ts, vs), cl: E.Classified(ts, judge),
    +v: Nat, +k: P.Record, +g: G.Graph, +w: E.Want, +c: Maybe<&2, E.Class>, +e: L.Is(E.shown(ts, v, k, g, w, c)))
  -> E.Fact(judge, E.version(vs, v), k, g, w, c):
  match ts hap cl:
    case Nil{} hap cl:
      L.clash(E.Fact(judge, E.version(vs, v), k, g, w, c), e)
    case Con{E.Trial{+u, +j, +h, +b, +d}, +t} Tuple{+s, +hs} Tuple{+q, +qs}:
      either_way(G.both(G.eq(u, v), G.both(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(E.meets(b, w), E.in_class(d, c))))),
        E.shown(t, v, k, g, w, c), E.Fact(judge, E.version(vs, v), k, g, w, c), e,
        x => matching(judge, vs, u, j, h, b, d, v, k, g, w, c, s, q, x),
        x => found(t, judge, vs, hs, qs, v, k, g, w, c, x))

# The rules
# ---------

def reproduces_true(+ts: Trials(), -judge: E.Judge(), +vs: Versions(), +hap: E.Happened(ts, vs), +cl: E.Classified(ts, judge),
    +v: Nat, +k: P.Record, +e: L.Is(E.reproduces(ts, v, k))) -> E.Repeats(judge, E.version(vs, v), k):
  +there = E.shown(ts, v, k, E.state(E.unchanged(k)), E.Exactly{E.behaviour(k)}, None{})
  (L.both_l(P.complete(k), there, e),
    found(ts, judge, vs, hap, cl, v, k, E.state(E.unchanged(k)), E.Exactly{E.behaviour(k)}, None{}, L.both_r(P.complete(k), there, e)))

def change_true(+ts: Trials(), -judge: E.Judge(), +vs: Versions(), +hap: E.Happened(ts, vs), +cl: E.Classified(ts, judge),
    +v: Nat, +c: E.Change, +d: E.Class, +e: L.Is(E.change_shown(ts, v, c, d))) -> E.Ends(judge, E.version(vs, v), c, d):
  found(ts, judge, vs, hap, cl, v, E.call(c), E.state(c), E.Anything{}, Some{d}, e)

def flips_true(+ts: Trials(), -judge: E.Judge(), +vs: Versions(), +hap: E.Happened(ts, vs), +cl: E.Classified(ts, judge),
    +v: Nat, +c: E.Change, +e: L.Is(E.flips(ts, v, c))) -> E.Flip(judge, E.version(vs, v), c):
  +a = E.reproduces(ts, v, E.call(c))
  +m = E.change_shown(ts, v, E.unchanged(E.call(c)), E.Miss{})
  +h = E.change_shown(ts, v, c, E.Hit{})
  +e2 = L.both_r(a, G.both(E.applies(c), G.both(m, h)), e)
  +e3 = L.both_r(E.applies(c), G.both(m, h), e2)
  (reproduces_true(ts, judge, vs, hap, cl, v, E.call(c), L.both_l(a, G.both(E.applies(c), G.both(m, h)), e)),
    (L.both_l(E.applies(c), G.both(m, h), e2),
      (change_true(ts, judge, vs, hap, cl, v, E.unchanged(E.call(c)), E.Miss{}, L.both_l(m, h, e3)),
        change_true(ts, judge, vs, hap, cl, v, c, E.Hit{}, L.both_r(m, h, e3)))))

def deletion_at(hit: Bool, +n: Nat, +i: Nat, +ts: Trials(), +v: Nat, +c: E.Change, +h: {G.eq(n, i) == hit : Bool},
    +r: L.Is(G.lt(i, 1n+n)), +e: L.Is(G.both(E.change_shown(ts, v, E.without(c, n), E.Miss{}), E.deletions_miss(n, ts, v, c))),
    later: @x: L.Is(G.lt(i, n)) -> @y: L.Is(E.deletions_miss(n, ts, v, c)) -> L.Is(E.change_shown(ts, v, E.without(c, i), E.Miss{})))
  -> L.Is(E.change_shown(ts, v, E.without(c, i), E.Miss{})):
  match hit:
    case True{}:
      %L.eq_sound(n, i, h) : L.Is(E.change_shown(ts, v, E.without(c, _), E.Miss{}))
      L.both_l(E.change_shown(ts, v, E.without(c, n), E.Miss{}), E.deletions_miss(n, ts, v, c), e)
    case False{}:
      later(L.lt_last(i, n, r, h), L.both_r(E.change_shown(ts, v, E.without(c, n), E.Miss{}), E.deletions_miss(n, ts, v, c), e))

def lt_none(i: Nat, e: L.Is(G.lt(i, 0n))) -> L.Is(False{}):
  match i:
    case 0n:
      e
    case 1n+p:
      e

def deletion_shown(n: Nat, +i: Nat, +ts: Trials(), +v: Nat, +c: E.Change, +r: L.Is(G.lt(i, n)), +e: L.Is(E.deletions_miss(n, ts, v, c)))
  -> L.Is(E.change_shown(ts, v, E.without(c, i), E.Miss{})):
  match n:
    case 0n:
      L.clash(L.Is(E.change_shown(ts, v, E.without(c, i), E.Miss{})), lt_none(i, r))
    case 1n+p:
      +q = p
      deletion_at(G.eq(q, i), q, i, ts, v, c, {==}, r, e, x => y => deletion_shown(q, i, ts, v, c, x, y))

def reversal_true(+ts: Trials(), -judge: E.Judge(), +vs: Versions(), +hap: E.Happened(ts, vs), +cl: E.Classified(ts, judge),
    +v: Nat, +k: P.Record, +x: E.Edit, +o: P.Record, +b: E.Behaviour, +e: L.Is(E.reversal(ts, v, k, x, o, b)))
  -> E.Reversal(judge, E.version(vs, v), k, x, o, b):
  +back = E.one_edit(o, E.reverse(x))
  +c1 = E.flips(ts, v, E.one_edit(k, x))
  +c2 = E.changes_number(x)
  +c3 = E.reproduces(ts, v, o)
  +c4 = E.applies(back)
  +c5 = E.change_shown(ts, v, E.unchanged(o), E.Hit{})
  +c6 = E.shown(ts, v, o, E.state(back), E.Exactly{b}, Some{E.Miss{}})
  +c7 = E.alike(E.end(E.behaviour(k)), E.end(b))
  +c8 = Bool.not(P.same_graph(E.state(E.unchanged(o)), E.state(E.one_edit(k, x))))
  +c9 = Bool.not(P.same_graph(E.state(back), E.state(E.unchanged(k))))
  +t8 = G.both(c8, c9)
  +t7 = G.both(c7, t8)
  +t6 = G.both(c6, t7)
  +t5 = G.both(c5, t6)
  +t4 = G.both(c4, t5)
  +t3 = G.both(c3, t4)
  +t2 = G.both(c2, t3)
  +e2 = L.both_r(c1, t2, e)
  +e3 = L.both_r(c2, t3, e2)
  +e4 = L.both_r(c3, t4, e3)
  +e5 = L.both_r(c4, t5, e4)
  +e6 = L.both_r(c5, t6, e5)
  +e7 = L.both_r(c6, t7, e6)
  +e8 = L.both_r(c7, t8, e7)
  (flips_true(ts, judge, vs, hap, cl, v, E.one_edit(k, x), L.both_l(c1, t2, e)),
    (L.both_l(c2, t3, e2),
      (reproduces_true(ts, judge, vs, hap, cl, v, o, L.both_l(c3, t4, e3)),
        (L.both_l(c4, t5, e4),
          (change_true(ts, judge, vs, hap, cl, v, E.unchanged(o), E.Hit{}, L.both_l(c5, t6, e5)),
            (found(ts, judge, vs, hap, cl, v, o, E.state(back), E.Exactly{b}, Some{E.Miss{}}, L.both_l(c6, t7, e6)),
              (L.both_l(c7, t8, e7),
                (differ_graph(E.state(E.unchanged(o)), E.state(E.one_edit(k, x)), L.both_l(c8, c9, e8)),
                  differ_graph(E.state(back), E.state(E.unchanged(k)), L.both_r(c8, c9, e8))))))))))

def compare_true(ks: List<&2, P.Record>, ms: List<&2, Bool>, +ts: Trials(), -judge: E.Judge(), +vs: Versions(),
    +hap: E.Happened(ts, vs), +cl: E.Classified(ts, judge), +old: Nat, +new: Nat, +e: L.Is(E.compare(ks, ms, ts, old, new)))
  -> E.Compared(ks, ms, judge, E.version(vs, old), E.version(vs, new)):
  match ks ms:
    case Nil{} Nil{}:
      Unit{}
    case Nil{} Con{m, mt}:
      L.clash(Empty, e)
    case Con{k, kt} Nil{}:
      L.clash(Empty, e)
    case Con{+k, +kt} Con{+m, +mt}:
      +a = E.reproduces(ts, old, k)
      +b = E.shown(ts, new, k, E.state(E.unchanged(k)), E.expected(m, E.behaviour(k)), None{})
      +c = E.compare(kt, mt, ts, old, new)
      +e2 = L.both_r(a, G.both(b, c), e)
      (reproduces_true(ts, judge, vs, hap, cl, old, k, L.both_l(a, G.both(b, c), e)),
        (found(ts, judge, vs, hap, cl, new, k, E.state(E.unchanged(k)), E.expected(m, E.behaviour(k)), None{}, L.both_l(b, c, e2)),
          compare_true(kt, mt, ts, judge, vs, hap, cl, old, new, L.both_r(b, c, e2))))

def accepted(claim: E.Claim, +ts: Trials(), -judge: E.Judge(), +vs: Versions(), +hap: E.Happened(ts, vs),
    +cl: E.Classified(ts, judge), +e: L.Is(E.check(claim, ts))) -> E.Holds(claim, judge, vs):
  match claim:
    case E.Reproduces{+v, +k}:
      reproduces_true(ts, judge, vs, hap, cl, v, k, e)
    case E.Flips{+v, +c}:
      flips_true(ts, judge, vs, hap, cl, v, c, e)
    case E.FlipsMinimally{+v, +c}:
      +f = E.flips(ts, v, c)
      +d = E.deletions_miss(E.edit_count(c), ts, v, c)
      (flips_true(ts, judge, vs, hap, cl, v, c, L.both_l(f, d, e)),
        i => r => change_true(ts, judge, vs, hap, cl, v, E.without(c, i), E.Miss{},
          deletion_shown(E.edit_count(c), i, ts, v, c, r, L.both_r(f, d, e))))
    case E.Reverses{+v, +k, +x, +o, +b}:
      reversal_true(ts, judge, vs, hap, cl, v, k, x, o, b, e)
    case E.ChangesExactly{+old, +new, +ks, +ms}:
      compare_true(ks, ms, ts, judge, vs, hap, cl, old, new, e)

# Trials that were run again
# --------------------------

def is_shown_true(m: Seen(), +b: E.Behaviour, +e: L.Is(E.is_shown(m, b))) -> {m == Some{b} : Seen()}:
  match m:
    case None{}:
      L.clash({None{} == Some{b} : Seen()}, e)
    case Some{+a}:
      Equal.cong(E.Behaviour, Seen(), x => Some{x}, a, b, behaviour_sound(a, b, e))

def rerun_true(ts: Trials(), +fuel: Nat, +vs: Versions(), +e: L.Is(E.rerun(ts, fuel, vs))) -> E.Happened(ts, vs):
  match ts:
    case Nil{}:
      Unit{}
    case Con{E.Trial{+v, +k, +g, +b, +d}, +t}:
      +a = E.is_shown(E.shows(fuel, E.version(vs, v), k, g), b)
      ((fuel, is_shown_true(E.shows(fuel, E.version(vs, v), k, g), b, L.both_l(a, E.rerun(t, fuel, vs), e))),
        rerun_true(t, fuel, vs, L.both_r(a, E.rerun(t, fuel, vs), e)))
