import Base
import ./graph.bend as G
import ./lemmas.bend as L

# One unit of fuel per node is enough for the breadth-first walk: at every step
# the fuel left is exactly the length of the queue plus the unseen nodes.

def count(seen: Bool, n: Nat) -> Nat:
  match seen:
    case False{}:
      1n+n
    case True{}:
      n

# How many of the nodes 0 .. n-1 are not in xs.
def unseen(n: Nat, +xs: L.Nats()) -> Nat:
  match n:
    case 0n:
      0n
    case 1n+p:
      +q = p
      count(G.has(xs, q), unseen(q, xs))

def all_below(xs: L.Nats(), +n: Nat) -> Bool:
  match xs:
    case Nil{}:
      True{}
    case Con{x, t}:
      G.both(G.lt(x, n), all_below(t, n))

def either_assoc(a: Bool, -b: Bool, -c: Bool)
  -> {G.either(G.either(a, b), c) == G.either(a, G.either(b, c)) : Bool}:
  match a:
    case False{}:
      {==}
    case True{}:
      {==}

def has_join(xs: L.Nats(), +ys: L.Nats(), +i: Nat)
  -> {G.has(G.join(Nat, xs, ys), i) == G.either(G.has(xs, i), G.has(ys, i)) : Bool}:
  match xs:
    case Nil{}:
      {==}
    case Con{+x, +t}:
      %Equal.sym(Bool, G.has(G.join(Nat, t, ys), i), G.either(G.has(t, i), G.has(ys, i)), has_join(t, ys, i))
        : {G.either(G.eq(i, x), _)
            == G.either(G.either(G.eq(i, x), G.has(t, i)), G.has(ys, i)) : Bool}
      Equal.sym(Bool, G.either(G.either(G.eq(i, x), G.has(t, i)), G.has(ys, i)),
        G.either(G.eq(i, x), G.either(G.has(t, i), G.has(ys, i))),
        either_assoc(G.eq(i, x), G.has(t, i), G.has(ys, i)))

def either_no(a: Bool, -b: Bool, e: L.Not(b)) -> {G.either(a, b) == a : Bool}:
  match a:
    case False{}:
      e
    case True{}:
      {==}

# Adding i changes the answer only for i.
def has_other(+xs: L.Nats(), +i: Nat, +p: Nat, +e: L.Not(G.eq(p, i)))
  -> {G.has(G.join(Nat, xs, [i]), p) == G.has(xs, p) : Bool}:
  Equal.trans(Bool, G.has(G.join(Nat, xs, [i]), p), G.either(G.has(xs, p), G.has([i], p)),
    G.has(xs, p), has_join(xs, [i], p),
    either_no(G.has(xs, p), G.has([i], p), L.either_false(G.eq(p, i), False{}, e, {==})))

def has_new(+xs: L.Nats(), +i: Nat) -> L.Is(G.has(G.join(Nat, xs, [i]), i)):
  %Equal.sym(Bool, G.has(G.join(Nat, xs, [i]), i), G.either(G.has(xs, i), G.has([i], i)), has_join(xs, [i], i))
    : L.Is(_)
  L.either_ir(G.has(xs, i), G.has([i], i), L.either_il(G.eq(i, i), False{}, L.eq_refl(i)))

def not_below_ne(i: Nat, p: Nat, e: L.Not(G.lt(i, 1n+p))) -> L.Not(G.eq(p, i)):
  match i p:
    case 0n 0n:
      L.clash2(L.Not(True{}), e)
    case 0n 1n+q:
      L.clash2(L.Not(False{}), e)
    case 1n+j 0n:
      {==}
    case 1n+j 1n+q:
      not_below_ne(j, q, e)

def not_below_less(i: Nat, p: Nat, e: L.Not(G.lt(i, 1n+p))) -> L.Not(G.lt(i, p)):
  match i p:
    case 0n 0n:
      {==}
    case 0n 1n+q:
      e
    case 1n+j 0n:
      {==}
    case 1n+j 1n+q:
      not_below_less(j, q, e)

def not_below_self(i: Nat) -> L.Not(G.lt(i, i)):
  match i:
    case 0n:
      {==}
    case 1n+p:
      not_below_self(p)

# A node beyond n does not change the count.
def unseen_same(n: Nat, +xs: L.Nats(), +i: Nat, +e: L.Not(G.lt(i, n)))
  -> {unseen(n, G.join(Nat, xs, [i])) == unseen(n, xs) : Nat}:
  match n:
    case 0n:
      {==}
    case 1n+p:
      +q = p
      %Equal.sym(Bool, G.has(G.join(Nat, xs, [i]), q), G.has(xs, q),
          has_other(xs, i, q, not_below_ne(i, q, e)))
        : {count(_, unseen(q, G.join(Nat, xs, [i]))) == count(G.has(xs, q), unseen(q, xs)) : Nat}
      Equal.cong(Nat, Nat, r => count(G.has(xs, q), r), unseen(q, G.join(Nat, xs, [i])), unseen(q, xs),
        unseen_same(q, xs, i, not_below_less(i, q, e)))

def count_succ(b: Bool, -n: Nat) -> {1n+count(b, n) == count(b, 1n+n) : Nat}:
  match b:
    case False{}:
      {==}
    case True{}:
      {==}

def unseen_add.at(hit: Bool, +p: Nat, +xs: L.Nats(), +i: Nat, +h: {G.eq(p, i) == hit : Bool},
    +e: L.Is(G.lt(i, 1n+p)), +f: L.Not(G.has(xs, i)),
    ih: @x: L.Is(G.lt(i, p)) -> {1n+unseen(p, G.join(Nat, xs, [i])) == unseen(p, xs) : Nat})
  -> {1n+unseen(1n+p, G.join(Nat, xs, [i])) == unseen(1n+p, xs) : Nat}:
  match hit:
    case False{}:
      %Equal.sym(Bool, G.has(G.join(Nat, xs, [i]), p), G.has(xs, p), has_other(xs, i, p, h))
        : {1n+count(_, unseen(p, G.join(Nat, xs, [i]))) == count(G.has(xs, p), unseen(p, xs)) : Nat}
      %ih(L.lt_last(i, p, e, h))
        : {1n+count(G.has(xs, p), unseen(p, G.join(Nat, xs, [i]))) == count(G.has(xs, p), _) : Nat}
      count_succ(G.has(xs, p), unseen(p, G.join(Nat, xs, [i])))
    case True{}:
      %Equal.sym(Nat, p, i, L.eq_sound(p, i, h))
        : {1n+unseen(1n+_, G.join(Nat, xs, [i])) == unseen(1n+_, xs) : Nat}
      %Equal.sym(Bool, G.has(G.join(Nat, xs, [i]), i), True{}, has_new(xs, i))
        : {1n+count(_, unseen(i, G.join(Nat, xs, [i]))) == count(G.has(xs, i), unseen(i, xs)) : Nat}
      %Equal.sym(Bool, G.has(xs, i), False{}, f)
        : {1n+unseen(i, G.join(Nat, xs, [i])) == count(_, unseen(i, xs)) : Nat}
      Equal.cong(Nat, Nat, x => 1n+x, unseen(i, G.join(Nat, xs, [i])), unseen(i, xs),
        unseen_same(i, xs, i, not_below_self(i)))

def lt_none(i: Nat, e: L.Is(G.lt(i, 0n))) -> L.Is(False{}):
  match i:
    case 0n:
      e
    case 1n+p:
      e

# Seeing a new node leaves one node less to see.
def unseen_add(n: Nat, +xs: L.Nats(), +i: Nat, +e: L.Is(G.lt(i, n)), +f: L.Not(G.has(xs, i)))
  -> {1n+unseen(n, G.join(Nat, xs, [i])) == unseen(n, xs) : Nat}:
  match n:
    case 0n:
      L.clash({1n == 0n : Nat}, lt_none(i, e))
    case 1n+p:
      +q = p
      unseen_add.at(G.eq(q, i), q, xs, i, {==}, e, f, x => unseen_add(q, xs, i, x, f))

def unseen_none(n: Nat) -> {unseen(n, Nil{}) == n : Nat}:
  match n:
    case 0n:
      {==}
    case 1n+p:
      +q = p
      Equal.cong(Nat, Nat, x => 1n+x, unseen(q, Nil{}), q, unseen_none(q))

# seen ++ (i <> new) is (seen ++ [i]) ++ new.
def join_one(+xs: L.Nats(), +i: Nat, +ys: L.Nats())
  -> {G.join(Nat, G.join(Nat, xs, [i]), ys) == G.join(Nat, xs, i <> ys) : L.Nats()}:
  L.join_assoc(Nat, xs, [i], ys)

def Counted(+n: Nat, +new: L.Nats(), +seen: L.Nats()) -> Data:
  {Nat.add(G.size(Nat, new), unseen(n, G.join(Nat, seen, new))) == unseen(n, seen) : Nat}

def discover_count.step(hit: Bool, +i: Nat, +vt: List<&2, G.Value>, +seen: L.Nats(), +n: Nat,
    +h: {G.has(seen, i) == hit : Bool},
    +b: L.Is(all_below(G.discover.step(hit, i, seen, s => G.discover(vt, s)), n)),
    ih: @+s: L.Nats() -> @x: L.Is(all_below(G.discover(vt, s), n)) -> Counted(n, G.discover(vt, s), s))
  -> Counted(n, G.discover.step(hit, i, seen, s => G.discover(vt, s)), seen):
  match hit:
    case False{}:
      +s = G.join(Nat, seen, [i])
      %join_one(seen, i, G.discover(vt, s))
        : {1n+Nat.add(G.size(Nat, G.discover(vt, s)), unseen(n, _)) == unseen(n, seen) : Nat}
      %unseen_add(n, seen, i, L.both_l(G.lt(i, n), all_below(G.discover(vt, s), n), b), h)
        : {1n+Nat.add(G.size(Nat, G.discover(vt, s)), unseen(n, G.join(Nat, s, G.discover(vt, s)))) == _ : Nat}
      Equal.cong(Nat, Nat, x => 1n+x,
        Nat.add(G.size(Nat, G.discover(vt, s)), unseen(n, G.join(Nat, s, G.discover(vt, s)))),
        unseen(n, s), ih(s, L.both_r(G.lt(i, n), all_below(G.discover(vt, s), n), b)))
    case True{}:
      ih(seen, b)

# Everything discovered was unseen before and is seen after.
def discover_count(vs: List<&2, G.Value>, +seen: L.Nats(), +n: Nat,
    +b: L.Is(all_below(G.discover(vs, seen), n))) -> Counted(n, G.discover(vs, seen), seen):
  match vs:
    case Nil{}:
      Equal.cong(L.Nats(), Nat, x => unseen(n, x), G.join(Nat, seen, Nil{}), seen, L.join_nil(Nat, seen))
    case Con{G.Null{}, t}:
      discover_count(t, seen, n, b)
    case Con{G.Prim{c}, t}:
      discover_count(t, seen, n, b)
    case Con{G.Ref{+i}, +t}:
      discover_count.step(G.has(seen, i), i, t, seen, n, {==}, b,
        +s => x => discover_count(t, s, n, x))

# The invariant of the walk.
def Enough(+n: Nat, +fuel: Nat, +todo: L.Nats(), +seen: L.Nats()) -> Data:
  {fuel == Nat.add(G.size(Nat, todo), unseen(n, seen)) : Nat}

def enough_start(+n: Nat, +vs: List<&2, G.Value>, +b: L.Is(all_below(G.discover(vs, Nil{}), n)))
  -> Enough(n, n, G.discover(vs, Nil{}), G.discover(vs, Nil{})):
  Equal.trans(Nat, n, unseen(n, Nil{}),
    Nat.add(G.size(Nat, G.discover(vs, Nil{})), unseen(n, G.discover(vs, Nil{}))),
    Equal.sym(Nat, unseen(n, Nil{}), n, unseen_none(n)),
    Equal.sym(Nat, Nat.add(G.size(Nat, G.discover(vs, Nil{})), unseen(n, G.discover(vs, Nil{}))),
      unseen(n, Nil{}), discover_count(vs, Nil{}, n, b)))

def enough_step(+n: Nat, +f: Nat, +i: Nat, +rest: L.Nats(), +seen: L.Nats(),
    +vs: List<&2, G.Value>, +b: L.Is(all_below(G.discover(vs, seen), n)),
    +e: Enough(n, 1n+f, i <> rest, seen))
  -> Enough(n, f, G.join(Nat, rest, G.discover(vs, seen)), G.join(Nat, seen, G.discover(vs, seen))):
  +new = G.discover(vs, seen)
  %Equal.sym(Nat, G.size(Nat, G.join(Nat, rest, new)), Nat.add(G.size(Nat, rest), G.size(Nat, new)),
      L.size_join(Nat, rest, new))
    : {f == Nat.add(_, unseen(n, G.join(Nat, seen, new))) : Nat}
  %Equal.sym(Nat, Nat.add(Nat.add(G.size(Nat, rest), G.size(Nat, new)), unseen(n, G.join(Nat, seen, new))),
      Nat.add(G.size(Nat, rest), Nat.add(G.size(Nat, new), unseen(n, G.join(Nat, seen, new)))),
      L.add_assoc(G.size(Nat, rest), G.size(Nat, new), unseen(n, G.join(Nat, seen, new))))
    : {f == _ : Nat}
  %Equal.sym(Nat, Nat.add(G.size(Nat, new), unseen(n, G.join(Nat, seen, new))), unseen(n, seen),
      discover_count(vs, seen, n, b))
    : {f == Nat.add(G.size(Nat, rest), _) : Nat}
  L.succ_inj(f, Nat.add(G.size(Nat, rest), unseen(n, seen)), e)
