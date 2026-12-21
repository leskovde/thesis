import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./fuel.bend as F

# For a well-formed graph, `order` lists nodes without repetition and misses
# nothing reachable: the roots and every listed node refer only to listed nodes.

def either_nil(-a: Bool, b: Bool, e: L.Not(G.either(b, a))) -> L.Not(b):
  L.either_l(b, a, e)

def distinct_add(xs: L.Nats(), +i: Nat, +d: L.Is(G.distinct(xs)), +f: L.Not(G.has(xs, i)))
  -> L.Is(G.distinct(G.join(Nat, xs, [i]))):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(Bool.not(G.has(G.join(Nat, t, [i]), x)), G.distinct(G.join(Nat, t, [i])),
        L.not_i(G.has(G.join(Nat, t, [i]), x),
          L.same_false(G.has(t, x), G.has(G.join(Nat, t, [i]), x),
            Equal.sym(Bool, G.has(G.join(Nat, t, [i]), x), G.has(t, x),
              F.has_other(t, i, x, L.same_false(G.eq(i, x), G.eq(x, i), L.eq_sym(i, x),
                L.either_l(G.eq(i, x), G.has(t, i), f)))),
            L.not_not(G.has(t, x), L.both_l(Bool.not(G.has(t, x)), G.distinct(t), d)))),
        distinct_add(t, i, L.both_r(Bool.not(G.has(t, x)), G.distinct(t), d),
          L.either_r(G.eq(i, x), G.has(t, i), f)))

def discover_distinct.step(hit: Bool, +i: Nat, +vt: List<&2, G.Value>, +seen: L.Nats(),
    +h: {G.has(seen, i) == hit : Bool}, +d: L.Is(G.distinct(seen)),
    ih: @+s: L.Nats() -> @x: L.Is(G.distinct(s)) -> L.Is(G.distinct(G.join(Nat, s, G.discover(vt, s)))))
  -> L.Is(G.distinct(G.join(Nat, seen, G.discover.step(hit, i, seen, s => G.discover(vt, s))))):
  match hit:
    case False{}:
      %F.join_one(seen, i, G.discover(vt, G.join(Nat, seen, [i]))) : L.Is(G.distinct(_))
      ih(G.join(Nat, seen, [i]), distinct_add(seen, i, d, h))
    case True{}:
      ih(seen, d)

def discover_distinct(vs: List<&2, G.Value>, +seen: L.Nats(), +d: L.Is(G.distinct(seen)))
  -> L.Is(G.distinct(G.join(Nat, seen, G.discover(vs, seen)))):
  match vs:
    case Nil{}:
      %Equal.sym(L.Nats(), G.join(Nat, seen, Nil{}), seen, L.join_nil(Nat, seen)) : L.Is(G.distinct(_))
      d
    case Con{G.Null{}, t}:
      discover_distinct(t, seen, d)
    case Con{G.Prim{c}, t}:
      discover_distinct(t, seen, d)
    case Con{G.Ref{+i}, +t}:
      discover_distinct.step(G.has(seen, i), i, t, seen, {==}, d, +s => x => discover_distinct(t, s, x))

def has_left(+xs: L.Nats(), +ys: L.Nats(), +i: Nat, +e: L.Is(G.has(xs, i)))
  -> L.Is(G.has(G.join(Nat, xs, ys), i)):
  %Equal.sym(Bool, G.has(G.join(Nat, xs, ys), i), G.either(G.has(xs, i), G.has(ys, i)), F.has_join(xs, ys, i))
    : L.Is(_)
  L.either_il(G.has(xs, i), G.has(ys, i), e)

# Listing more nodes keeps everything inside.
def inside_more(vs: List<&2, G.Value>, +xs: L.Nats(), +ys: L.Nats(), +e: L.Is(G.inside(vs, xs)))
  -> L.Is(G.inside(vs, G.join(Nat, xs, ys))):
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, t}:
      inside_more(t, xs, ys, e)
    case Con{G.Prim{c}, t}:
      inside_more(t, xs, ys, e)
    case Con{G.Ref{+i}, +t}:
      L.both_i(G.has(G.join(Nat, xs, ys), i), G.inside(t, G.join(Nat, xs, ys)),
        has_left(xs, ys, i, L.both_l(G.has(xs, i), G.inside(t, xs), e)),
        inside_more(t, xs, ys, L.both_r(G.has(xs, i), G.inside(t, xs), e)))

def node_inside_more(n: Maybe<&2, G.Node>, +xs: L.Nats(), +ys: L.Nats(), +e: L.Is(G.node_inside(n, xs)))
  -> L.Is(G.node_inside(n, G.join(Nat, xs, ys))):
  match n:
    case None{}:
      e
    case Some{G.Node{l, vs}}:
      inside_more(vs, xs, ys, e)

def nodes_inside_more(todo: L.Nats(), +xs: L.Nats(), +ys: L.Nats(), +ns: List<&2, G.Node>,
    +e: L.Is(G.nodes_inside(todo, xs, ns))) -> L.Is(G.nodes_inside(todo, G.join(Nat, xs, ys), ns)):
  match todo:
    case Nil{}:
      {==}
    case Con{+i, +t}:
      L.both_i(G.node_inside(G.find(ns, i), G.join(Nat, xs, ys)), G.nodes_inside(t, G.join(Nat, xs, ys), ns),
        node_inside_more(G.find(ns, i), xs, ys,
          L.both_l(G.node_inside(G.find(ns, i), xs), G.nodes_inside(t, xs, ns), e)),
        nodes_inside_more(t, xs, ys, ns,
          L.both_r(G.node_inside(G.find(ns, i), xs), G.nodes_inside(t, xs, ns), e)))

def nodes_inside_add(done: L.Nats(), +i: Nat, +xs: L.Nats(), +ns: List<&2, G.Node>,
    +e: L.Is(G.nodes_inside(done, xs, ns)), +n: L.Is(G.node_inside(G.find(ns, i), xs)))
  -> L.Is(G.nodes_inside(G.join(Nat, done, [i]), xs, ns)):
  match done:
    case Nil{}:
      L.both_i(G.node_inside(G.find(ns, i), xs), True{}, n, {==})
    case Con{+j, +t}:
      L.both_i(G.node_inside(G.find(ns, j), xs), G.nodes_inside(G.join(Nat, t, [i]), xs, ns),
        L.both_l(G.node_inside(G.find(ns, j), xs), G.nodes_inside(t, xs, ns), e),
        nodes_inside_add(t, i, xs, ns,
          L.both_r(G.node_inside(G.find(ns, j), xs), G.nodes_inside(t, xs, ns), e), n))

def discover_inside.step(hit: Bool, +i: Nat, +vt: List<&2, G.Value>, +seen: L.Nats(),
    +h: {G.has(seen, i) == hit : Bool},
    ih: @+s: L.Nats() -> L.Is(G.inside(vt, G.join(Nat, s, G.discover(vt, s)))))
  -> L.Is(G.inside(G.Ref{i} <> vt, G.join(Nat, seen, G.discover.step(hit, i, seen, s => G.discover(vt, s))))):
  match hit:
    case False{}:
      +s = G.join(Nat, seen, [i])
      %F.join_one(seen, i, G.discover(vt, s)) : L.Is(G.inside(G.Ref{i} <> vt, _))
      L.both_i(G.has(G.join(Nat, s, G.discover(vt, s)), i), G.inside(vt, G.join(Nat, s, G.discover(vt, s))),
        has_left(s, G.discover(vt, s), i, F.has_new(seen, i)), ih(s))
    case True{}:
      L.both_i(G.has(G.join(Nat, seen, G.discover(vt, seen)), i),
        G.inside(vt, G.join(Nat, seen, G.discover(vt, seen))),
        has_left(seen, G.discover(vt, seen), i, h), ih(seen))

# After discovering vs, everything vs refers to is listed.
def discover_inside(vs: List<&2, G.Value>, +seen: L.Nats())
  -> L.Is(G.inside(vs, G.join(Nat, seen, G.discover(vs, seen)))):
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, t}:
      discover_inside(t, seen)
    case Con{G.Prim{c}, t}:
      discover_inside(t, seen)
    case Con{G.Ref{+i}, +t}:
      discover_inside.step(G.has(seen, i), i, t, seen, {==}, +s => discover_inside(t, s))

def discover_below.step(hit: Bool, +i: Nat, +vt: List<&2, G.Value>, +seen: L.Nats(), +n: Nat,
    +b: L.Is(G.lt(i, n)), ih: @+s: L.Nats() -> L.Is(F.all_below(G.discover(vt, s), n)))
  -> L.Is(F.all_below(G.discover.step(hit, i, seen, s => G.discover(vt, s)), n)):
  match hit:
    case False{}:
      L.both_i(G.lt(i, n), F.all_below(G.discover(vt, G.join(Nat, seen, [i])), n), b,
        ih(G.join(Nat, seen, [i])))
    case True{}:
      ih(seen)

def discover_below(vs: List<&2, G.Value>, +seen: L.Nats(), +n: Nat, +b: L.Is(G.bounded(vs, n)))
  -> L.Is(F.all_below(G.discover(vs, seen), n)):
  match vs:
    case Nil{}:
      {==}
    case Con{G.Null{}, t}:
      discover_below(t, seen, n, b)
    case Con{G.Prim{c}, t}:
      discover_below(t, seen, n, b)
    case Con{G.Ref{+i}, +t}:
      discover_below.step(G.has(seen, i), i, t, seen, n, L.both_l(G.lt(i, n), G.bounded(t, n), b),
        +s => discover_below(t, s, n, L.both_r(G.lt(i, n), G.bounded(t, n), b)))

def below_join(xs: L.Nats(), +ys: L.Nats(), +n: Nat, +a: L.Is(F.all_below(xs, n)), +b: L.Is(F.all_below(ys, n)))
  -> L.Is(F.all_below(G.join(Nat, xs, ys), n)):
  match xs:
    case Nil{}:
      b
    case Con{+x, +t}:
      L.both_i(G.lt(x, n), F.all_below(G.join(Nat, t, ys), n), L.both_l(G.lt(x, n), F.all_below(t, n), a),
        below_join(t, ys, n, L.both_r(G.lt(x, n), F.all_below(t, n), a), b))

def held_bounded(ns: List<&2, G.Node>, i: Nat, +n: Nat, +b: L.Is(G.bounded_nodes(ns, n)))
  -> L.Is(G.bounded(G.held(G.find(ns, i)), n)):
  match ns i:
    case Nil{} i:
      {==}
    case Con{G.Node{l, +vs}, +t} 0n:
      L.both_l(G.bounded(vs, n), G.bounded_nodes(t, n), b)
    case Con{G.Node{l, +vs}, +t} 1n+p:
      held_bounded(t, p, n, L.both_r(G.bounded(vs, n), G.bounded_nodes(t, n), b))

# A node that exists and whose values are listed is covered.
def found_inside(ns: List<&2, G.Node>, i: Nat, +xs: L.Nats(), +b: L.Is(G.lt(i, G.size(G.Node, ns))),
    +e: L.Is(G.inside(G.held(G.find(ns, i)), xs))) -> L.Is(G.node_inside(G.find(ns, i), xs)):
  match ns i:
    case Nil{} 0n:
      b
    case Nil{} 1n+p:
      b
    case Con{G.Node{l, vs}, t} 0n:
      e
    case Con{n, +t} 1n+p:
      found_inside(t, p, xs, b, e)

def Covered(+rs: List<&2, G.Value>, +ns: List<&2, G.Node>, +xs: L.Nats()) -> Data:
  L.Is(G.both(G.distinct(xs), G.both(G.inside(rs, xs), G.nodes_inside(xs, xs, ns))))

def covered(+rs: List<&2, G.Value>, +ns: List<&2, G.Node>, +xs: L.Nats(), +done: L.Nats(),
    +j: {xs == G.join(Nat, done, Nil{}) : L.Nats()}, +d: L.Is(G.distinct(xs)), +r: L.Is(G.inside(rs, xs)),
    +c: L.Is(G.nodes_inside(done, xs, ns))) -> Covered(rs, ns, xs):
  L.both_i(G.distinct(xs), G.both(G.inside(rs, xs), G.nodes_inside(xs, xs, ns)), d,
    L.both_i(G.inside(rs, xs), G.nodes_inside(xs, xs, ns), r,
      (%Equal.sym(L.Nats(), xs, done, Equal.trans(L.Nats(), xs, G.join(Nat, done, Nil{}), done, j, L.join_nil(Nat, done)))
        : L.Is(G.nodes_inside(_, xs, ns))
      c)))

def walk_covers(fuel: Nat, todo: L.Nats(), +done: L.Nats(), +seen: L.Nats(),
    +rs: List<&2, G.Value>, +ns: List<&2, G.Node>,
    +j: {seen == G.join(Nat, done, todo) : L.Nats()}, +d: L.Is(G.distinct(seen)),
    +r: L.Is(G.inside(rs, seen)), +c: L.Is(G.nodes_inside(done, seen, ns)),
    +t: L.Is(F.all_below(todo, G.size(G.Node, ns))), +w: L.Is(G.bounded_nodes(ns, G.size(G.Node, ns))),
    +e: F.Enough(G.size(G.Node, ns), fuel, todo, seen))
  -> Covered(rs, ns, G.walk(fuel, todo, seen, ns)):
  match fuel todo:
    case 0n Nil{}:
      covered(rs, ns, seen, done, j, d, r, c)
    case 0n Con{+i, +q}:
      L.zero_not_succ(Covered(rs, ns, seen), Nat.add(G.size(Nat, q), F.unseen(G.size(G.Node, ns), seen)), e)
    case 1n+f Nil{}:
      covered(rs, ns, seen, done, j, d, r, c)
    case 1n+f Con{+i, +q}:
      +f1 = f
      +vs = G.held(G.find(ns, i))
      +new = G.discover(vs, seen)
      +b = discover_below(vs, seen, G.size(G.Node, ns), held_bounded(ns, i, G.size(G.Node, ns), w))
      walk_covers(f1, G.join(Nat, q, new), G.join(Nat, done, [i]), G.join(Nat, seen, new), rs, ns,
        (%Equal.sym(L.Nats(), seen, G.join(Nat, done, i <> q), j)
          : {G.join(Nat, _, new) == G.join(Nat, G.join(Nat, done, [i]), G.join(Nat, q, new)) : L.Nats()}
        Equal.trans(L.Nats(), G.join(Nat, G.join(Nat, done, i <> q), new), G.join(Nat, done, i <> G.join(Nat, q, new)),
          G.join(Nat, G.join(Nat, done, [i]), G.join(Nat, q, new)),
          L.join_assoc(Nat, done, i <> q, new),
          Equal.sym(L.Nats(), G.join(Nat, G.join(Nat, done, [i]), G.join(Nat, q, new)),
            G.join(Nat, done, i <> G.join(Nat, q, new)), F.join_one(done, i, G.join(Nat, q, new))))),
        discover_distinct(vs, seen, d), inside_more(rs, seen, new, r),
        nodes_inside_add(done, i, G.join(Nat, seen, new), ns, nodes_inside_more(done, seen, new, ns, c),
          found_inside(ns, i, G.join(Nat, seen, new),
            L.both_l(G.lt(i, G.size(G.Node, ns)), F.all_below(q, G.size(G.Node, ns)), t),
            discover_inside(vs, seen))),
        below_join(q, new, G.size(G.Node, ns),
          L.both_r(G.lt(i, G.size(G.Node, ns)), F.all_below(q, G.size(G.Node, ns)), t), b),
        w, F.enough_step(G.size(G.Node, ns), f1, i, q, seen, vs, b, e))

def order_covers.at(+rs: List<&2, G.Value>, +ns: List<&2, G.Node>,
    +b: L.Is(G.bounded(rs, G.size(G.Node, ns))), +w: L.Is(G.bounded_nodes(ns, G.size(G.Node, ns))))
  -> Covered(rs, ns, G.order(G.Graph{ns, rs})):
  +new = G.discover(rs, Nil{})
  +a = discover_below(rs, Nil{}, G.size(G.Node, ns), b)
  walk_covers(G.size(G.Node, ns), new, Nil{}, new, rs, ns, {==}, discover_distinct(rs, Nil{}, {==}),
    discover_inside(rs, Nil{}), {==}, a, w, F.enough_start(G.size(G.Node, ns), rs, a))

def order_covers(g: G.Graph, +w: L.Is(G.well_formed(g))) -> L.Is(G.covers(G.order(g), g)):
  match g:
    case G.Graph{+ns, +rs}:
      order_covers.at(rs, ns,
        L.both_l(G.bounded(rs, G.size(G.Node, ns)), G.bounded_nodes(ns, G.size(G.Node, ns)), w),
        L.both_r(G.bounded(rs, G.size(G.Node, ns)), G.bounded_nodes(ns, G.size(G.Node, ns)), w))
