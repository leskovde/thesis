import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./canonical.bend as C
import ./covering.bend as V
import ./matching.bend as M
import ./program.bend as P
import ./moving.bend as W

# Snapshots leave out what an object that cannot be saved holds.

def Found() -> Data:
  Maybe<&2, G.Node>

def strip_found(n: Found()) -> Found():
  match n:
    case None{}:
      None{}
    case Some{x}:
      Some{P.strip_node(x)}

def find_strip(h: P.Heap(), i: Nat) -> {G.find(P.strip(h), i) == strip_found(G.find(h, i)) : Found()}:
  match h i:
    case Nil{} i:
      {==}
    case Con{n, t} 0n:
      {==}
    case Con{n, t} 1n+p:
      find_strip(t, p)

def size_strip(h: P.Heap()) -> {G.size(G.Node, P.strip(h)) == G.size(G.Node, h) : Nat}:
  match h:
    case Nil{}:
      {==}
    case Con{n, t}:
      Equal.cong(Nat, Nat, x => 1n+x, G.size(G.Node, P.strip(t)), G.size(G.Node, t), size_strip(t))

# Matched heaps stay matched
# --------------------------

def node_strip(+m: C.Links(), a: Found(), b: Found(), +e: L.Is(G.same_node(m, a, b)))
  -> L.Is(G.same_node(m, strip_found(a), strip_found(b))):
  match a b:
    case None{} b:
      L.clash(L.Is(False{}), e)
    case Some{G.Node{0n, vs}} None{}:
      e
    case Some{G.Node{1n+k, vs}} None{}:
      e
    case Some{G.Node{0n, vs}} Some{G.Node{0n, ws}}:
      {==}
    case Some{G.Node{0n, vs}} Some{G.Node{1n+l, ws}}:
      e
    case Some{G.Node{1n+k, vs}} Some{G.Node{0n, ws}}:
      e
    case Some{G.Node{1n+k, vs}} Some{G.Node{1n+l, ws}}:
      e

def nodes_strip(todo: C.Links(), +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +e: L.Is(G.same_nodes(todo, m, h, k)))
  -> L.Is(G.same_nodes(todo, m, P.strip(h), P.strip(k))):
  match todo:
    case Nil{}:
      {==}
    case Con{G.Link{+i, +j}, +t}:
      L.both_i(G.same_node(m, G.find(P.strip(h), i), G.find(P.strip(k), j)), G.same_nodes(t, m, P.strip(h), P.strip(k)),
        (%Equal.sym(Found(), G.find(P.strip(h), i), strip_found(G.find(h, i)), find_strip(h, i))
          : L.Is(G.same_node(m, _, G.find(P.strip(k), j)))
        %Equal.sym(Found(), G.find(P.strip(k), j), strip_found(G.find(k, j)), find_strip(k, j))
          : L.Is(G.same_node(m, strip_found(G.find(h, i)), _))
        node_strip(m, G.find(h, i), G.find(k, j), L.both_l(G.same_node(m, G.find(h, i), G.find(k, j)), G.same_nodes(t, m, h, k), e))),
        nodes_strip(t, m, h, k, L.both_r(G.same_node(m, G.find(h, i), G.find(k, j)), G.same_nodes(t, m, h, k), e)))

def strip_near(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +e: L.Is(W.near(m, h, k))) -> L.Is(W.near(m, P.strip(h), P.strip(k))):
  L.both_i(G.one_to_one(m, m), G.same_nodes(m, m, P.strip(h), P.strip(k)), W.near_unique(m, h, k, e),
    nodes_strip(m, m, h, k, W.near_nodes(m, h, k, e)))

# No dangling references
# ----------------------

def bounded_strip(h: P.Heap(), +n: Nat, +e: L.Is(G.bounded_nodes(h, n))) -> L.Is(G.bounded_nodes(P.strip(h), n)):
  match h:
    case Nil{}:
      {==}
    case Con{G.Node{0n, +vs}, +t}:
      bounded_strip(t, n, L.both_r(G.bounded(vs, n), G.bounded_nodes(t, n), e))
    case Con{G.Node{1n+l, +vs}, +t}:
      L.both_i(G.bounded(vs, n), G.bounded_nodes(P.strip(t), n), L.both_l(G.bounded(vs, n), G.bounded_nodes(t, n), e),
        bounded_strip(t, n, L.both_r(G.bounded(vs, n), G.bounded_nodes(t, n), e)))

def strip_wf(+h: P.Heap(), +vs: P.Vals(), +w: L.Is(G.well_formed(G.Graph{h, vs}))) -> L.Is(G.well_formed(G.Graph{P.strip(h), vs})):
  +n = G.size(G.Node, h)
  %Equal.sym(Nat, G.size(G.Node, P.strip(h)), n, size_strip(h)) : L.Is(G.both(G.bounded(vs, _), G.bounded_nodes(P.strip(h), _)))
  L.both_i(G.bounded(vs, n), G.bounded_nodes(P.strip(h), n), L.both_l(G.bounded(vs, n), G.bounded_nodes(h, n), w),
    bounded_strip(h, n, L.both_r(G.bounded(vs, n), G.bounded_nodes(h, n), w)))

# Nothing lost
# ------------

# An object that is in a snapshot without losses can be saved.
def node_unstrip(+m: C.Links(), +xs: L.Nats(), a: Found(), b: Found(), -t: P.Heap(), +e: L.Is(G.same_node(m, strip_found(a), b)),
    +n: L.Is(P.lossless(G.rename_node(xs, strip_found(a)) <> t))) -> L.Is(G.same_node(m, a, b)):
  match a b:
    case None{} b:
      e
    case Some{G.Node{0n, vs}} b:
      L.clash(L.Is(G.same_node(m, Some{G.Node{0n, vs}}, b)), n)
    case Some{G.Node{1n+k, vs}} None{}:
      e
    case Some{G.Node{1n+k, vs}} Some{G.Node{l, ws}}:
      e

def lossless_rest(n: G.Node, t: P.Heap(), e: L.Is(P.lossless(n <> t))) -> L.Is(P.lossless(t)):
  match n:
    case G.Node{0n, vs}:
      L.clash(L.Is(P.lossless(t)), e)
    case G.Node{1n+l, vs}:
      e

def nodes_unstrip(xs: L.Nats(), +all: L.Nats(), +m: C.Links(), +h: P.Heap(), +k: P.Heap(),
    +e: L.Is(G.same_nodes(M.own(xs, all), m, P.strip(h), k)), +n: L.Is(P.lossless(G.rename_nodes(xs, all, P.strip(h)))))
  -> L.Is(G.same_nodes(M.own(xs, all), m, h, k)):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      +a = G.same_node(m, G.find(P.strip(h), x), G.find(k, G.index(all, x)))
      +b = G.same_nodes(M.own(t, all), m, P.strip(h), k)
      +q = find_strip(h, x)
      L.both_i(G.same_node(m, G.find(h, x), G.find(k, G.index(all, x))), G.same_nodes(M.own(t, all), m, h, k),
        node_unstrip(m, all, G.find(h, x), G.find(k, G.index(all, x)), G.rename_nodes(t, all, P.strip(h)),
          (%q : L.Is(G.same_node(m, _, G.find(k, G.index(all, x)))); L.both_l(a, b, e)),
          (%q : L.Is(P.lossless(G.rename_node(all, _) <> G.rename_nodes(t, all, P.strip(h)))); n)),
        nodes_unstrip(t, all, m, h, k, L.both_r(a, b, e),
          lossless_rest(G.rename_node(all, G.find(P.strip(h), x)), G.rename_nodes(t, all, P.strip(h)), n)))

# A snapshot without losses is the canonical form of the real state.
def capture_true(+h: P.Heap(), +vs: P.Vals(), +w: L.Is(G.well_formed(G.Graph{h, vs})), +n: L.Is(P.lossless_graph(P.capture(h, vs))))
  -> {P.capture(h, vs) == G.canonical(G.Graph{h, vs}) : G.Graph}:
  +g = {G.Graph{P.strip(h), vs} : G.Graph}
  +o = G.order(g)
  +m = M.own(o, o)
  +c = G.canonical(g)
  +i = M.own_iso(o, g, V.order_covers(g, strip_wf(h, vs, w)))
  Equal.sym(G.Graph, G.canonical(G.Graph{h, vs}), P.capture(h, vs),
    Equal.trans(G.Graph, G.canonical(G.Graph{h, vs}), G.canonical(c), c,
      C.same_shape(m, G.Graph{h, vs}, c, M.iso_i(m, G.Graph{h, vs}, c, C.iso_roots(m, g, c, i), C.iso_unique(m, g, c, i),
        nodes_unstrip(o, o, m, h, G.nodes(c), C.iso_nodes(m, g, c, i), n))),
      Equal.sym(G.Graph, c, G.canonical(c), C.same_shape(m, g, c, i))))

# A snapshot of a snapshot
# ------------------------

def strip_twice(n: Found(), -xs: L.Nats()) -> {P.strip_node(G.rename_node(xs, strip_found(n))) == G.rename_node(xs, strip_found(n)) : G.Node}:
  match n:
    case None{}:
      {==}
    case Some{G.Node{0n, vs}}:
      {==}
    case Some{G.Node{1n+l, vs}}:
      {==}

def strip_renamed(todo: L.Nats(), +xs: L.Nats(), +h: P.Heap())
  -> {P.strip(G.rename_nodes(todo, xs, P.strip(h))) == G.rename_nodes(todo, xs, P.strip(h)) : P.Heap()}:
  match todo:
    case Nil{}:
      {==}
    case Con{+i, +t}:
      +rest = G.rename_nodes(t, xs, P.strip(h))
      L.cons2(G.Node, P.strip_node(G.rename_node(xs, G.find(P.strip(h), i))), G.rename_node(xs, G.find(P.strip(h), i)), P.strip(rest), rest,
        (%Equal.sym(Found(), G.find(P.strip(h), i), strip_found(G.find(h, i)), find_strip(h, i))
          : {P.strip_node(G.rename_node(xs, _)) == G.rename_node(xs, _) : G.Node}
        strip_twice(G.find(h, i), xs)),
        strip_renamed(t, xs, h))

def capture_canonical(+h: P.Heap(), +vs: P.Vals(), +w: L.Is(G.well_formed(G.Graph{h, vs})))
  -> {G.canonical(P.capture(h, vs)) == P.capture(h, vs) : G.Graph}:
  +g = {G.Graph{P.strip(h), vs} : G.Graph}
  +o = G.order(g)
  Equal.sym(G.Graph, G.canonical(g), G.canonical(G.canonical(g)),
    C.same_shape(M.own(o, o), g, G.canonical(g), M.own_iso(o, g, V.order_covers(g, strip_wf(h, vs, w)))))

def capture_twice(+h: P.Heap(), +vs: P.Vals(), +w: L.Is(G.well_formed(G.Graph{h, vs})))
  -> {P.capture(G.nodes(P.capture(h, vs)), G.roots(P.capture(h, vs))) == P.capture(h, vs) : G.Graph}:
  +g = {G.Graph{P.strip(h), vs} : G.Graph}
  +o = G.order(g)
  %Equal.sym(P.Heap(), P.strip(G.rename_nodes(o, o, P.strip(h))), G.rename_nodes(o, o, P.strip(h)), strip_renamed(o, o, h))
    : {G.canonical(G.Graph{_, G.rename(o, vs)}) == P.capture(h, vs) : G.Graph}
  capture_canonical(h, vs, w)
