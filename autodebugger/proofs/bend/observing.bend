import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./canonical.bend as C

# Graphs of the same shape cannot be told apart by following references,
# looking at contents and comparing identities.

def Vals() -> Data:
  List<&2, G.Value>

def pick_same(+m: C.Links(), vs: Vals(), ws: Vals(), i: Nat, +s: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(G.same_value(m, G.pick(vs, i), G.pick(ws, i))):
  match vs ws i:
    case Nil{} Nil{} i:
      {==}
    case Nil{} Con{w, wt} i:
      L.clash(L.Is(G.same_value(m, G.Null{}, G.pick(w <> wt, i))), s)
    case Con{v, vt} Nil{} i:
      L.clash(L.Is(G.same_value(m, G.pick(v <> vt, i), G.Null{})), s)
    case Con{+v, +vt} Con{+w, +wt} 0n:
      L.both_l(G.same_value(m, v, w), G.same_values(m, vt, wt), s)
    case Con{+v, +vt} Con{+w, +wt} 1n+p:
      pick_same(m, vt, wt, p, L.both_r(G.same_value(m, v, w), G.same_values(m, vt, wt), s))

# Case analysis on two matched values, for any statement P about them.
def matched(+m: C.Links(), v: G.Value, w: G.Value, -P: G.Value -> G.Value -> Type,
    s: L.Is(G.same_value(m, v, w)), nulls: P(G.Null{}, G.Null{}),
    prims: @+c: Nat -> P(G.Prim{c}, G.Prim{c}),
    refs: @+i: Nat -> @+j: Nat -> @l: L.Is(G.linked(m, i, j)) -> P(G.Ref{i}, G.Ref{j})) -> P(v, w):
  match v w:
    case G.Null{} G.Null{}:
      nulls
    case G.Null{} G.Prim{d}:
      L.clash(P(G.Null{}, G.Prim{d}), s)
    case G.Null{} G.Ref{j}:
      L.clash(P(G.Null{}, G.Ref{j}), s)
    case G.Prim{c} G.Null{}:
      L.clash(P(G.Prim{c}, G.Null{}), s)
    case G.Prim{+c} G.Prim{+d}:
      %L.eq_sound(c, d, s) : P(G.Prim{c}, G.Prim{_})
      prims(c)
    case G.Prim{c} G.Ref{j}:
      L.clash(P(G.Prim{c}, G.Ref{j}), s)
    case G.Ref{i} G.Null{}:
      L.clash(P(G.Ref{i}, G.Null{}), s)
    case G.Ref{i} G.Prim{d}:
      L.clash(P(G.Ref{i}, G.Prim{d}), s)
    case G.Ref{i} G.Ref{j}:
      refs(i, j, s)

def children_same(+m: C.Links(), +ns: List<&2, G.Node>, +os: List<&2, G.Node>, +v: G.Value, +w: G.Value,
    +o: L.Is(G.same_nodes(m, m, ns, os)), s: L.Is(G.same_value(m, v, w)))
  -> L.Is(G.same_values(m, G.values_of(ns, v), G.values_of(os, w))):
  matched(m, v, w, x => y => L.Is(G.same_values(m, G.values_of(ns, x), G.values_of(os, y))), s, {==},
    +c => {==},
    +i => +j => l => C.same_node_values(m, G.find(ns, i), G.find(os, j), C.linked_node(m, m, ns, os, i, j, o, l)))

def follow_same(path: L.Nats(), +vs: Vals(), +ws: Vals(), +m: C.Links(), +ns: List<&2, G.Node>,
    +os: List<&2, G.Node>, +o: L.Is(G.same_nodes(m, m, ns, os)), +s: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(G.same_value(m, G.follow(path, vs, ns), G.follow(path, ws, os))):
  match path:
    case Nil{}:
      {==}
    case Con{i, Nil{}}:
      pick_same(m, vs, ws, i, s)
    case Con{+i, Con{+j, +t}}:
      follow_same(j <> t, G.values_of(ns, G.pick(vs, i)), G.values_of(os, G.pick(ws, i)), m, ns, os, o,
        children_same(m, ns, os, G.pick(vs, i), G.pick(ws, i), o, pick_same(m, vs, ws, i, s)))

def sight_node_same(+m: C.Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>, +e: L.Is(G.same_node(m, a, b)))
  -> {G.sight_node(a) == G.sight_node(b) : G.Sight}:
  match a b:
    case None{} b:
      L.clash({G.Nothing{} == G.sight_node(b) : G.Sight}, e)
    case Some{G.Node{k, vs}} None{}:
      L.clash({G.Object{k} == G.Nothing{} : G.Sight}, e)
    case Some{G.Node{+k, +vs}} Some{G.Node{+l, +ws}}:
      Equal.cong(Nat, G.Sight, x => G.Object{x}, k, l,
        L.eq_sound(k, l, L.both_l(G.eq(k, l), G.same_values(m, vs, ws), e)))

def look_same(+path: L.Nats(), +m: C.Links(), +g: G.Graph, +h: G.Graph, +e: L.Is(G.isomorphic(m, g, h)))
  -> {G.look(path, g) == G.look(path, h) : G.Sight}:
  +o = C.iso_nodes(m, g, h, e)
  matched(m, G.follow(path, G.roots(g), G.nodes(g)), G.follow(path, G.roots(h), G.nodes(h)),
    x => y => {G.sight(G.nodes(g), x) == G.sight(G.nodes(h), y) : G.Sight},
    follow_same(path, G.roots(g), G.roots(h), m, G.nodes(g), G.nodes(h), o, C.iso_roots(m, g, h, e)),
    {==}, +c => {==},
    +i => +j => l => sight_node_same(m, G.find(G.nodes(g), i), G.find(G.nodes(h), j),
      C.linked_node(m, m, G.nodes(g), G.nodes(h), i, j, o, l)))

def identical_same(+m: C.Links(), +o: L.Is(G.one_to_one(m, m)), +v: G.Value, +w: G.Value, +x: G.Value, +y: G.Value,
    +s: L.Is(G.same_value(m, v, w)), +t: L.Is(G.same_value(m, x, y)))
  -> {G.identical(v, x) == G.identical(w, y) : Bool}:
  matched(m, v, w, a => b => {G.identical(a, x) == G.identical(b, y) : Bool}, s,
    matched(m, x, y, a => b => {G.identical(G.Null{}, a) == G.identical(G.Null{}, b) : Bool}, t,
      {==}, +c => {==}, +i => +j => l => {==}),
    +c => matched(m, x, y, a => b => {G.identical(G.Prim{c}, a) == G.identical(G.Prim{c}, b) : Bool}, t,
      {==}, +d => {==}, +i => +j => l => {==}),
    +i => +j => l => matched(m, x, y, a => b => {G.identical(G.Ref{i}, a) == G.identical(G.Ref{j}, b) : Bool}, t,
      {==}, +d => {==},
      +k => +q => r => C.fit_linked(m, i, j, k, q, C.linked_fits(m, m, i, j, o, l), r)))

def meet_same(+p: L.Nats(), +q: L.Nats(), +m: C.Links(), +g: G.Graph, +h: G.Graph, +e: L.Is(G.isomorphic(m, g, h)))
  -> {G.meet(p, q, g) == G.meet(p, q, h) : Bool}:
  +o = C.iso_nodes(m, g, h, e)
  +r = C.iso_roots(m, g, h, e)
  identical_same(m, C.iso_unique(m, g, h, e),
    G.follow(p, G.roots(g), G.nodes(g)), G.follow(p, G.roots(h), G.nodes(h)),
    G.follow(q, G.roots(g), G.nodes(g)), G.follow(q, G.roots(h), G.nodes(h)),
    follow_same(p, G.roots(g), G.roots(h), m, G.nodes(g), G.nodes(h), o, r),
    follow_same(q, G.roots(g), G.roots(h), m, G.nodes(g), G.nodes(h), o, r))
