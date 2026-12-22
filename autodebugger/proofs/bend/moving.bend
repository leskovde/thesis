import Base
import ./graph.bend as G
import ./lemmas.bend as L
import ./canonical.bend as C
import ./observing.bend as O
import ./matching.bend as M
import ./program.bend as P
import ./recording.bend as R
import ./staying.bend as S

# A program cannot notice that its objects were renumbered: from matched states
# it takes the same path and reaches matched states. Allocation extends the
# matching by the two new objects.

def more(+pre: C.Links(), +m: C.Links()) -> C.Links():
  G.join(G.Link, pre, m)

# A larger matching still matches.
# --------------------------------

def linked_more(pre: C.Links(), +m: C.Links(), +i: Nat, +j: Nat, +e: L.Is(G.linked(m, i, j)))
  -> L.Is(G.linked(G.join(G.Link, pre, m), i, j)):
  match pre:
    case Nil{}:
      e
    case Con{G.Link{+k, +l}, +t}:
      L.either_ir(G.both(G.eq(i, k), G.eq(j, l)), G.linked(G.join(G.Link, t, m), i, j), linked_more(t, m, i, j, e))

def value_more(+pre: C.Links(), +m: C.Links(), v: G.Value, w: G.Value, e: L.Is(G.same_value(m, v, w)))
  -> L.Is(G.same_value(more(pre, m), v, w)):
  O.matched(m, v, w, x => y => L.Is(G.same_value(more(pre, m), x, y)), e, {==}, +c => L.eq_refl(c),
    +i => +j => l => linked_more(pre, m, i, j, l))

def values_more(+pre: C.Links(), +m: C.Links(), vs: P.Vals(), ws: P.Vals(), +e: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(G.same_values(more(pre, m), vs, ws)):
  match vs ws:
    case Nil{} Nil{}:
      {==}
    case Nil{} Con{w, wt}:
      e
    case Con{v, vt} Nil{}:
      e
    case Con{+v, +vt} Con{+w, +wt}:
      L.both_i(G.same_value(more(pre, m), v, w), G.same_values(more(pre, m), vt, wt),
        value_more(pre, m, v, w, L.both_l(G.same_value(m, v, w), G.same_values(m, vt, wt), e)),
        values_more(pre, m, vt, wt, L.both_r(G.same_value(m, v, w), G.same_values(m, vt, wt), e)))

def node_more(+pre: C.Links(), +m: C.Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>, +e: L.Is(G.same_node(m, a, b)))
  -> L.Is(G.same_node(more(pre, m), a, b)):
  match a b:
    case None{} b:
      e
    case Some{G.Node{k, vs}} None{}:
      e
    case Some{G.Node{+k, +vs}} Some{G.Node{+l, +ws}}:
      L.both_i(G.eq(k, l), G.same_values(more(pre, m), vs, ws), L.both_l(G.eq(k, l), G.same_values(m, vs, ws), e),
        values_more(pre, m, vs, ws, L.both_r(G.eq(k, l), G.same_values(m, vs, ws), e)))

# Two heaps matched by m.
def near(+m: C.Links(), +h: P.Heap(), +k: P.Heap()) -> Bool:
  G.both(G.one_to_one(m, m), G.same_nodes(m, m, h, k))

def near_unique(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), e: L.Is(near(m, h, k))) -> L.Is(G.one_to_one(m, m)):
  L.both_l(G.one_to_one(m, m), G.same_nodes(m, m, h, k), e)

def near_nodes(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), e: L.Is(near(m, h, k))) -> L.Is(G.same_nodes(m, m, h, k)):
  L.both_r(G.one_to_one(m, m), G.same_nodes(m, m, h, k), e)

# Matched heaps and matched roots are graphs of the same shape.
def near_iso(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +vs: P.Vals(), +ws: P.Vals(), +e: L.Is(near(m, h, k)),
    r: L.Is(G.same_values(m, vs, ws))) -> L.Is(G.isomorphic(m, G.Graph{h, vs}, G.Graph{k, ws})):
  M.iso_i(m, G.Graph{h, vs}, G.Graph{k, ws}, r, near_unique(m, h, k, e), near_nodes(m, h, k, e))

def near_form(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +vs: P.Vals(), +ws: P.Vals(), +e: L.Is(near(m, h, k)),
    r: L.Is(G.same_values(m, vs, ws)))
  -> {G.canonical(G.Graph{h, vs}) == G.canonical(G.Graph{k, ws}) : G.Graph}:
  C.same_shape(m, G.Graph{h, vs}, G.Graph{k, ws}, near_iso(m, h, k, vs, ws, e, r))

# Writing to matched objects
# --------------------------

def restock(n: Maybe<&2, G.Node>, vs: P.Vals()) -> Maybe<&2, G.Node>:
  match n:
    case None{}:
      None{}
    case Some{G.Node{l, old}}:
      Some{G.Node{l, vs}}

def find_stored(h: P.Heap(), i: Nat, -vs: P.Vals())
  -> {G.find(P.store(h, i, vs), i) == restock(G.find(h, i), vs) : Maybe<&2, G.Node>}:
  match h i:
    case Nil{} i:
      {==}
    case Con{G.Node{l, old}, t} 0n:
      {==}
    case Con{n, t} 1n+p:
      find_stored(t, p, vs)

def find_other(h: P.Heap(), i: Nat, k: Nat, -vs: P.Vals(), e: L.Not(G.eq(k, i)))
  -> {G.find(P.store(h, i, vs), k) == G.find(h, k) : Maybe<&2, G.Node>}:
  match h i k:
    case Nil{} i k:
      {==}
    case Con{G.Node{l, old}, t} 0n 0n:
      L.clash2({G.find(P.store(G.Node{l, old} <> t, 0n, vs), 0n) == Some{G.Node{l, old}} : Maybe<&2, G.Node>}, e)
    case Con{G.Node{l, old}, t} 0n 1n+q:
      {==}
    case Con{n, t} 1n+p 0n:
      {==}
    case Con{n, t} 1n+p 1n+q:
      find_other(t, p, q, vs, e)

def restock_same(+m: C.Links(), a: Maybe<&2, G.Node>, b: Maybe<&2, G.Node>, +vs: P.Vals(), +ws: P.Vals(),
    +e: L.Is(G.same_node(m, a, b)), +f: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(G.same_node(m, restock(a, vs), restock(b, ws))):
  match a b:
    case None{} b:
      L.clash(L.Is(False{}), e)
    case Some{G.Node{k, old}} None{}:
      e
    case Some{G.Node{+k, +old}} Some{G.Node{+l, +new}}:
      L.both_i(G.eq(k, l), G.same_values(m, vs, ws), L.both_l(G.eq(k, l), G.same_values(m, old, new), e), f)

# Node a of one heap and b of the other, after writing to i and j: `hit` says
# whether a is i, and then b is j.
def stored_node(hit: Bool, +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +i: Nat, +j: Nat, +a: Nat, +b: Nat,
    +vs: P.Vals(), +ws: P.Vals(), +x: {G.eq(a, i) == hit : Bool}, +y: {G.eq(b, j) == hit : Bool},
    +s: L.Is(G.same_node(m, G.find(h, a), G.find(k, b))), +f: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(G.same_node(m, G.find(P.store(h, i, vs), a), G.find(P.store(k, j, ws), b))):
  match hit:
    case False{}:
      %Equal.sym(Maybe<&2, G.Node>, G.find(P.store(h, i, vs), a), G.find(h, a), find_other(h, i, a, vs, x))
        : L.Is(G.same_node(m, _, G.find(P.store(k, j, ws), b)))
      %Equal.sym(Maybe<&2, G.Node>, G.find(P.store(k, j, ws), b), G.find(k, b), find_other(k, j, b, ws, y))
        : L.Is(G.same_node(m, G.find(h, a), _))
      s
    case True{}:
      %L.eq_sound(a, i, x) : L.Is(G.same_node(m, G.find(P.store(h, _, vs), a), G.find(P.store(k, j, ws), b)))
      %L.eq_sound(b, j, y) : L.Is(G.same_node(m, G.find(P.store(h, a, vs), a), G.find(P.store(k, _, ws), b)))
      %Equal.sym(Maybe<&2, G.Node>, G.find(P.store(h, a, vs), a), restock(G.find(h, a), vs), find_stored(h, a, vs))
        : L.Is(G.same_node(m, _, G.find(P.store(k, b, ws), b)))
      %Equal.sym(Maybe<&2, G.Node>, G.find(P.store(k, b, ws), b), restock(G.find(k, b), ws), find_stored(k, b, ws))
        : L.Is(G.same_node(m, restock(G.find(h, a), vs), _))
      restock_same(m, G.find(h, a), G.find(k, b), vs, ws, s, f)

def stored_nodes(todo: C.Links(), +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +i: Nat, +j: Nat, +vs: P.Vals(),
    +ws: P.Vals(), +l: L.Is(G.linked(m, i, j)), +o: L.Is(G.one_to_one(todo, m)), +s: L.Is(G.same_nodes(todo, m, h, k)),
    +f: L.Is(G.same_values(m, vs, ws))) -> L.Is(G.same_nodes(todo, m, P.store(h, i, vs), P.store(k, j, ws))):
  match todo:
    case Nil{}:
      {==}
    case Con{G.Link{+a, +b}, +t}:
      L.both_i(G.same_node(m, G.find(P.store(h, i, vs), a), G.find(P.store(k, j, ws), b)),
        G.same_nodes(t, m, P.store(h, i, vs), P.store(k, j, ws)),
        stored_node(G.eq(a, i), m, h, k, i, j, a, b, vs, ws, {==},
          Equal.sym(Bool, G.eq(a, i), G.eq(b, j),
            C.fit_linked(m, a, b, i, j, L.both_l(G.fits(m, a, b), G.one_to_one(t, m), o), l)),
          L.both_l(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s), f),
        stored_nodes(t, m, h, k, i, j, vs, ws, l, L.both_r(G.fits(m, a, b), G.one_to_one(t, m), o),
          L.both_r(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s), f))

def stored_near(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +i: Nat, +j: Nat, +vs: P.Vals(), +ws: P.Vals(),
    +l: L.Is(G.linked(m, i, j)), +e: L.Is(near(m, h, k)), +f: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(near(m, P.store(h, i, vs), P.store(k, j, ws))):
  L.both_i(G.one_to_one(m, m), G.same_nodes(m, m, P.store(h, i, vs), P.store(k, j, ws)), near_unique(m, h, k, e),
    stored_nodes(m, m, h, k, i, j, vs, ws, l, near_unique(m, h, k, e), near_nodes(m, h, k, e), f))

# Allocating
# ----------

def find_old(h: P.Heap(), -x: P.Heap(), i: Nat, e: L.Is(C.exists(G.find(h, i))))
  -> {G.find(G.join(G.Node, h, x), i) == G.find(h, i) : Maybe<&2, G.Node>}:
  match h i:
    case Nil{} i:
      L.clash({G.find(x, i) == None{} : Maybe<&2, G.Node>}, e)
    case Con{n, t} 0n:
      {==}
    case Con{n, t} 1n+p:
      find_old(t, x, p, e)

def find_new(h: P.Heap(), -n: G.Node) -> {G.find(G.join(G.Node, h, [n]), G.size(G.Node, h)) == Some{n} : Maybe<&2, G.Node>}:
  match h:
    case Nil{}:
      {==}
    case Con{x, t}:
      find_new(t, n)

def grown_nodes(todo: C.Links(), +m: C.Links(), +x: G.Link, +h: P.Heap(), +k: P.Heap(), +n: G.Node, +o: G.Node,
    +s: L.Is(G.same_nodes(todo, m, h, k)))
  -> L.Is(G.same_nodes(todo, x <> m, G.join(G.Node, h, [n]), G.join(G.Node, k, [o]))):
  match todo:
    case Nil{}:
      {==}
    case Con{G.Link{+a, +b}, +t}:
      +q = L.both_l(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s)
      L.both_i(G.same_node(x <> m, G.find(G.join(G.Node, h, [n]), a), G.find(G.join(G.Node, k, [o]), b)),
        G.same_nodes(t, x <> m, G.join(G.Node, h, [n]), G.join(G.Node, k, [o])),
        (%Equal.sym(Maybe<&2, G.Node>, G.find(G.join(G.Node, h, [n]), a), G.find(h, a),
            find_old(h, [n], a, C.left_exists(m, G.find(h, a), G.find(k, b), q)))
          : L.Is(G.same_node(x <> m, _, G.find(G.join(G.Node, k, [o]), b)))
        %Equal.sym(Maybe<&2, G.Node>, G.find(G.join(G.Node, k, [o]), b), G.find(k, b),
            find_old(k, [o], b, C.right_exists(m, G.find(h, a), G.find(k, b), q)))
          : L.Is(G.same_node(x <> m, G.find(h, a), _))
        node_more([x], m, G.find(h, a), G.find(k, b), q)),
        grown_nodes(t, m, x, h, k, n, o, L.both_r(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s)))

# Existing objects are not the new one.
def old_left(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +a: Nat, +b: Nat, e: L.Is(G.same_node(m, G.find(h, a), G.find(k, b))))
  -> L.Not(G.eq(G.size(G.Node, h), a)):
  L.lt_ne(a, G.size(G.Node, h), C.exists_below(h, a, C.left_exists(m, G.find(h, a), G.find(k, b), e)))

def old_right(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +a: Nat, +b: Nat, e: L.Is(G.same_node(m, G.find(h, a), G.find(k, b))))
  -> L.Not(G.eq(G.size(G.Node, k), b)):
  L.lt_ne(b, G.size(G.Node, k), C.exists_below(k, b, C.right_exists(m, G.find(h, a), G.find(k, b), e)))

def new_fits(todo: C.Links(), +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +s: L.Is(G.same_nodes(todo, m, h, k)))
  -> L.Is(G.fits(todo, G.size(G.Node, h), G.size(G.Node, k))):
  match todo:
    case Nil{}:
      {==}
    case Con{G.Link{+a, +b}, +t}:
      +q = L.both_l(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s)
      L.both_i(G.iff(G.eq(G.size(G.Node, h), a), G.eq(G.size(G.Node, k), b)), G.fits(t, G.size(G.Node, h), G.size(G.Node, k)),
        M.iff_both(G.eq(G.size(G.Node, h), a), G.eq(G.size(G.Node, k), b), old_left(m, h, k, a, b, q), old_right(m, h, k, a, b, q)),
        new_fits(t, m, h, k, L.both_r(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s)))

def old_unique(todo: C.Links(), +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +s: L.Is(G.same_nodes(todo, m, h, k)),
    +o: L.Is(G.one_to_one(todo, m))) -> L.Is(G.one_to_one(todo, G.Link{G.size(G.Node, h), G.size(G.Node, k)} <> m)):
  match todo:
    case Nil{}:
      {==}
    case Con{G.Link{+a, +b}, +t}:
      +n = G.size(G.Node, h)
      +l = G.size(G.Node, k)
      +q = L.both_l(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s)
      L.both_i(G.both(G.iff(G.eq(a, n), G.eq(b, l)), G.fits(m, a, b)), G.one_to_one(t, G.Link{n, l} <> m),
        L.both_i(G.iff(G.eq(a, n), G.eq(b, l)), G.fits(m, a, b),
          M.iff_both(G.eq(a, n), G.eq(b, l),
            L.same_false(G.eq(n, a), G.eq(a, n), L.eq_sym(n, a), old_left(m, h, k, a, b, q)),
            L.same_false(G.eq(l, b), G.eq(b, l), L.eq_sym(l, b), old_right(m, h, k, a, b, q))),
          L.both_l(G.fits(m, a, b), G.one_to_one(t, m), o)),
        old_unique(t, m, h, k, L.both_r(G.same_node(m, G.find(h, a), G.find(k, b)), G.same_nodes(t, m, h, k), s),
          L.both_r(G.fits(m, a, b), G.one_to_one(t, m), o)))

def new_near(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +l: Nat, +vs: P.Vals(), +ws: P.Vals(), +e: L.Is(near(m, h, k)),
    +f: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(near(G.Link{G.size(G.Node, h), G.size(G.Node, k)} <> m, G.join(G.Node, h, [G.Node{l, vs}]),
      G.join(G.Node, k, [G.Node{l, ws}]))):
  +a = G.size(G.Node, h)
  +b = G.size(G.Node, k)
  +m2 = {G.Link{a, b} <> m : C.Links()}
  +h2 = G.join(G.Node, h, [G.Node{l, vs}])
  +k2 = G.join(G.Node, k, [G.Node{l, ws}])
  +s = near_nodes(m, h, k, e)
  L.both_i(G.one_to_one(m2, m2), G.same_nodes(m2, m2, h2, k2),
    L.both_i(G.both(G.iff(G.eq(a, a), G.eq(b, b)), G.fits(m, a, b)), G.one_to_one(m, m2),
      L.both_i(G.iff(G.eq(a, a), G.eq(b, b)), G.fits(m, a, b),
        M.iff_yes(G.eq(a, a), G.eq(b, b), L.eq_refl(a), L.eq_refl(b)), new_fits(m, m, h, k, s)),
      old_unique(m, m, h, k, s, near_unique(m, h, k, e))),
    L.both_i(G.same_node(m2, G.find(h2, a), G.find(k2, b)), G.same_nodes(m, m2, h2, k2),
      (%Equal.sym(Maybe<&2, G.Node>, G.find(h2, a), Some{G.Node{l, vs}}, find_new(h, G.Node{l, vs}))
        : L.Is(G.same_node(m2, _, G.find(k2, b)))
      %Equal.sym(Maybe<&2, G.Node>, G.find(k2, b), Some{G.Node{l, ws}}, find_new(k, G.Node{l, ws}))
        : L.Is(G.same_node(m2, Some{G.Node{l, vs}}, _))
      L.both_i(G.eq(l, l), G.same_values(m2, vs, ws), L.eq_refl(l), values_more([G.Link{a, b}], m, vs, ws, f))),
      grown_nodes(m, m, G.Link{a, b}, h, k, G.Node{l, vs}, G.Node{l, ws}, s)))

# Values and outcomes
# -------------------

def locals_same(xs: L.Nats(), +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +e: L.Is(G.same_values(m, env, fnv)))
  -> L.Is(G.same_values(m, P.locals(xs, env), P.locals(xs, fnv))):
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      L.both_i(G.same_value(m, G.pick(env, x), G.pick(fnv, x)), G.same_values(m, P.locals(t, env), P.locals(t, fnv)),
        O.pick_same(m, env, fnv, x, e), locals_same(t, m, env, fnv, e))

def one_value(+m: C.Links(), +v: G.Value, +w: G.Value, e: L.Is(G.same_value(m, v, w))) -> L.Is(G.same_values(m, [v], [w])):
  L.both_i(G.same_value(m, v, w), True{}, e, {==})

def change_same(+m: C.Links(), vs: P.Vals(), ws: P.Vals(), i: Nat, +v: G.Value, +w: G.Value,
    +e: L.Is(G.same_values(m, vs, ws)), +f: L.Is(G.same_value(m, v, w)))
  -> L.Is(G.same_values(m, P.change(vs, i, v), P.change(ws, i, w))):
  match vs ws i:
    case Nil{} Nil{} i:
      {==}
    case Nil{} Con{x, xt} i:
      L.clash(L.Is(G.same_values(m, Nil{}, P.change(x <> xt, i, w))), e)
    case Con{x, xt} Nil{} i:
      L.clash(L.Is(G.same_values(m, P.change(x <> xt, i, v), Nil{})), e)
    case Con{+x, +xt} Con{+y, +yt} 0n:
      L.both_i(G.same_value(m, v, w), G.same_values(m, xt, yt), f,
        L.both_r(G.same_value(m, x, y), G.same_values(m, xt, yt), e))
    case Con{+x, +xt} Con{+y, +yt} 1n+p:
      +q = p
      L.both_i(G.same_value(m, x, y), G.same_values(m, P.change(xt, q, v), P.change(yt, q, w)),
        L.both_l(G.same_value(m, x, y), G.same_values(m, xt, yt), e),
        change_same(m, xt, yt, q, v, w, L.both_r(G.same_value(m, x, y), G.same_values(m, xt, yt), e), f))

def overwrite_same(+m: C.Links(), vs: P.Vals(), ws: P.Vals(), d: L.Nats(), +e: L.Is(G.same_values(m, vs, ws)))
  -> L.Is(G.same_values(m, P.overwrite(vs, d), P.overwrite(ws, d))):
  match vs ws d:
    case Nil{} Nil{} d:
      {==}
    case Nil{} Con{x, xt} d:
      L.clash(L.Is(G.same_values(m, Nil{}, P.overwrite(x <> xt, d))), e)
    case Con{x, xt} Nil{} d:
      L.clash(L.Is(G.same_values(m, P.overwrite(x <> xt, d), Nil{})), e)
    case Con{+x, +xt} Con{+y, +yt} Nil{}:
      e
    case Con{+x, +xt} Con{+y, +yt} Con{+c, +ct}:
      L.both_i(G.eq(c, c), G.same_values(m, P.overwrite(xt, ct), P.overwrite(yt, ct)), L.eq_refl(c),
        overwrite_same(m, xt, yt, ct, L.both_r(G.same_value(m, x, y), G.same_values(m, xt, yt), e)))

def same_out(+m: C.Links(), o: P.Out, q: P.Out) -> Bool:
  match o q:
    case P.Returned{v} P.Returned{w}:
      G.same_value(m, v, w)
    case P.Threw{v} P.Threw{w}:
      G.same_value(m, v, w)
    case P.Unfinished{} P.Unfinished{}:
      True{}
    case P.Strayed{} P.Strayed{}:
      True{}
    case _ _:
      False{}

def source(r: P.Res) -> P.Source:
  match r:
    case P.Res{o, h, s, xs}:
      s

# What a comparison looks at: the heap, or only what a snapshot of it holds.
def visible(gaps: Bool, h: P.Heap()) -> P.Heap():
  match gaps:
    case False{}:
      h
    case True{}:
      P.strip(h)

# Two results matched by an extension of m, with equal crossings.
type Sim<-gaps: Bool, -m: List<&2, G.Link>, -r: P.Res, -q: P.Res> is Data:
  Sim{
    pre: List<&2, G.Link>,
    heaps: {near(more(pre, m), visible(gaps, S.heap(r)), visible(gaps, S.heap(q))) == True{} : Bool},
    outs: {same_out(more(pre, m), S.out(r), S.out(q)) == True{} : Bool},
    sources: {source(r) == source(q) : P.Source},
    logs: {P.crossings(r) == P.crossings(q) : List<&2, P.Crossing>}}

def SimAct(m: C.Links(), a: P.Act, b: P.Act, s: P.Source) -> Data:
  Sim<False{}, m, P.done(a, s), P.done(b, s)>

def plus_same(+m: C.Links(), v: G.Value, w: G.Value, x: G.Value, y: G.Value, +e: L.Is(G.same_value(m, v, w)),
    +f: L.Is(G.same_value(m, x, y))) -> L.Is(same_out(m, P.plus(v, x), P.plus(w, y))):
  O.matched(m, v, w, a => b => L.Is(same_out(m, P.plus(a, x), P.plus(b, y))), e, {==},
    +c => O.matched(m, x, y, a => b => L.Is(same_out(m, P.plus(G.Prim{c}, a), P.plus(G.Prim{c}, b))), f, {==},
      +d => L.eq_refl(Nat.add(c, d)), +i => +j => l => {==}),
    +i => +j => l => {==})

def bit_same(+m: C.Links(), b: Bool) -> L.Is(G.same_value(m, P.bit(b), P.bit(b))):
  match b:
    case False{}:
      {==}
    case True{}:
      {==}

def held_same(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +a: Nat, +b: Nat, +e: L.Is(near(m, h, k)),
    l: L.Is(G.linked(m, a, b))) -> L.Is(G.same_values(m, G.held(G.find(h, a)), G.held(G.find(k, b)))):
  C.same_node_values(m, G.find(h, a), G.find(k, b), C.linked_node(m, m, h, k, a, b, near_nodes(m, h, k, e), l))

def get_same(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +i: Nat, +e: L.Is(near(m, h, k)), v: G.Value, w: G.Value,
    f: L.Is(G.same_value(m, v, w))) -> L.Is(same_out(m, P.get(v, h, i), P.get(w, k, i))):
  O.matched(m, v, w, a => b => L.Is(same_out(m, P.get(a, h, i), P.get(b, k, i))), f, {==}, +c => {==},
    +a => +b => l => O.pick_same(m, G.held(G.find(h, a)), G.held(G.find(k, b)), i, held_same(m, h, k, a, b, e, l)))

def quiet(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +o: P.Out, +q: P.Out, +s: P.Source, e: L.Is(near(m, h, k)),
    f: L.Is(same_out(m, o, q))) -> Sim<False{}, m, P.Res{o, h, s, Nil{}}, P.Res{q, k, s, Nil{}}>:
  Sim{Nil{}, e, f, {==}, {==}}

def put_same(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +i: Nat, +s: P.Source, +e: L.Is(near(m, h, k)), v: G.Value,
    w: G.Value, +x: G.Value, +y: G.Value, f: L.Is(G.same_value(m, v, w)), +g: L.Is(G.same_value(m, x, y)))
  -> SimAct(m, P.put(v, h, i, x), P.put(w, k, i, y), s):
  O.matched(m, v, w, a => b => SimAct(m, P.put(a, h, i, x), P.put(b, k, i, y), s), f,
    quiet(m, h, k, P.Threw{G.Prim{0n}}, P.Threw{G.Prim{0n}}, s, e, {==}),
    +c => quiet(m, h, k, P.Threw{G.Prim{0n}}, P.Threw{G.Prim{0n}}, s, e, {==}),
    +a => +b => +l => quiet(m, P.store(h, a, P.change(G.held(G.find(h, a)), i, x)),
      P.store(k, b, P.change(G.held(G.find(k, b)), i, y)), P.Returned{x}, P.Returned{y}, s,
      stored_near(m, h, k, a, b, P.change(G.held(G.find(h, a)), i, x), P.change(G.held(G.find(k, b)), i, y), l, e,
        change_same(m, G.held(G.find(h, a)), G.held(G.find(k, b)), i, x, y, held_same(m, h, k, a, b, e, l), g)), g))

def act_same(d: P.Step, +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +h: P.Heap(), +k: P.Heap(), +s: P.Source,
    +e: L.Is(near(m, h, k)), +f: L.Is(G.same_values(m, env, fnv)))
  -> SimAct(m, P.act(d, env, h), P.act(d, fnv, k), s):
  match d:
    case P.Local{+x}:
      quiet(m, h, k, P.Returned{G.pick(env, x)}, P.Returned{G.pick(fnv, x)}, s, e, O.pick_same(m, env, fnv, x, f))
    case P.Number{+n}:
      quiet(m, h, k, P.Returned{G.Prim{n}}, P.Returned{G.Prim{n}}, s, e, L.eq_refl(n))
    case P.Nothing{}:
      quiet(m, h, k, P.Returned{G.Null{}}, P.Returned{G.Null{}}, s, e, {==})
    case P.Same{+x, +y}:
      %O.identical_same(m, near_unique(m, h, k, e), G.pick(env, x), G.pick(fnv, x), G.pick(env, y), G.pick(fnv, y),
          O.pick_same(m, env, fnv, x, f), O.pick_same(m, env, fnv, y, f))
        : SimAct(m, P.Act{P.Returned{P.bit(G.identical(G.pick(env, x), G.pick(env, y)))}, h},
            P.Act{P.Returned{P.bit(_)}, k}, s)
      quiet(m, h, k, P.Returned{P.bit(G.identical(G.pick(env, x), G.pick(env, y)))},
        P.Returned{P.bit(G.identical(G.pick(env, x), G.pick(env, y)))}, s, e,
        bit_same(m, G.identical(G.pick(env, x), G.pick(env, y))))
    case P.Plus{+x, +y}:
      quiet(m, h, k, P.plus(G.pick(env, x), G.pick(env, y)), P.plus(G.pick(fnv, x), G.pick(fnv, y)), s, e,
        plus_same(m, G.pick(env, x), G.pick(fnv, x), G.pick(env, y), G.pick(fnv, y),
          O.pick_same(m, env, fnv, x, f), O.pick_same(m, env, fnv, y, f)))
    case P.New{+l, +xs}:
      +a = G.size(G.Node, h)
      +b = G.size(G.Node, k)
      Sim{[G.Link{a, b}], new_near(m, h, k, l, P.locals(xs, env), P.locals(xs, fnv), e, locals_same(xs, m, env, fnv, f)),
        L.either_il(G.both(G.eq(a, a), G.eq(b, b)), G.linked(m, a, b),
          L.both_i(G.eq(a, a), G.eq(b, b), L.eq_refl(a), L.eq_refl(b))),
        {==}, {==}}
    case P.Get{+x, +i}:
      quiet(m, h, k, P.get(G.pick(env, x), h, i), P.get(G.pick(fnv, x), k, i), s, e,
        get_same(m, h, k, i, e, G.pick(env, x), G.pick(fnv, x), O.pick_same(m, env, fnv, x, f)))
    case P.Put{+x, +i, +y}:
      put_same(m, h, k, i, s, e, G.pick(env, x), G.pick(fnv, x), G.pick(env, y), G.pick(fnv, y),
        O.pick_same(m, env, fnv, x, f), O.pick_same(m, env, fnv, y, f))
    case P.Throw{+x}:
      quiet(m, h, k, P.Threw{G.pick(env, x)}, P.Threw{G.pick(fnv, x)}, s, e, O.pick_same(m, env, fnv, x, f))

# Whole runs
# ----------

def said_same(ok: Bool, +c: Nat, +m: C.Links()) -> L.Is(same_out(m, P.said(ok, c), P.said(ok, c))):
  match ok:
    case False{}:
      L.eq_refl(c)
    case True{}:
      L.eq_refl(c)

def fill_near(+m: C.Links(), +h: P.Heap(), +k: P.Heap(), +d: L.Nats(), +e: L.Is(near(m, h, k)), v: G.Value, w: G.Value,
    f: L.Is(G.same_value(m, v, w))) -> L.Is(near(m, P.fill(v, h, d), P.fill(w, k, d))):
  O.matched(m, v, w, a => b => L.Is(near(m, P.fill(a, h, d), P.fill(b, k, d))), f, e, +c => e,
    +a => +b => +l => stored_near(m, h, k, a, b, P.overwrite(G.held(G.find(h, a)), d), P.overwrite(G.held(G.find(k, b)), d),
      l, e, overwrite_same(m, G.held(G.find(h, a)), G.held(G.find(k, b)), d, held_same(m, h, k, a, b, e, l))))

def answered_same(a: P.Answer, +m: C.Links(), +h: P.Heap(), +k: P.Heap(), +v: G.Value, +w: G.Value, -op: Nat,
    -sent: G.Graph, +e: L.Is(near(m, h, k)), +f: L.Is(G.same_value(m, v, w)))
  -> Sim<False{}, m, P.answered(a, h, v, op, sent), P.answered(a, k, w, op, sent)>:
  match a:
    case P.NoAnswer{}:
      Sim{Nil{}, e, {==}, {==}, {==}}
    case P.Answer{P.Reply{+ok, +c, +d}, s}:
      Sim{Nil{}, fill_near(m, h, k, d, e, v, w, f), said_same(ok, c, m), {==}, {==}}

# What a second part needs: it starts from states matched by some m2.
def SimNext(-gaps: Bool, j: R.Next(), i: R.Next(), +env: P.Vals(), +fnv: P.Vals()) -> Type:
  @+m2: C.Links() -> @+v: G.Value -> @+w: G.Value -> @+h: P.Heap() -> @+k: P.Heap() -> @+s: P.Source
    -> @e: L.Is(near(m2, visible(gaps, h), visible(gaps, k))) -> @f: L.Is(G.same_values(m2, v <> env, w <> fnv)) -> Sim<gaps, m2, j(v, h, s), i(w, k, s)>

def sim_prefix(-gaps: Bool, +m: C.Links(), +pre: C.Links(), +xs: R.Xs(), r: P.Res, q: P.Res, s: Sim<gaps, more(pre, m), r, q>)
  -> Sim<gaps, m, P.prefix(xs, r), P.prefix(xs, q)>:
  match r q s:
    case P.Res{+o, +h, a, +ys} P.Res{+u, +k, b, +zs} Sim{+pre2, +heaps, +outs, +srcs, +logs}:
      Sim{more(pre2, pre),
        (%Equal.sym(C.Links(), more(more(pre2, pre), m), more(pre2, more(pre, m)), L.join_assoc(G.Link, pre2, pre, m))
          : L.Is(near(_, visible(gaps, h), visible(gaps, k)))
        heaps),
        (%Equal.sym(C.Links(), more(more(pre2, pre), m), more(pre2, more(pre, m)), L.join_assoc(G.Link, pre2, pre, m))
          : L.Is(same_out(_, o, u))
        outs),
        srcs,
        Equal.cong(R.Xs(), R.Xs(), x => G.join(P.Crossing, xs, x), ys, zs, logs)}

def sim_second(-gaps: Bool, +m: C.Links(), +pre: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +xs: R.Xs(), +ys: R.Xs(), +v: G.Value,
    +w: G.Value, +h: P.Heap(), +k: P.Heap(), +a: P.Source, +b: P.Source, j: R.Next(), i: R.Next(),
    +f: L.Is(G.same_values(m, env, fnv)), +heaps: L.Is(near(more(pre, m), visible(gaps, h), visible(gaps, k))),
    +outs: L.Is(G.same_value(more(pre, m), v, w)), +srcs: {a == b : P.Source}, +logs: {xs == ys : R.Xs()},
    n: SimNext(gaps, j, i, env, fnv)) -> Sim<gaps, m, P.prefix(xs, j(v, h, a)), P.prefix(ys, i(w, k, b))>:
  %srcs : Sim<gaps, m, P.prefix(xs, j(v, h, a)), P.prefix(ys, i(w, k, _))>
  %logs : Sim<gaps, m, P.prefix(xs, j(v, h, a)), P.prefix(_, i(w, k, a))>
  sim_prefix(gaps, m, pre, xs, j(v, h, a), i(w, k, a),
    n(more(pre, m), v, w, h, k, a, heaps,
      L.both_i(G.same_value(more(pre, m), v, w), G.same_values(more(pre, m), env, fnv), outs, values_more(pre, m, env, fnv, f))))

def sim_next(-gaps: Bool, +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), r: P.Res, q: P.Res, j: R.Next(), i: R.Next(),
    +f: L.Is(G.same_values(m, env, fnv)), s: Sim<gaps, m, r, q>, n: SimNext(gaps, j, i, env, fnv))
  -> Sim<gaps, m, P.next(r, j), P.next(q, i)>:
  match r q s:
    case P.Res{P.Returned{+v}, +h, +a, +xs} P.Res{P.Returned{+w}, +k, +b, +ys} Sim{+pre, +heaps, +outs, +srcs, +logs}:
      sim_second(gaps, m, pre, env, fnv, xs, ys, v, w, h, k, a, b, j, i, f, heaps, outs, srcs, logs, n)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} s:
      s
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} s:
      s
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} s:
      s
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Returned{v}, h, a, xs}, j), P.next(P.Res{P.Threw{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Returned{v}, h, a, xs}, j), P.next(P.Res{P.Unfinished{}, k, b, ys}, i)>, outs)
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Returned{v}, h, a, xs}, j), P.next(P.Res{P.Strayed{}, k, b, ys}, i)>, outs)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Threw{v}, h, a, xs}, j), P.next(P.Res{P.Returned{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Threw{v}, h, a, xs}, j), P.next(P.Res{P.Unfinished{}, k, b, ys}, i)>, outs)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Threw{v}, h, a, xs}, j), P.next(P.Res{P.Strayed{}, k, b, ys}, i)>, outs)
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Unfinished{}, h, a, xs}, j), P.next(P.Res{P.Returned{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Unfinished{}, h, a, xs}, j), P.next(P.Res{P.Threw{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Unfinished{}, h, a, xs}, j), P.next(P.Res{P.Strayed{}, k, b, ys}, i)>, outs)
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Strayed{}, h, a, xs}, j), P.next(P.Res{P.Returned{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Strayed{}, h, a, xs}, j), P.next(P.Res{P.Threw{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.next(P.Res{P.Strayed{}, h, a, xs}, j), P.next(P.Res{P.Unfinished{}, k, b, ys}, i)>, outs)

def sim_rescue(-gaps: Bool, +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), r: P.Res, q: P.Res, j: R.Next(), i: R.Next(),
    +f: L.Is(G.same_values(m, env, fnv)), s: Sim<gaps, m, r, q>, n: SimNext(gaps, j, i, env, fnv))
  -> Sim<gaps, m, P.rescue(r, j), P.rescue(q, i)>:
  match r q s:
    case P.Res{P.Threw{+v}, +h, +a, +xs} P.Res{P.Threw{+w}, +k, +b, +ys} Sim{+pre, +heaps, +outs, +srcs, +logs}:
      sim_second(gaps, m, pre, env, fnv, xs, ys, v, w, h, k, a, b, j, i, f, heaps, outs, srcs, logs, n)
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} s:
      s
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} s:
      s
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} s:
      s
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Returned{v}, h, a, xs}, j), P.rescue(P.Res{P.Threw{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Returned{v}, h, a, xs}, j), P.rescue(P.Res{P.Unfinished{}, k, b, ys}, i)>, outs)
    case P.Res{P.Returned{v}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Returned{v}, h, a, xs}, j), P.rescue(P.Res{P.Strayed{}, k, b, ys}, i)>, outs)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Threw{v}, h, a, xs}, j), P.rescue(P.Res{P.Returned{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Threw{v}, h, a, xs}, j), P.rescue(P.Res{P.Unfinished{}, k, b, ys}, i)>, outs)
    case P.Res{P.Threw{v}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Threw{v}, h, a, xs}, j), P.rescue(P.Res{P.Strayed{}, k, b, ys}, i)>, outs)
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Unfinished{}, h, a, xs}, j), P.rescue(P.Res{P.Returned{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Unfinished{}, h, a, xs}, j), P.rescue(P.Res{P.Threw{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Unfinished{}, h, a, xs} P.Res{P.Strayed{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Unfinished{}, h, a, xs}, j), P.rescue(P.Res{P.Strayed{}, k, b, ys}, i)>, outs)
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Returned{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Strayed{}, h, a, xs}, j), P.rescue(P.Res{P.Returned{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Threw{w}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Strayed{}, h, a, xs}, j), P.rescue(P.Res{P.Threw{w}, k, b, ys}, i)>, outs)
    case P.Res{P.Strayed{}, h, a, xs} P.Res{P.Unfinished{}, k, b, ys} Sim{pre, heaps, outs, srcs, logs}:
      L.clash(Sim<gaps, m, P.rescue(P.Res{P.Strayed{}, h, a, xs}, j), P.rescue(P.Res{P.Unfinished{}, k, b, ys}, i)>, outs)

def truthy_same(+m: C.Links(), v: G.Value, w: G.Value, e: L.Is(G.same_value(m, v, w))) -> {P.truthy(v) == P.truthy(w) : Bool}:
  O.matched(m, v, w, a => b => {P.truthy(a) == P.truthy(b) : Bool}, e, {==}, +c => {==}, +i => +j => l => {==})

def moved(fuel: Nat, code: P.Code, +p: P.Program(), +m: C.Links(), +env: P.Vals(), +fnv: P.Vals(), +h: P.Heap(),
    +k: P.Heap(), +s: P.Source, +e: L.Is(near(m, h, k)), +f: L.Is(G.same_values(m, env, fnv)))
  -> Sim<False{}, m, P.run(fuel, code, p, env, h, s), P.run(fuel, code, p, fnv, k, s)>:
  match fuel code:
    case 0n code:
      quiet(m, h, k, P.Unfinished{}, P.Unfinished{}, s, e, {==})
    case 1n+g P.Do{+d}:
      act_same(d, m, env, fnv, h, k, s, e, f)
    case 1n+g P.Let{+a, +b}:
      +g1 = g
      sim_next(False{}, m, env, fnv, P.run(g1, a, p, env, h, s), P.run(g1, a, p, fnv, k, s),
        v => h2 => s2 => P.run(g1, b, p, v <> env, h2, s2), v => h2 => s2 => P.run(g1, b, p, v <> fnv, h2, s2), f,
        moved(g1, a, p, m, env, fnv, h, k, s, e, f),
        +m2 => +v => +w => +h2 => +k2 => +s2 => e2 => f2 => moved(g1, b, p, m2, v <> env, w <> fnv, h2, k2, s2, e2, f2))
    case 1n+g P.If{+x, +a, +b}:
      +g1 = g
      %truthy_same(m, G.pick(env, x), G.pick(fnv, x), O.pick_same(m, env, fnv, x, f))
        : Sim<False{}, m, P.run(g1, P.branch(P.truthy(G.pick(env, x)), a, b), p, env, h, s),
            P.run(g1, P.branch(_, a, b), p, fnv, k, s)>
      moved(g1, P.branch(P.truthy(G.pick(env, x)), a, b), p, m, env, fnv, h, k, s, e, f)
    case 1n+g P.Call{+c, +xs}:
      moved(g, P.body(p, c), p, m, P.locals(xs, env), P.locals(xs, fnv), h, k, s, e, locals_same(xs, m, env, fnv, f))
    case 1n+g P.Ask{+op, +x}:
      +v = G.pick(env, x)
      +w = G.pick(fnv, x)
      +l = O.pick_same(m, env, fnv, x, f)
      +sent = G.canonical(G.Graph{h, [v]})
      %near_form(m, h, k, [v], [w], e, one_value(m, v, w, l))
        : Sim<False{}, m, P.answered(P.ask(s, op, sent), h, v, op, sent), P.answered(P.ask(s, op, _), k, w, op, _)>
      answered_same(P.ask(s, op, sent), m, h, k, v, w, op, sent, e, l)
    case 1n+g P.Try{+a, +b}:
      +g1 = g
      sim_rescue(False{}, m, env, fnv, P.run(g1, a, p, env, h, s), P.run(g1, a, p, fnv, k, s),
        v => h2 => s2 => P.run(g1, b, p, v <> env, h2, s2), v => h2 => s2 => P.run(g1, b, p, v <> fnv, h2, s2), f,
        moved(g1, a, p, m, env, fnv, h, k, s, e, f),
        +m2 => +v => +w => +h2 => +k2 => +s2 => e2 => f2 => moved(g1, b, p, m2, v <> env, w <> fnv, h2, k2, s2, e2, f2))
