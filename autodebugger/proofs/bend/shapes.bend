import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./canonical.bend as C
import ./covering.bend as V
import ./matching.bend as M
import ./program.bend as P

# Consequences of the canonical form used by the replay proofs.

# The matching pairs the two breadth-first orders position by position.
def form_shape(+g: G.Graph, +h: G.Graph, +wg: L.Is(G.well_formed(g)), +wh: L.Is(G.well_formed(h)),
    +same: {G.canonical(g) == G.canonical(h) : G.Graph})
  -> L.Is(G.isomorphic(M.pairs(G.order(g), G.order(h)), g, h)):
  M.common_iso(G.order(g), G.order(h), g, h, V.order_covers(g, wg), V.order_covers(h, wh), same)

def same_shape(+g: G.Graph, +h: G.Graph, +wg: L.Is(G.well_formed(g)), +wh: L.Is(G.well_formed(h)),
    +same: {G.canonical(g) == G.canonical(h) : G.Graph}) -> P.SameShape(g, h):
  (M.pairs(G.order(g), G.order(h)), form_shape(g, h, wg, wh, same))

# A canonical graph is well formed.
def index_below.at(hit: Bool, -i: Nat, +t: L.Nats(), +n: Nat, e: L.Is(G.either(hit, G.has(t, i))),
    ih: @x: L.Is(G.has(t, i)) -> L.Is(G.lt(n, G.size(Nat, t)))) -> L.Is(G.lt(G.index.at(hit, n), 1n+G.size(Nat, t))):
  match hit:
    case False{}:
      ih(e)
    case True{}:
      {==}

def index_below(xs: L.Nats(), +i: Nat, e: L.Is(G.has(xs, i))) -> L.Is(G.lt(G.index(xs, i), G.size(Nat, xs))):
  match xs:
    case Nil{}:
      e
    case Con{+x, +t}:
      index_below.at(G.eq(i, x), i, t, G.index(t, i), e, y => index_below(t, i, y))

def rename_bounded(vs: P.Vals(), +xs: L.Nats(), +e: L.Is(G.inside(vs, xs)))
  -> L.Is(G.bounded(G.rename(xs, vs), G.size(Nat, xs))):
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, t}:
      rename_bounded(t, xs, e)
    case Con{G.Prim{c}, t}:
      rename_bounded(t, xs, e)
    case Con{G.Ref{+i}, +t}:
      L.both_i(G.lt(G.index(xs, i), G.size(Nat, xs)), G.bounded(G.rename(xs, t), G.size(Nat, xs)),
        index_below(xs, i, L.both_l(G.has(xs, i), G.inside(t, xs), e)),
        rename_bounded(t, xs, L.both_r(G.has(xs, i), G.inside(t, xs), e)))

def rename_node_bounded(n: Maybe<&2, G.Node>, +xs: L.Nats(), +t: P.Heap(), e: L.Is(G.node_inside(n, xs)),
    b: L.Is(G.bounded_nodes(t, G.size(Nat, xs)))) -> L.Is(G.bounded_nodes(G.rename_node(xs, n) <> t, G.size(Nat, xs))):
  match n:
    case None{}:
      b
    case Some{G.Node{l, +vs}}:
      L.both_i(G.bounded(G.rename(xs, vs), G.size(Nat, xs)), G.bounded_nodes(t, G.size(Nat, xs)), rename_bounded(vs, xs, e), b)

def rename_nodes_bounded(p: L.Nats(), +xs: L.Nats(), +ns: P.Heap(), +e: L.Is(G.nodes_inside(p, xs, ns)))
  -> L.Is(G.bounded_nodes(G.rename_nodes(p, xs, ns), G.size(Nat, xs))):
  match p:
    case Nil{}:
      {==}
    case Con{+i, +t}:
      rename_node_bounded(G.find(ns, i), xs, G.rename_nodes(t, xs, ns),
        L.both_l(G.node_inside(G.find(ns, i), xs), G.nodes_inside(t, xs, ns), e),
        rename_nodes_bounded(t, xs, ns, L.both_r(G.node_inside(G.find(ns, i), xs), G.nodes_inside(t, xs, ns), e)))

def rename_nodes_size(p: L.Nats(), -xs: L.Nats(), -ns: P.Heap())
  -> {G.size(G.Node, G.rename_nodes(p, xs, ns)) == G.size(Nat, p) : Nat}:
  match p:
    case Nil{}:
      {==}
    case Con{i, +t}:
      Equal.cong(Nat, Nat, x => 1n+x, G.size(G.Node, G.rename_nodes(t, xs, ns)), G.size(Nat, t), rename_nodes_size(t, xs, ns))

def canonical_wf(+g: G.Graph, +w: L.Is(G.well_formed(g))) -> L.Is(G.well_formed(G.canonical(g))):
  +xs = G.order(g)
  +c = V.order_covers(g, w)
  %Equal.sym(Nat, G.size(G.Node, G.rename_nodes(xs, xs, G.nodes(g))), G.size(Nat, xs), rename_nodes_size(xs, xs, G.nodes(g)))
    : L.Is(G.both(G.bounded(G.rename(xs, G.roots(g)), _), G.bounded_nodes(G.rename_nodes(xs, xs, G.nodes(g)), _)))
  L.both_i(G.bounded(G.rename(xs, G.roots(g)), G.size(Nat, xs)),
    G.bounded_nodes(G.rename_nodes(xs, xs, G.nodes(g)), G.size(Nat, xs)),
    rename_bounded(G.roots(g), xs, M.covers_roots(xs, g, c)),
    rename_nodes_bounded(xs, xs, G.nodes(g), M.covers_nodes(xs, g, c)))
