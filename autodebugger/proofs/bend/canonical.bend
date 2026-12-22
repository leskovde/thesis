import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./fuel.bend as F

# Proofs about the canonical form.
#
# Part 1: walking two graphs that have the same shape discovers matched nodes
# in the same order, so their canonical forms are equal.

def Links() -> Data:
  List<&2, G.Link>

# Pointwise matched, and equally long.
def linked_all(+m: Links(), xs: L.Nats(), ys: L.Nats()) -> Bool:
  match xs ys:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{j, t}:
      False{}
    case Con{i, s} Nil{}:
      False{}
    case Con{i, s} Con{j, t}:
      G.both(G.linked(m, i, j), linked_all(m, s, t))

def linked_join(+m: Links(), a: L.Nats(), b: L.Nats(), +x: L.Nats(), +y: L.Nats(),
    +e: L.Is(linked_all(m, a, b)), +f: L.Is(linked_all(m, x, y)))
  -> L.Is(linked_all(m, G.join(Nat, a, x), G.join(Nat, b, y))):
  match a b:
    case Nil{} Nil{}:
      f
    case Nil{} Con{j, t}:
      L.clash(L.Is(linked_all(m, x, j <> G.join(Nat, t, y))), e)
    case Con{i, s} Nil{}:
      L.clash(L.Is(linked_all(m, i <> G.join(Nat, s, x), y)), e)
    case Con{+i, +s} Con{+j, +t}:
      L.both_i(G.linked(m, i, j), linked_all(m, G.join(Nat, s, x), G.join(Nat, t, y)),
        L.both_l(G.linked(m, i, j), linked_all(m, s, t), e),
        linked_join(m, s, t, x, y, L.both_r(G.linked(m, i, j), linked_all(m, s, t), e), f))

def linked_one(+m: Links(), +i: Nat, +j: Nat, e: L.Is(G.linked(m, i, j)))
  -> L.Is(linked_all(m, [i], [j])):
  L.both_i(G.linked(m, i, j), True{}, e, {==})

# Two pairs of a one-to-one matching agree on whether they start at the same
# node and on whether they end at the same node.
def fit_linked.at(hit: Bool, +i: Nat, +j: Nat, +k: Nat, +l: Nat, +a: Nat, +b: Nat, +t: Links(),
    +h: {G.both(G.eq(k, a), G.eq(l, b)) == hit : Bool},
    f: L.Is(G.iff(G.eq(i, a), G.eq(j, b))),
    e: L.Is(G.either(hit, G.linked(t, k, l))),
    ih: @x: L.Is(G.linked(t, k, l)) -> {G.eq(i, k) == G.eq(j, l) : Bool})
  -> {G.eq(i, k) == G.eq(j, l) : Bool}:
  match hit:
    case False{}:
      ih(e)
    case True{}:
      %Equal.sym(Nat, k, a, L.eq_sound(k, a, L.both_l(G.eq(k, a), G.eq(l, b), h)))
        : {G.eq(i, _) == G.eq(j, l) : Bool}
      %Equal.sym(Nat, l, b, L.eq_sound(l, b, L.both_r(G.eq(k, a), G.eq(l, b), h)))
        : {G.eq(i, a) == G.eq(j, _) : Bool}
      L.iff_eq(G.eq(i, a), G.eq(j, b), f)

def fit_linked(m: Links(), +i: Nat, +j: Nat, +k: Nat, +l: Nat,
    +f: L.Is(G.fits(m, i, j)), e: L.Is(G.linked(m, k, l))) -> {G.eq(i, k) == G.eq(j, l) : Bool}:
  match m:
    case Nil{}:
      L.clash({G.eq(i, k) == G.eq(j, l) : Bool}, e)
    case Con{G.Link{+a, +b}, +t}:
      fit_linked.at(G.both(G.eq(k, a), G.eq(l, b)), i, j, k, l, a, b, t, {==},
        L.both_l(G.iff(G.eq(i, a), G.eq(j, b)), G.fits(t, i, j), f), e,
        x => fit_linked(t, i, j, k, l,
          L.both_r(G.iff(G.eq(i, a), G.eq(j, b)), G.fits(t, i, j), f), x))

def linked_fits.at(hit: Bool, +m: Links(), +i: Nat, +j: Nat, +a: Nat, +b: Nat, +t: Links(),
    +h: {G.both(G.eq(i, a), G.eq(j, b)) == hit : Bool},
    f: L.Is(G.fits(m, a, b)),
    e: L.Is(G.either(hit, G.linked(t, i, j))),
    ih: @x: L.Is(G.linked(t, i, j)) -> L.Is(G.fits(m, i, j))) -> L.Is(G.fits(m, i, j)):
  match hit:
    case False{}:
      ih(e)
    case True{}:
      %Equal.sym(Nat, i, a, L.eq_sound(i, a, L.both_l(G.eq(i, a), G.eq(j, b), h)))
        : L.Is(G.fits(m, _, j))
      %Equal.sym(Nat, j, b, L.eq_sound(j, b, L.both_r(G.eq(i, a), G.eq(j, b), h)))
        : L.Is(G.fits(m, a, _))
      f

# In a one-to-one matching every pair is compatible with the whole.
def linked_fits(todo: Links(), +m: Links(), +i: Nat, +j: Nat, +o: L.Is(G.one_to_one(todo, m)),
    e: L.Is(G.linked(todo, i, j))) -> L.Is(G.fits(m, i, j)):
  match todo:
    case Nil{}:
      L.clash(L.Is(G.fits(m, i, j)), e)
    case Con{G.Link{+a, +b}, +t}:
      linked_fits.at(G.both(G.eq(i, a), G.eq(j, b)), m, i, j, a, b, t, {==},
        L.both_l(G.fits(m, a, b), G.one_to_one(t, m), o), e,
        x => linked_fits(t, m, i, j, L.both_r(G.fits(m, a, b), G.one_to_one(t, m), o), x))

# So matched nodes are found, or missing, at the same place of matched lists.
def same_place(+m: Links(), +i: Nat, +j: Nat, xs: L.Nats(), ys: L.Nats(),
    +f: L.Is(G.fits(m, i, j)), +e: L.Is(linked_all(m, xs, ys)))
  -> {G.index(xs, i) == G.index(ys, j) : Nat}:
  match xs ys:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{l, t}:
      L.clash({0n == G.index(l <> t, j) : Nat}, e)
    case Con{k, s} Nil{}:
      L.clash({G.index(k <> s, i) == 0n : Nat}, e)
    case Con{+k, +s} Con{+l, +t}:
      %fit_linked(m, i, j, k, l, f, L.both_l(G.linked(m, k, l), linked_all(m, s, t), e))
        : {G.index.at(G.eq(i, k), G.index(s, i)) == G.index.at(_, G.index(t, j)) : Nat}
      %same_place(m, i, j, s, t, f, L.both_r(G.linked(m, k, l), linked_all(m, s, t), e))
        : {G.index.at(G.eq(i, k), G.index(s, i)) == G.index.at(G.eq(i, k), _) : Nat}
      {==}

def same_has(+m: Links(), +i: Nat, +j: Nat, xs: L.Nats(), ys: L.Nats(),
    +f: L.Is(G.fits(m, i, j)), +e: L.Is(linked_all(m, xs, ys)))
  -> {G.has(xs, i) == G.has(ys, j) : Bool}:
  match xs ys:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{l, t}:
      L.clash({False{} == G.has(l <> t, j) : Bool}, e)
    case Con{k, s} Nil{}:
      L.clash({G.has(k <> s, i) == False{} : Bool}, e)
    case Con{+k, +s} Con{+l, +t}:
      %fit_linked(m, i, j, k, l, f, L.both_l(G.linked(m, k, l), linked_all(m, s, t), e))
        : {G.either(G.eq(i, k), G.has(s, i)) == G.either(_, G.has(t, j)) : Bool}
      %same_has(m, i, j, s, t, f, L.both_r(G.linked(m, k, l), linked_all(m, s, t), e))
        : {G.either(G.eq(i, k), G.has(s, i)) == G.either(G.eq(i, k), _) : Bool}
      {==}

# Matched values discover matched nodes.
def discover_linked.step(hit: Bool, +m: Links(), +i: Nat, +j: Nat, +xs: L.Nats(), +ys: L.Nats(),
    +vt: List<&2, G.Value>, +wt: List<&2, G.Value>,
    +l: L.Is(G.linked(m, i, j)), +e: L.Is(linked_all(m, xs, ys)),
    ih: @+a: L.Nats() -> @+b: L.Nats() -> @x: L.Is(linked_all(m, a, b))
      -> L.Is(linked_all(m, G.discover(vt, a), G.discover(wt, b))))
  -> L.Is(linked_all(m, G.discover.step(hit, i, xs, s => G.discover(vt, s)),
        G.discover.step(hit, j, ys, s => G.discover(wt, s)))):
  match hit:
    case False{}:
      L.both_i(G.linked(m, i, j),
        linked_all(m, G.discover(vt, G.join(Nat, xs, [i])), G.discover(wt, G.join(Nat, ys, [j]))), l,
        ih(G.join(Nat, xs, [i]), G.join(Nat, ys, [j]),
          linked_join(m, xs, ys, [i], [j], e, linked_one(m, i, j, l))))
    case True{}:
      ih(xs, ys, e)

def discover_linked(+m: Links(), vs: List<&2, G.Value>, ws: List<&2, G.Value>,
    +xs: L.Nats(), +ys: L.Nats(), +o: L.Is(G.one_to_one(m, m)),
    +s: L.Is(G.same_values(m, vs, ws)), +e: L.Is(linked_all(m, xs, ys)))
  -> L.Is(linked_all(m, G.discover(vs, xs), G.discover(ws, ys))):
  match vs ws:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{w, wt}:
      L.clash(L.Is(linked_all(m, Nil{}, G.discover(w <> wt, ys))), s)
    case Con{v, vt} Nil{}:
      L.clash(L.Is(linked_all(m, G.discover(v <> vt, xs), Nil{})), s)
    case Con{G.Null{}, +vt} Con{G.Null{}, +wt}:
      discover_linked(m, vt, wt, xs, ys, o, s, e)
    case Con{G.Null{}, +vt} Con{G.Prim{d}, +wt}:
      L.clash(L.Is(linked_all(m, G.discover(vt, xs), G.discover(wt, ys))), s)
    case Con{G.Null{}, +vt} Con{G.Ref{j}, +wt}:
      L.clash(L.Is(linked_all(m, G.discover(vt, xs), G.discover(G.Ref{j} <> wt, ys))), s)
    case Con{G.Prim{c}, +vt} Con{G.Null{}, +wt}:
      L.clash(L.Is(linked_all(m, G.discover(vt, xs), G.discover(wt, ys))), s)
    case Con{G.Prim{+c}, +vt} Con{G.Prim{+d}, +wt}:
      discover_linked(m, vt, wt, xs, ys, o,
        L.both_r(G.eq(c, d), G.same_values(m, vt, wt), s), e)
    case Con{G.Prim{c}, +vt} Con{G.Ref{j}, +wt}:
      L.clash(L.Is(linked_all(m, G.discover(vt, xs), G.discover(G.Ref{j} <> wt, ys))), s)
    case Con{G.Ref{i}, +vt} Con{G.Null{}, +wt}:
      L.clash(L.Is(linked_all(m, G.discover(G.Ref{i} <> vt, xs), G.discover(wt, ys))), s)
    case Con{G.Ref{i}, +vt} Con{G.Prim{d}, +wt}:
      L.clash(L.Is(linked_all(m, G.discover(G.Ref{i} <> vt, xs), G.discover(wt, ys))), s)
    case Con{G.Ref{+i}, +vt} Con{G.Ref{+j}, +wt}:
      +l = L.both_l(G.linked(m, i, j), G.same_values(m, vt, wt), s)
      %same_has(m, i, j, xs, ys, linked_fits(m, m, i, j, o, l), e)
        : L.Is(linked_all(m, G.discover.step(G.has(xs, i), i, xs, s => G.discover(vt, s)),
            G.discover.step(_, j, ys, s => G.discover(wt, s))))
      discover_linked.step(G.has(xs, i), m, i, j, xs, ys, vt, wt, l, e,
        +a => +b => x => discover_linked(m, vt, wt, a, b, o,
          L.both_r(G.linked(m, i, j), G.same_values(m, vt, wt), s), x))

# Matched values are renamed to the same values.
def rename_linked(+m: Links(), vs: List<&2, G.Value>, ws: List<&2, G.Value>,
    +xs: L.Nats(), +ys: L.Nats(), +o: L.Is(G.one_to_one(m, m)),
    +s: L.Is(G.same_values(m, vs, ws)), +e: L.Is(linked_all(m, xs, ys)))
  -> {G.rename(xs, vs) == G.rename(ys, ws) : List<&2, G.Value>}:
  match vs ws:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{w, wt}:
      L.clash({Nil{} == G.rename(ys, w <> wt) : List<&2, G.Value>}, s)
    case Con{v, vt} Nil{}:
      L.clash({G.rename(xs, v <> vt) == Nil{} : List<&2, G.Value>}, s)
    case Con{G.Null{}, +vt} Con{G.Null{}, +wt}:
      L.cons(G.Value, G.Null{}, G.rename(xs, vt), G.rename(ys, wt),
        rename_linked(m, vt, wt, xs, ys, o, s, e))
    case Con{G.Null{}, +vt} Con{G.Prim{d}, +wt}:
      L.clash({G.rename(xs, G.Null{} <> vt) == G.rename(ys, G.Prim{d} <> wt) : List<&2, G.Value>}, s)
    case Con{G.Null{}, +vt} Con{G.Ref{j}, +wt}:
      L.clash({G.rename(xs, G.Null{} <> vt) == G.rename(ys, G.Ref{j} <> wt) : List<&2, G.Value>}, s)
    case Con{G.Prim{c}, +vt} Con{G.Null{}, +wt}:
      L.clash({G.rename(xs, G.Prim{c} <> vt) == G.rename(ys, G.Null{} <> wt) : List<&2, G.Value>}, s)
    case Con{G.Prim{+c}, +vt} Con{G.Prim{+d}, +wt}:
      %L.eq_sound(c, d, L.both_l(G.eq(c, d), G.same_values(m, vt, wt), s))
        : {G.rename(xs, G.Prim{c} <> vt) == G.rename(ys, G.Prim{_} <> wt) : List<&2, G.Value>}
      L.cons(G.Value, G.Prim{c}, G.rename(xs, vt), G.rename(ys, wt),
        rename_linked(m, vt, wt, xs, ys, o,
          L.both_r(G.eq(c, d), G.same_values(m, vt, wt), s), e))
    case Con{G.Prim{c}, +vt} Con{G.Ref{j}, +wt}:
      L.clash({G.rename(xs, G.Prim{c} <> vt) == G.rename(ys, G.Ref{j} <> wt) : List<&2, G.Value>}, s)
    case Con{G.Ref{i}, +vt} Con{G.Null{}, +wt}:
      L.clash({G.rename(xs, G.Ref{i} <> vt) == G.rename(ys, G.Null{} <> wt) : List<&2, G.Value>}, s)
    case Con{G.Ref{i}, +vt} Con{G.Prim{d}, +wt}:
      L.clash({G.rename(xs, G.Ref{i} <> vt) == G.rename(ys, G.Prim{d} <> wt) : List<&2, G.Value>}, s)
    case Con{G.Ref{+i}, +vt} Con{G.Ref{+j}, +wt}:
      +l = L.both_l(G.linked(m, i, j), G.same_values(m, vt, wt), s)
      %same_place(m, i, j, xs, ys, linked_fits(m, m, i, j, o, l), e)
        : {G.rename(xs, G.Ref{i} <> vt) == G.Ref{_} <> G.rename(ys, wt) : List<&2, G.Value>}
      L.cons(G.Value, G.Ref{G.index(xs, i)}, G.rename(xs, vt), G.rename(ys, wt),
        rename_linked(m, vt, wt, xs, ys, o,
          L.both_r(G.linked(m, i, j), G.same_values(m, vt, wt), s), e))

# Matched nodes exist and hold the same.
def linked_node.at(hit: Bool, +m: Links(), +ns: List<&2, G.Node>, +os: List<&2, G.Node>,
    +i: Nat, +j: Nat, +a: Nat, +b: Nat, +t: Links(),
    +h: {G.both(G.eq(i, a), G.eq(j, b)) == hit : Bool},
    s: L.Is(G.same_node(m, G.find(ns, a), G.find(os, b))),
    e: L.Is(G.either(hit, G.linked(t, i, j))),
    ih: @x: L.Is(G.linked(t, i, j)) -> L.Is(G.same_node(m, G.find(ns, i), G.find(os, j))))
  -> L.Is(G.same_node(m, G.find(ns, i), G.find(os, j))):
  match hit:
    case False{}:
      ih(e)
    case True{}:
      %Equal.sym(Nat, i, a, L.eq_sound(i, a, L.both_l(G.eq(i, a), G.eq(j, b), h)))
        : L.Is(G.same_node(m, G.find(ns, _), G.find(os, j)))
      %Equal.sym(Nat, j, b, L.eq_sound(j, b, L.both_r(G.eq(i, a), G.eq(j, b), h)))
        : L.Is(G.same_node(m, G.find(ns, a), G.find(os, _)))
      s

def linked_node(todo: Links(), +m: Links(), +ns: List<&2, G.Node>, +os: List<&2, G.Node>,
    +i: Nat, +j: Nat, +s: L.Is(G.same_nodes(todo, m, ns, os)), e: L.Is(G.linked(todo, i, j)))
  -> L.Is(G.same_node(m, G.find(ns, i), G.find(os, j))):
  match todo:
    case Nil{}:
      L.clash(L.Is(G.same_node(m, G.find(ns, i), G.find(os, j))), e)
    case Con{G.Link{+a, +b}, +t}:
      linked_node.at(G.both(G.eq(i, a), G.eq(j, b)), m, ns, os, i, j, a, b, t, {==},
        L.both_l(G.same_node(m, G.find(ns, a), G.find(os, b)), G.same_nodes(t, m, ns, os), s), e,
        x => linked_node(t, m, ns, os, i, j,
          L.both_r(G.same_node(m, G.find(ns, a), G.find(os, b)), G.same_nodes(t, m, ns, os), s), x))

def same_node_values(+m: Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>,
    e: L.Is(G.same_node(m, a, b))) -> L.Is(G.same_values(m, G.held(a), G.held(b))):
  match a b:
    case None{} b:
      L.clash(L.Is(G.same_values(m, Nil{}, G.held(b))), e)
    case Some{G.Node{k, vs}} None{}:
      L.clash(L.Is(G.same_values(m, G.held(Some{G.Node{k, vs}}), Nil{})), e)
    case Some{G.Node{+k, +vs}} Some{G.Node{+l, +ws}}:
      L.both_r(G.eq(k, l), G.same_values(m, vs, ws), e)

def same_node_rename(+m: Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>,
    +xs: L.Nats(), +ys: L.Nats(), +o: L.Is(G.one_to_one(m, m)),
    +s: L.Is(G.same_node(m, a, b)), +e: L.Is(linked_all(m, xs, ys)))
  -> {G.rename_node(xs, a) == G.rename_node(ys, b) : G.Node}:
  match a b:
    case None{} b:
      L.clash({G.rename_node(xs, None{}) == G.rename_node(ys, b) : G.Node}, s)
    case Some{G.Node{k, vs}} None{}:
      L.clash({G.rename_node(xs, Some{G.Node{k, vs}}) == G.rename_node(ys, None{}) : G.Node}, s)
    case Some{G.Node{+k, +vs}} Some{G.Node{+l, +ws}}:
      %L.eq_sound(k, l, L.both_l(G.eq(k, l), G.same_values(m, vs, ws), s))
        : {G.Node{k, G.rename(xs, vs)} == G.Node{_, G.rename(ys, ws)} : G.Node}
      Equal.cong(List<&2, G.Value>, G.Node, x => G.Node{k, x}, G.rename(xs, vs), G.rename(ys, ws),
        rename_linked(m, vs, ws, xs, ys, o, L.both_r(G.eq(k, l), G.same_values(m, vs, ws), s), e))

def rename_nodes_linked(+m: Links(), a: L.Nats(), b: L.Nats(), +xs: L.Nats(), +ys: L.Nats(),
    +ns: List<&2, G.Node>, +os: List<&2, G.Node>, +o: L.Is(G.one_to_one(m, m)),
    +s: L.Is(G.same_nodes(m, m, ns, os)), +e: L.Is(linked_all(m, xs, ys)),
    +p: L.Is(linked_all(m, a, b)))
  -> {G.rename_nodes(a, xs, ns) == G.rename_nodes(b, ys, os) : List<&2, G.Node>}:
  match a b:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{j, t}:
      L.clash({Nil{} == G.rename_nodes(j <> t, ys, os) : List<&2, G.Node>}, p)
    case Con{i, r} Nil{}:
      L.clash({G.rename_nodes(i <> r, xs, ns) == Nil{} : List<&2, G.Node>}, p)
    case Con{+i, +r} Con{+j, +t}:
      L.cons2(G.Node, G.rename_node(xs, G.find(ns, i)), G.rename_node(ys, G.find(os, j)),
        G.rename_nodes(r, xs, ns), G.rename_nodes(t, ys, os),
        same_node_rename(m, G.find(ns, i), G.find(os, j), xs, ys, o,
          linked_node(m, m, ns, os, i, j, s, L.both_l(G.linked(m, i, j), linked_all(m, r, t), p)), e),
        rename_nodes_linked(m, r, t, xs, ys, ns, os, o, s, e,
          L.both_r(G.linked(m, i, j), linked_all(m, r, t), p)))

# Matched nodes exist, so they are below the size of their graph.
def exists(n: Maybe<&2, G.Node>) -> Bool:
  match n:
    case None{}:
      False{}
    case Some{x}:
      True{}

def exists_below(ns: List<&2, G.Node>, i: Nat, e: L.Is(exists(G.find(ns, i))))
  -> L.Is(G.lt(i, G.size(G.Node, ns))):
  match ns i:
    case Nil{} i:
      L.clash(L.Is(G.lt(i, 0n)), e)
    case Con{n, t} 0n:
      {==}
    case Con{n, t} 1n+p:
      exists_below(t, p, e)

def left_exists(+m: Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>,
    e: L.Is(G.same_node(m, a, b))) -> L.Is(exists(a)):
  match a:
    case None{}:
      e
    case Some{n}:
      {==}

def right_exists(+m: Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>,
    e: L.Is(G.same_node(m, a, b))) -> L.Is(exists(b)):
  match a b:
    case None{} b:
      L.clash(L.Is(exists(b)), e)
    case Some{G.Node{k, vs}} None{}:
      e
    case Some{G.Node{k, vs}} Some{o}:
      {==}

def below_left(+m: Links(), xs: L.Nats(), ys: L.Nats(), +ns: List<&2, G.Node>, +os: List<&2, G.Node>,
    +s: L.Is(G.same_nodes(m, m, ns, os)), +e: L.Is(linked_all(m, xs, ys)))
  -> L.Is(F.all_below(xs, G.size(G.Node, ns))):
  match xs ys:
    case Nil{} ys:
      {==}
    case Con{i, r} Nil{}:
      L.clash(L.Is(F.all_below(i <> r, G.size(G.Node, ns))), e)
    case Con{+i, +r} Con{+j, +t}:
      L.both_i(G.lt(i, G.size(G.Node, ns)), F.all_below(r, G.size(G.Node, ns)),
        exists_below(ns, i, left_exists(m, G.find(ns, i), G.find(os, j),
          linked_node(m, m, ns, os, i, j, s, L.both_l(G.linked(m, i, j), linked_all(m, r, t), e)))),
        below_left(m, r, t, ns, os, s, L.both_r(G.linked(m, i, j), linked_all(m, r, t), e)))

def below_right(+m: Links(), xs: L.Nats(), ys: L.Nats(), +ns: List<&2, G.Node>, +os: List<&2, G.Node>,
    +s: L.Is(G.same_nodes(m, m, ns, os)), +e: L.Is(linked_all(m, xs, ys)))
  -> L.Is(F.all_below(ys, G.size(G.Node, os))):
  match xs ys:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{j, t}:
      L.clash(L.Is(F.all_below(j <> t, G.size(G.Node, os))), e)
    case Con{i, r} Nil{}:
      {==}
    case Con{+i, +r} Con{+j, +t}:
      L.both_i(G.lt(j, G.size(G.Node, os)), F.all_below(t, G.size(G.Node, os)),
        exists_below(os, j, right_exists(m, G.find(ns, i), G.find(os, j),
          linked_node(m, m, ns, os, i, j, s, L.both_l(G.linked(m, i, j), linked_all(m, r, t), e)))),
        below_right(m, r, t, ns, os, s, L.both_r(G.linked(m, i, j), linked_all(m, r, t), e)))

def walk_done(fuel: Nat, +seen: L.Nats(), +ns: List<&2, G.Node>)
  -> {G.walk(fuel, Nil{}, seen, ns) == seen : L.Nats()}:
  match fuel:
    case 0n:
      {==}
    case 1n+f:
      {==}

# Both walks stay matched until both queues are empty.
def walk_linked(f: Nat, g: Nat, todo: L.Nats(), togo: L.Nats(), +m: Links(), +xs: L.Nats(), +ys: L.Nats(),
    +ns: List<&2, G.Node>, +os: List<&2, G.Node>, +o: L.Is(G.one_to_one(m, m)),
    +s: L.Is(G.same_nodes(m, m, ns, os)), +t: L.Is(linked_all(m, todo, togo)),
    +e: L.Is(linked_all(m, xs, ys)),
    +ef: F.Enough(G.size(G.Node, ns), f, todo, xs), +eg: F.Enough(G.size(G.Node, os), g, togo, ys))
  -> L.Is(linked_all(m, G.walk(f, todo, xs, ns), G.walk(g, togo, ys, os))):
  match f g todo togo:
    case +f +g Nil{} Nil{}:
      %Equal.sym(L.Nats(), G.walk(f, Nil{}, xs, ns), xs, walk_done(f, xs, ns))
        : L.Is(linked_all(m, _, G.walk(g, Nil{}, ys, os)))
      %Equal.sym(L.Nats(), G.walk(g, Nil{}, ys, os), ys, walk_done(g, ys, os))
        : L.Is(linked_all(m, xs, _))
      e
    case f g Nil{} Con{j, r}:
      L.clash(L.Is(linked_all(m, G.walk(f, Nil{}, xs, ns), G.walk(g, j <> r, ys, os))), t)
    case f g Con{i, r} Nil{}:
      L.clash(L.Is(linked_all(m, G.walk(f, i <> r, xs, ns), G.walk(g, Nil{}, ys, os))), t)
    case 0n g Con{+i, +r} Con{+j, +q}:
      L.zero_not_succ(L.Is(linked_all(m, xs, G.walk(g, j <> q, ys, os))),
        Nat.add(G.size(Nat, r), F.unseen(G.size(G.Node, ns), xs)), ef)
    case 1n+f 0n Con{+i, +r} Con{+j, +q}:
      L.zero_not_succ(L.Is(linked_all(m, G.walk(1n+f, i <> r, xs, ns), ys)),
        Nat.add(G.size(Nat, q), F.unseen(G.size(G.Node, os), ys)), eg)
    case 1n+f 1n+g Con{+i, +r} Con{+j, +q}:
      +f1 = f
      +g1 = g
      +vs = G.held(G.find(ns, i))
      +ws = G.held(G.find(os, j))
      +new = discover_linked(m, vs, ws, xs, ys, o,
        same_node_values(m, G.find(ns, i), G.find(os, j),
          linked_node(m, m, ns, os, i, j, s, L.both_l(G.linked(m, i, j), linked_all(m, r, q), t))), e)
      walk_linked(f1, g1, G.join(Nat, r, G.discover(vs, xs)), G.join(Nat, q, G.discover(ws, ys)), m,
        G.join(Nat, xs, G.discover(vs, xs)), G.join(Nat, ys, G.discover(ws, ys)), ns, os, o, s,
        linked_join(m, r, q, G.discover(vs, xs), G.discover(ws, ys),
          L.both_r(G.linked(m, i, j), linked_all(m, r, q), t), new),
        linked_join(m, xs, ys, G.discover(vs, xs), G.discover(ws, ys), e, new),
        F.enough_step(G.size(G.Node, ns), f1, i, r, xs, vs,
          below_left(m, G.discover(vs, xs), G.discover(ws, ys), ns, os, s, new), ef),
        F.enough_step(G.size(G.Node, os), g1, j, q, ys, ws,
          below_right(m, G.discover(vs, xs), G.discover(ws, ys), ns, os, s, new), eg))

def order_linked(+m: Links(), +g: G.Graph, +h: G.Graph, +r: L.Is(G.same_values(m, G.roots(g), G.roots(h))),
    +o: L.Is(G.one_to_one(m, m)), +s: L.Is(G.same_nodes(m, m, G.nodes(g), G.nodes(h))))
  -> L.Is(linked_all(m, G.order(g), G.order(h))):
  +xs = G.discover(G.roots(g), Nil{})
  +ys = G.discover(G.roots(h), Nil{})
  +new = discover_linked(m, G.roots(g), G.roots(h), Nil{}, Nil{}, o, r, {==})
  walk_linked(G.size(G.Node, G.nodes(g)), G.size(G.Node, G.nodes(h)), xs, ys, m, xs, ys,
    G.nodes(g), G.nodes(h), o, s, new, new,
    F.enough_start(G.size(G.Node, G.nodes(g)), G.roots(g), below_left(m, xs, ys, G.nodes(g), G.nodes(h), s, new)),
    F.enough_start(G.size(G.Node, G.nodes(h)), G.roots(h), below_right(m, xs, ys, G.nodes(g), G.nodes(h), s, new)))

def same_shape.at(+m: Links(), +g: G.Graph, +h: G.Graph, +r: L.Is(G.same_values(m, G.roots(g), G.roots(h))),
    +o: L.Is(G.one_to_one(m, m)), +s: L.Is(G.same_nodes(m, m, G.nodes(g), G.nodes(h))))
  -> {G.canonical(g) == G.canonical(h) : G.Graph}:
  +e = order_linked(m, g, h, r, o, s)
  %rename_nodes_linked(m, G.order(g), G.order(h), G.order(g), G.order(h), G.nodes(g), G.nodes(h), o, s, e, e)
    : {G.canonical(g) == G.Graph{_, G.rename(G.order(h), G.roots(h))} : G.Graph}
  %rename_linked(m, G.roots(g), G.roots(h), G.order(g), G.order(h), o, r, e)
    : {G.canonical(g) == G.Graph{G.rename_nodes(G.order(g), G.order(g), G.nodes(g)), _} : G.Graph}
  {==}

def iso_roots(+m: Links(), +g: G.Graph, +h: G.Graph, e: L.Is(G.isomorphic(m, g, h)))
  -> L.Is(G.same_values(m, G.roots(g), G.roots(h))):
  L.both_l(G.same_values(m, G.roots(g), G.roots(h)),
    G.both(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h))), e)

def iso_unique(+m: Links(), +g: G.Graph, +h: G.Graph, e: L.Is(G.isomorphic(m, g, h)))
  -> L.Is(G.one_to_one(m, m)):
  L.both_l(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h)),
    L.both_r(G.same_values(m, G.roots(g), G.roots(h)),
      G.both(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h))), e))

def iso_nodes(+m: Links(), +g: G.Graph, +h: G.Graph, e: L.Is(G.isomorphic(m, g, h)))
  -> L.Is(G.same_nodes(m, m, G.nodes(g), G.nodes(h))):
  L.both_r(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h)),
    L.both_r(G.same_values(m, G.roots(g), G.roots(h)),
      G.both(G.one_to_one(m, m), G.same_nodes(m, m, G.nodes(g), G.nodes(h))), e))

# Same shape, same canonical form.
def same_shape(+m: Links(), +g: G.Graph, +h: G.Graph, +e: L.Is(G.isomorphic(m, g, h)))
  -> {G.canonical(g) == G.canonical(h) : G.Graph}:
  same_shape.at(m, g, h, iso_roots(m, g, h, e), iso_unique(m, g, h, e), iso_nodes(m, g, h, e))
