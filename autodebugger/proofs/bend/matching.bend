import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./fuel.bend as F
import ./canonical.bend as C
import ./covering.bend as V

# Building matchings.
#
# Part 1: a graph matches its own renumbering, node i with the position of i.

def own(xs: L.Nats(), +all: L.Nats()) -> C.Links():
  match xs:
    case Nil{}:
      Nil{}
    case Con{+x, t}:
      G.Link{x, G.index(all, x)} <> own(t, all)

def own_linked.at(hit: Bool, +i: Nat, +x: Nat, +t: L.Nats(), +all: L.Nats(), +h: {G.eq(i, x) == hit : Bool},
    e: L.Is(G.either(hit, G.has(t, i))),
    ih: @x: L.Is(G.has(t, i)) -> L.Is(G.linked(own(t, all), i, G.index(all, i))))
  -> L.Is(G.linked(own(x <> t, all), i, G.index(all, i))):
  match hit:
    case False{}:
      L.either_ir(G.both(G.eq(i, x), G.eq(G.index(all, i), G.index(all, x))),
        G.linked(own(t, all), i, G.index(all, i)), ih(e))
    case True{}:
      %L.eq_sound(i, x, h) : L.Is(G.linked(own(_ <> t, all), i, G.index(all, i)))
      L.either_il(G.both(G.eq(i, i), G.eq(G.index(all, i), G.index(all, i))),
        G.linked(own(t, all), i, G.index(all, i)),
        L.both_i(G.eq(i, i), G.eq(G.index(all, i), G.index(all, i)), L.eq_refl(i), L.eq_refl(G.index(all, i))))

def own_linked(xs: L.Nats(), +all: L.Nats(), +i: Nat, e: L.Is(G.has(xs, i)))
  -> L.Is(G.linked(own(xs, all), i, G.index(all, i))):
  match xs:
    case Nil{}:
      L.clash(L.Is(False{}), e)
    case Con{+x, +t}:
      own_linked.at(G.eq(i, x), i, x, t, all, {==}, e, y => own_linked(t, all, i, y))

def own_values(vs: List<&2, G.Value>, +xs: L.Nats(), +e: L.Is(G.inside(vs, xs)))
  -> L.Is(G.same_values(own(xs, xs), vs, G.rename(xs, vs))):
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, t}:
      own_values(t, xs, e)
    case Con{G.Prim{+c}, +t}:
      L.both_i(G.eq(c, c), G.same_values(own(xs, xs), t, G.rename(xs, t)), L.eq_refl(c), own_values(t, xs, e))
    case Con{G.Ref{+i}, +t}:
      L.both_i(G.linked(own(xs, xs), i, G.index(xs, i)), G.same_values(own(xs, xs), t, G.rename(xs, t)),
        own_linked(xs, xs, i, L.both_l(G.has(xs, i), G.inside(t, xs), e)),
        own_values(t, xs, L.both_r(G.has(xs, i), G.inside(t, xs), e)))

# Listed nodes have equal positions only if they are equal.
def index_eq.at(a: Bool, b: Bool, +i: Nat, +k: Nat, +x: Nat, +t: L.Nats(),
    +ha: {G.eq(i, x) == a : Bool}, +hb: {G.eq(k, x) == b : Bool},
    ei: L.Is(G.either(a, G.has(t, i))), ek: L.Is(G.either(b, G.has(t, k))),
    ih: @y: L.Is(G.has(t, i)) -> @z: L.Is(G.has(t, k))
      -> {G.eq(i, k) == G.eq(G.index(t, i), G.index(t, k)) : Bool})
  -> {G.eq(i, k) == G.eq(G.index.at(a, G.index(t, i)), G.index.at(b, G.index(t, k))) : Bool}:
  match a b:
    case False{} False{}:
      ih(ei, ek)
    case False{} True{}:
      %Equal.sym(Nat, k, x, L.eq_sound(k, x, hb)) : {G.eq(i, _) == False{} : Bool}
      ha
    case True{} False{}:
      %Equal.sym(Nat, i, x, L.eq_sound(i, x, ha)) : {G.eq(_, k) == False{} : Bool}
      L.same_false(G.eq(k, x), G.eq(x, k), L.eq_sym(k, x), hb)
    case True{} True{}:
      %Equal.sym(Nat, i, x, L.eq_sound(i, x, ha)) : {G.eq(_, k) == True{} : Bool}
      L.same_true(G.eq(k, x), G.eq(x, k), L.eq_sym(k, x), hb)

def index_eq(xs: L.Nats(), +i: Nat, +k: Nat, +ei: L.Is(G.has(xs, i)), +ek: L.Is(G.has(xs, k)))
  -> {G.eq(i, k) == G.eq(G.index(xs, i), G.index(xs, k)) : Bool}:
  match xs:
    case Nil{}:
      L.clash({G.eq(i, k) == True{} : Bool}, ei)
    case Con{+x, +t}:
      index_eq.at(G.eq(i, x), G.eq(k, x), i, k, x, t, {==}, {==}, ei, ek, y => z => index_eq(t, i, k, y, z))

# Every node of xs is listed in all.
def listed(xs: L.Nats(), +all: L.Nats()) -> Bool:
  match xs:
    case Nil{}:
      True{}
    case Con{x, t}:
      G.both(G.has(all, x), listed(t, all))

def listed_more(xs: L.Nats(), +y: Nat, +all: L.Nats(), +e: L.Is(listed(xs, all))) -> L.Is(listed(xs, y <> all)):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.has(y <> all, x), listed(t, y <> all),
        L.either_ir(G.eq(x, y), G.has(all, x), L.both_l(G.has(all, x), listed(t, all), e)),
        listed_more(t, y, all, L.both_r(G.has(all, x), listed(t, all), e)))

def listed_self(xs: L.Nats()) -> L.Is(listed(xs, xs)):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.has(x <> t, x), listed(t, x <> t), L.either_il(G.eq(x, x), G.has(t, x), L.eq_refl(x)),
        listed_more(t, x, t, listed_self(t)))

def own_fits(xs: L.Nats(), +all: L.Nats(), +i: Nat, +ei: L.Is(G.has(all, i)), +e: L.Is(listed(xs, all)))
  -> L.Is(G.fits(own(xs, all), i, G.index(all, i))):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.iff(G.eq(i, x), G.eq(G.index(all, i), G.index(all, x))), G.fits(own(t, all), i, G.index(all, i)),
        (%index_eq(all, i, x, ei, L.both_l(G.has(all, x), listed(t, all), e)) : L.Is(G.iff(G.eq(i, x), _))
        L.iff_refl(G.eq(i, x))),
        own_fits(t, all, i, ei, L.both_r(G.has(all, x), listed(t, all), e)))

def own_unique(xs: L.Nats(), +all: L.Nats(), +e: L.Is(listed(xs, all)))
  -> L.Is(G.one_to_one(own(xs, all), own(all, all))):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.fits(own(all, all), x, G.index(all, x)), G.one_to_one(own(t, all), own(all, all)),
        own_fits(all, all, x, L.both_l(G.has(all, x), listed(t, all), e), listed_self(all)),
        own_unique(t, all, L.both_r(G.has(all, x), listed(t, all), e)))

# Node i of g is, renamed, at the position of i in the renumbered graph.
def find_renamed.at(hit: Bool, +i: Nat, +x: Nat, +t: L.Nats(), +all: L.Nats(), +ns: List<&2, G.Node>,
    +h: {G.eq(i, x) == hit : Bool}, e: L.Is(G.either(hit, G.has(t, i))),
    ih: @y: L.Is(G.has(t, i)) -> {G.find(G.rename_nodes(t, all, ns), G.index(t, i))
      == Some{G.rename_node(all, G.find(ns, i))} : Maybe<&2, G.Node>})
  -> {G.find(G.rename_nodes(x <> t, all, ns), G.index.at(hit, G.index(t, i)))
      == Some{G.rename_node(all, G.find(ns, i))} : Maybe<&2, G.Node>}:
  match hit:
    case False{}:
      ih(e)
    case True{}:
      %L.eq_sound(i, x, h)
        : {Some{G.rename_node(all, G.find(ns, _))} == Some{G.rename_node(all, G.find(ns, i))} : Maybe<&2, G.Node>}
      {==}

def find_renamed(xs: L.Nats(), +all: L.Nats(), +ns: List<&2, G.Node>, +i: Nat, +e: L.Is(G.has(xs, i)))
  -> {G.find(G.rename_nodes(xs, all, ns), G.index(xs, i))
      == Some{G.rename_node(all, G.find(ns, i))} : Maybe<&2, G.Node>}:
  match xs:
    case Nil{}:
      L.clash({None{} == Some{G.rename_node(all, G.find(ns, i))} : Maybe<&2, G.Node>}, e)
    case Con{+x, +t}:
      find_renamed.at(G.eq(i, x), i, x, t, all, ns, {==}, e, y => find_renamed(t, all, ns, i, y))

def own_node(n: Maybe<&2, G.Node>, +xs: L.Nats(), +e: L.Is(G.node_inside(n, xs)))
  -> L.Is(G.same_node(own(xs, xs), n, Some{G.rename_node(xs, n)})):
  match n:
    case None{}:
      e
    case Some{G.Node{+l, +vs}}:
      L.both_i(G.eq(l, l), G.same_values(own(xs, xs), vs, G.rename(xs, vs)), L.eq_refl(l), own_values(vs, xs, e))

def own_nodes(xs: L.Nats(), +all: L.Nats(), +ns: List<&2, G.Node>, +e: L.Is(listed(xs, all)),
    +c: L.Is(G.nodes_inside(xs, all, ns)))
  -> L.Is(G.same_nodes(own(xs, all), own(all, all), ns, G.rename_nodes(all, all, ns))):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.same_node(own(all, all), G.find(ns, x), G.find(G.rename_nodes(all, all, ns), G.index(all, x))),
        G.same_nodes(own(t, all), own(all, all), ns, G.rename_nodes(all, all, ns)),
        (%Equal.sym(Maybe<&2, G.Node>, G.find(G.rename_nodes(all, all, ns), G.index(all, x)),
            Some{G.rename_node(all, G.find(ns, x))},
            find_renamed(all, all, ns, x, L.both_l(G.has(all, x), listed(t, all), e)))
          : L.Is(G.same_node(own(all, all), G.find(ns, x), _))
        own_node(G.find(ns, x), all, L.both_l(G.node_inside(G.find(ns, x), all), G.nodes_inside(t, all, ns), c))),
        own_nodes(t, all, ns, L.both_r(G.has(all, x), listed(t, all), e),
          L.both_r(G.node_inside(G.find(ns, x), all), G.nodes_inside(t, all, ns), c)))

def covers_distinct(+xs: L.Nats(), +g: G.Graph, e: L.Is(G.covers(xs, g))) -> L.Is(G.distinct(xs)):
  L.both_l(G.distinct(xs), G.both(G.inside(G.roots(g), xs), G.nodes_inside(xs, xs, G.nodes(g))), e)

def covers_roots(+xs: L.Nats(), +g: G.Graph, e: L.Is(G.covers(xs, g))) -> L.Is(G.inside(G.roots(g), xs)):
  L.both_l(G.inside(G.roots(g), xs), G.nodes_inside(xs, xs, G.nodes(g)),
    L.both_r(G.distinct(xs), G.both(G.inside(G.roots(g), xs), G.nodes_inside(xs, xs, G.nodes(g))), e))

def covers_nodes(+xs: L.Nats(), +g: G.Graph, e: L.Is(G.covers(xs, g)))
  -> L.Is(G.nodes_inside(xs, xs, G.nodes(g))):
  L.both_r(G.inside(G.roots(g), xs), G.nodes_inside(xs, xs, G.nodes(g)),
    L.both_r(G.distinct(xs), G.both(G.inside(G.roots(g), xs), G.nodes_inside(xs, xs, G.nodes(g))), e))

def iso_i(+m: C.Links(), +g: G.Graph, +h: G.Graph, r: L.Is(G.same_values(m, G.roots(g), G.roots(h))),
    o: L.Is(G.one_to_one(m, m)), s: L.Is(G.same_nodes(m, m, G.nodes(g), G.nodes(h))))
  -> L.Is(G.isomorphic(m, g, h)):
  L.both_i(G.same_values(m, G.roots(g), G.roots(h)),
    G.both(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h))), r,
    L.both_i(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h)), o, s))

def own_iso(+xs: L.Nats(), +g: G.Graph, +e: L.Is(G.covers(xs, g)))
  -> L.Is(G.isomorphic(own(xs, xs), g, G.renumber(xs, g))):
  iso_i(own(xs, xs), g, G.renumber(xs, g), own_values(G.roots(g), xs, covers_roots(xs, g, e)),
    own_unique(xs, xs, listed_self(xs)),
    own_nodes(xs, xs, G.nodes(g), listed_self(xs), covers_nodes(xs, g, e)))

# Part 2: two graphs with one common renumbering match each other, position by
# position.

def pairs(xs: L.Nats(), ys: L.Nats()) -> C.Links():
  match xs ys:
    case Nil{} _:
      Nil{}
    case Con{x, s} Nil{}:
      Nil{}
    case Con{x, s} Con{y, t}:
      G.Link{x, y} <> pairs(s, t)

def index_step(-a: Nat, -b: Nat, h: Bool, k: Bool, e: {G.index.at(h, a) == G.index.at(k, b) : Nat})
  -> {h == k : Bool}:
  match h k:
    case False{} False{}:
      {==}
    case False{} True{}:
      L.zero_not_succ({False{} == True{} : Bool}, a, Equal.sym(Nat, 1n+a, 0n, e))
    case True{} False{}:
      L.zero_not_succ({True{} == False{} : Bool}, b, e)
    case True{} True{}:
      {==}

def pairs_linked.at(h: Bool, k: Bool, +i: Nat, +j: Nat, +x: Nat, +y: Nat, +s: L.Nats(), +t: L.Nats(),
    +q: {h == k : Bool}, +hi: {G.eq(i, x) == h : Bool}, +hj: {G.eq(j, y) == k : Bool},
    ei: L.Is(G.either(h, G.has(s, i))), ej: L.Is(G.either(k, G.has(t, j))),
    e: {G.index.at(h, G.index(s, i)) == G.index.at(k, G.index(t, j)) : Nat},
    ih: @a: L.Is(G.has(s, i)) -> @b: L.Is(G.has(t, j)) -> @c: {G.index(s, i) == G.index(t, j) : Nat}
      -> L.Is(G.linked(pairs(s, t), i, j)))
  -> L.Is(G.either(G.both(G.eq(i, x), G.eq(j, y)), G.linked(pairs(s, t), i, j))):
  match h k:
    case False{} False{}:
      L.either_ir(G.both(G.eq(i, x), G.eq(j, y)), G.linked(pairs(s, t), i, j),
        ih(ei, ej, L.succ_inj(G.index(s, i), G.index(t, j), e)))
    case False{} True{}:
      L.clash(L.Is(G.either(G.both(G.eq(i, x), G.eq(j, y)), G.linked(pairs(s, t), i, j))), q)
    case True{} False{}:
      L.clash2(L.Is(G.either(G.both(G.eq(i, x), G.eq(j, y)), G.linked(pairs(s, t), i, j))), q)
    case True{} True{}:
      L.either_il(G.both(G.eq(i, x), G.eq(j, y)), G.linked(pairs(s, t), i, j),
        L.both_i(G.eq(i, x), G.eq(j, y), hi, hj))

def pairs_linked(xs: L.Nats(), ys: L.Nats(), +i: Nat, +j: Nat, +ei: L.Is(G.has(xs, i)), +ej: L.Is(G.has(ys, j)),
    +e: {G.index(xs, i) == G.index(ys, j) : Nat}) -> L.Is(G.linked(pairs(xs, ys), i, j)):
  match xs ys:
    case Nil{} ys:
      L.clash(L.Is(False{}), ei)
    case Con{x, s} Nil{}:
      L.clash(L.Is(False{}), ej)
    case Con{+x, +s} Con{+y, +t}:
      pairs_linked.at(G.eq(i, x), G.eq(j, y), i, j, x, y, s, t,
        index_step(G.index(s, i), G.index(t, j), G.eq(i, x), G.eq(j, y), e), {==}, {==}, ei, ej, e,
        a => b => c => pairs_linked(s, t, i, j, a, b, c))

def tag(v: G.Value) -> Nat:
  match v:
    case G.Null{}:
      0n
    case G.Prim{c}:
      1n
    case G.Ref{i}:
      2n

def payload(v: G.Value) -> Nat:
  match v:
    case G.Null{}:
      0n
    case G.Prim{c}:
      c
    case G.Ref{i}:
      i

def Vals() -> Data:
  List<&2, G.Value>

# Values of different kinds are different.
def tags_eq(-v: G.Value, -w: G.Value, -vt: Vals(), -wt: Vals(), e: {v <> vt == w <> wt : Vals()})
  -> {tag(v) == tag(w) : Nat}:
  Equal.cong(G.Value, Nat, tag, v, w, L.head_eq(G.Value, v, w, vt, wt, e))

def payload_eq(-v: G.Value, -w: G.Value, -vt: Vals(), -wt: Vals(), e: {v <> vt == w <> wt : Vals()})
  -> {payload(v) == payload(w) : Nat}:
  Equal.cong(G.Value, Nat, payload, v, w, L.head_eq(G.Value, v, w, vt, wt, e))

def kinds_differ(-P: Type, a: Nat, b: Nat, n: L.Not(G.eq(a, b)), e: {a == b : Nat}) -> P:
  L.clash3(P, G.eq(a, b), (%e : L.Is(G.eq(a, _)); L.eq_refl(a)), n)

def pairs_values(vs: Vals(), ws: Vals(), +xs: L.Nats(), +ys: L.Nats(), +a: L.Is(G.inside(vs, xs)),
    +b: L.Is(G.inside(ws, ys)), +e: {G.rename(xs, vs) == G.rename(ys, ws) : Vals()})
  -> L.Is(G.same_values(pairs(xs, ys), vs, ws)):
  match vs ws:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{G.Null{}, wt}:
      L.nil_not_con(G.Value, L.Is(False{}), G.Null{}, G.rename(ys, wt), e)
    case Nil{} Con{G.Prim{d}, wt}:
      L.nil_not_con(G.Value, L.Is(False{}), G.Prim{d}, G.rename(ys, wt), e)
    case Nil{} Con{G.Ref{j}, wt}:
      L.nil_not_con(G.Value, L.Is(False{}), G.Ref{G.index(ys, j)}, G.rename(ys, wt), e)
    case Con{G.Null{}, vt} Nil{}:
      L.con_not_nil(G.Value, L.Is(False{}), G.Null{}, G.rename(xs, vt), e)
    case Con{G.Prim{c}, vt} Nil{}:
      L.con_not_nil(G.Value, L.Is(False{}), G.Prim{c}, G.rename(xs, vt), e)
    case Con{G.Ref{i}, vt} Nil{}:
      L.con_not_nil(G.Value, L.Is(False{}), G.Ref{G.index(xs, i)}, G.rename(xs, vt), e)
    case Con{G.Null{}, +vt} Con{G.Null{}, +wt}:
      pairs_values(vt, wt, xs, ys, a, b, L.rest_eq(G.Value, G.Null{}, G.Null{}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Null{}, vt} Con{G.Prim{d}, wt}:
      kinds_differ(L.Is(False{}), 0n, 1n, {==}, tags_eq(G.Null{}, G.Prim{d}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Null{}, vt} Con{G.Ref{j}, wt}:
      kinds_differ(L.Is(False{}), 0n, 2n, {==},
        tags_eq(G.Null{}, G.Ref{G.index(ys, j)}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Prim{c}, vt} Con{G.Null{}, wt}:
      kinds_differ(L.Is(False{}), 1n, 0n, {==}, tags_eq(G.Prim{c}, G.Null{}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Prim{+c}, +vt} Con{G.Prim{+d}, +wt}:
      L.both_i(G.eq(c, d), G.same_values(pairs(xs, ys), vt, wt),
        (%payload_eq(G.Prim{c}, G.Prim{d}, G.rename(xs, vt), G.rename(ys, wt), e) : L.Is(G.eq(c, _))
        L.eq_refl(c)),
        pairs_values(vt, wt, xs, ys, a, b,
          L.rest_eq(G.Value, G.Prim{c}, G.Prim{d}, G.rename(xs, vt), G.rename(ys, wt), e)))
    case Con{G.Prim{c}, vt} Con{G.Ref{j}, wt}:
      kinds_differ(L.Is(False{}), 1n, 2n, {==},
        tags_eq(G.Prim{c}, G.Ref{G.index(ys, j)}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Ref{i}, vt} Con{G.Null{}, wt}:
      kinds_differ(L.Is(False{}), 2n, 0n, {==},
        tags_eq(G.Ref{G.index(xs, i)}, G.Null{}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Ref{i}, vt} Con{G.Prim{d}, wt}:
      kinds_differ(L.Is(False{}), 2n, 1n, {==},
        tags_eq(G.Ref{G.index(xs, i)}, G.Prim{d}, G.rename(xs, vt), G.rename(ys, wt), e))
    case Con{G.Ref{+i}, +vt} Con{G.Ref{+j}, +wt}:
      L.both_i(G.linked(pairs(xs, ys), i, j), G.same_values(pairs(xs, ys), vt, wt),
        pairs_linked(xs, ys, i, j, L.both_l(G.has(xs, i), G.inside(vt, xs), a),
          L.both_l(G.has(ys, j), G.inside(wt, ys), b),
          payload_eq(G.Ref{G.index(xs, i)}, G.Ref{G.index(ys, j)}, G.rename(xs, vt), G.rename(ys, wt), e)),
        pairs_values(vt, wt, xs, ys, L.both_r(G.has(xs, i), G.inside(vt, xs), a),
          L.both_r(G.has(ys, j), G.inside(wt, ys), b),
          L.rest_eq(G.Value, G.Ref{G.index(xs, i)}, G.Ref{G.index(ys, j)}, G.rename(xs, vt), G.rename(ys, wt), e)))

def label(n: G.Node) -> Nat:
  match n:
    case G.Node{l, vs}:
      l

def values(n: G.Node) -> Vals():
  match n:
    case G.Node{l, vs}:
      vs

def pairs_node(n: Maybe<&2, G.Node>, o: Maybe<&2, G.Node>, +xs: L.Nats(), +ys: L.Nats(),
    +a: L.Is(G.node_inside(n, xs)), +b: L.Is(G.node_inside(o, ys)),
    +e: {G.rename_node(xs, n) == G.rename_node(ys, o) : G.Node}) -> L.Is(G.same_node(pairs(xs, ys), n, o)):
  match n o:
    case None{} o:
      L.clash(L.Is(False{}), a)
    case Some{G.Node{k, vs}} None{}:
      L.clash(L.Is(False{}), b)
    case Some{G.Node{+k, +vs}} Some{G.Node{+l, +ws}}:
      L.both_i(G.eq(k, l), G.same_values(pairs(xs, ys), vs, ws),
        (%Equal.cong(G.Node, Nat, label, G.Node{k, G.rename(xs, vs)}, G.Node{l, G.rename(ys, ws)}, e)
          : L.Is(G.eq(k, _))
        L.eq_refl(k)),
        pairs_values(vs, ws, xs, ys, a, b,
          Equal.cong(G.Node, Vals(), values, G.Node{k, G.rename(xs, vs)}, G.Node{l, G.rename(ys, ws)}, e)))

def pairs_nodes(p: L.Nats(), q: L.Nats(), +xs: L.Nats(), +ys: L.Nats(), +ns: List<&2, G.Node>,
    +os: List<&2, G.Node>, +a: L.Is(G.nodes_inside(p, xs, ns)), +b: L.Is(G.nodes_inside(q, ys, os)),
    +e: {G.rename_nodes(p, xs, ns) == G.rename_nodes(q, ys, os) : List<&2, G.Node>})
  -> L.Is(G.same_nodes(pairs(p, q), pairs(xs, ys), ns, os)):
  match p q:
    case Nil{} q:
      {==}
    case Con{i, s} Nil{}:
      {==}
    case Con{+i, +s} Con{+j, +t}:
      L.both_i(G.same_node(pairs(xs, ys), G.find(ns, i), G.find(os, j)), G.same_nodes(pairs(s, t), pairs(xs, ys), ns, os),
        pairs_node(G.find(ns, i), G.find(os, j), xs, ys,
          L.both_l(G.node_inside(G.find(ns, i), xs), G.nodes_inside(s, xs, ns), a),
          L.both_l(G.node_inside(G.find(os, j), ys), G.nodes_inside(t, ys, os), b),
          L.head_eq(G.Node, G.rename_node(xs, G.find(ns, i)), G.rename_node(ys, G.find(os, j)),
            G.rename_nodes(s, xs, ns), G.rename_nodes(t, ys, os), e)),
        pairs_nodes(s, t, xs, ys, ns, os,
          L.both_r(G.node_inside(G.find(ns, i), xs), G.nodes_inside(s, xs, ns), a),
          L.both_r(G.node_inside(G.find(os, j), ys), G.nodes_inside(t, ys, os), b),
          L.rest_eq(G.Node, G.rename_node(xs, G.find(ns, i)), G.rename_node(ys, G.find(os, j)),
            G.rename_nodes(s, xs, ns), G.rename_nodes(t, ys, os), e)))

def iff_both(-a: Bool, -b: Bool, ea: L.Not(a), eb: L.Not(b)) -> L.Is(G.iff(a, b)):
  %Equal.sym(Bool, a, False{}, ea) : L.Is(G.iff(_, b))
  %Equal.sym(Bool, b, False{}, eb) : L.Is(G.iff(False{}, _))
  {==}

def iff_yes(-a: Bool, -b: Bool, ea: L.Is(a), eb: L.Is(b)) -> L.Is(G.iff(a, b)):
  %Equal.sym(Bool, a, True{}, ea) : L.Is(G.iff(_, b))
  %Equal.sym(Bool, b, True{}, eb) : L.Is(G.iff(True{}, _))
  {==}

def absent_fits(xs: L.Nats(), ys: L.Nats(), +i: Nat, +j: Nat, +a: L.Not(G.has(xs, i)), +b: L.Not(G.has(ys, j)))
  -> L.Is(G.fits(pairs(xs, ys), i, j)):
  match xs ys:
    case Nil{} ys:
      {==}
    case Con{x, s} Nil{}:
      {==}
    case Con{+x, +s} Con{+y, +t}:
      L.both_i(G.iff(G.eq(i, x), G.eq(j, y)), G.fits(pairs(s, t), i, j),
        iff_both(G.eq(i, x), G.eq(j, y), L.either_l(G.eq(i, x), G.has(s, i), a), L.either_l(G.eq(j, y), G.has(t, j), b)),
        absent_fits(s, t, i, j, L.either_r(G.eq(i, x), G.has(s, i), a), L.either_r(G.eq(j, y), G.has(t, j), b)))

# A new pair of unlisted nodes keeps the matching one-to-one.
def unique_more(xs: L.Nats(), ys: L.Nats(), +i: Nat, +j: Nat, +m: C.Links(), +a: L.Not(G.has(xs, i)),
    +b: L.Not(G.has(ys, j)), +e: L.Is(G.one_to_one(pairs(xs, ys), m)))
  -> L.Is(G.one_to_one(pairs(xs, ys), G.Link{i, j} <> m)):
  match xs ys:
    case Nil{} ys:
      {==}
    case Con{x, s} Nil{}:
      {==}
    case Con{+x, +s} Con{+y, +t}:
      L.both_i(G.both(G.iff(G.eq(x, i), G.eq(y, j)), G.fits(m, x, y)),
        G.one_to_one(pairs(s, t), G.Link{i, j} <> m),
        L.both_i(G.iff(G.eq(x, i), G.eq(y, j)), G.fits(m, x, y),
          iff_both(G.eq(x, i), G.eq(y, j),
            L.same_false(G.eq(i, x), G.eq(x, i), L.eq_sym(i, x), L.either_l(G.eq(i, x), G.has(s, i), a)),
            L.same_false(G.eq(j, y), G.eq(y, j), L.eq_sym(j, y), L.either_l(G.eq(j, y), G.has(t, j), b))),
          L.both_l(G.fits(m, x, y), G.one_to_one(pairs(s, t), m), e)),
        unique_more(s, t, i, j, m, L.either_r(G.eq(i, x), G.has(s, i), a), L.either_r(G.eq(j, y), G.has(t, j), b),
          L.both_r(G.fits(m, x, y), G.one_to_one(pairs(s, t), m), e)))

def head_new(+x: Nat, +t: L.Nats(), d: L.Is(G.distinct(x <> t))) -> L.Not(G.has(t, x)):
  L.not_not(G.has(t, x), L.both_l(Bool.not(G.has(t, x)), G.distinct(t), d))

def pairs_unique(xs: L.Nats(), ys: L.Nats(), +a: L.Is(G.distinct(xs)), +b: L.Is(G.distinct(ys)))
  -> L.Is(G.one_to_one(pairs(xs, ys), pairs(xs, ys))):
  match xs ys:
    case Nil{} ys:
      {==}
    case Con{x, s} Nil{}:
      {==}
    case Con{+x, +s} Con{+y, +t}:
      L.both_i(G.both(G.iff(G.eq(x, x), G.eq(y, y)), G.fits(pairs(s, t), x, y)),
        G.one_to_one(pairs(s, t), G.Link{x, y} <> pairs(s, t)),
        L.both_i(G.iff(G.eq(x, x), G.eq(y, y)), G.fits(pairs(s, t), x, y),
          iff_yes(G.eq(x, x), G.eq(y, y), L.eq_refl(x), L.eq_refl(y)),
          absent_fits(s, t, x, y, head_new(x, s, a), head_new(y, t, b))),
        unique_more(s, t, x, y, pairs(s, t), head_new(x, s, a), head_new(y, t, b),
          pairs_unique(s, t, L.both_r(Bool.not(G.has(s, x)), G.distinct(s), a),
            L.both_r(Bool.not(G.has(t, y)), G.distinct(t), b))))

def common_iso(+xs: L.Nats(), +ys: L.Nats(), +g: G.Graph, +h: G.Graph, +a: L.Is(G.covers(xs, g)),
    +b: L.Is(G.covers(ys, h)), +e: {G.renumber(xs, g) == G.renumber(ys, h) : G.Graph})
  -> L.Is(G.isomorphic(pairs(xs, ys), g, h)):
  iso_i(pairs(xs, ys), g, h,
    pairs_values(G.roots(g), G.roots(h), xs, ys, covers_roots(xs, g, a), covers_roots(ys, h, b),
      Equal.cong(G.Graph, Vals(), G.roots, G.renumber(xs, g), G.renumber(ys, h), e)),
    pairs_unique(xs, ys, covers_distinct(xs, g, a), covers_distinct(ys, h, b)),
    pairs_nodes(xs, ys, xs, ys, G.nodes(g), G.nodes(h), covers_nodes(xs, g, a), covers_nodes(ys, h, b),
      Equal.cong(G.Graph, List<&2, G.Node>, G.nodes, G.renumber(xs, g), G.renumber(ys, h), e)))
