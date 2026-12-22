import Base
import ./graph.bend as G

# Facts about booleans, numbers and lists that the proofs share.

def Is(b: Bool) -> Data:
  {b == True{} : Bool}

def Not(b: Bool) -> Data:
  {b == False{} : Bool}

def Nats() -> Data:
  List<&2, Nat>

# Booleans
# --------

def clash.at(b: Bool) -> Type:
  match b:
    case False{}:
      Unit
    case True{}:
      Empty

# False is not True: anything follows.
def clash(-P: Type, e: Is(False{})) -> P:
  Empty.absurd(P, (%e : clash.at(_); Unit{}))

def clash2(-P: Type, e: Not(True{})) -> P:
  clash(P, Equal.sym(Bool, True{}, False{}, e))

def clash3(-P: Type, -b: Bool, t: Is(b), f: Not(b)) -> P:
  clash(P, Equal.trans(Bool, False{}, b, True{}, Equal.sym(Bool, b, False{}, f), t))

def both_l(a: Bool, -b: Bool, e: Is(G.both(a, b))) -> Is(a):
  match a:
    case False{}:
      e
    case True{}:
      {==}

def both_r(a: Bool, -b: Bool, e: Is(G.both(a, b))) -> Is(b):
  match a:
    case False{}:
      clash(Is(b), e)
    case True{}:
      e

def both_i(a: Bool, -b: Bool, ea: Is(a), eb: Is(b)) -> Is(G.both(a, b)):
  match a:
    case False{}:
      ea
    case True{}:
      eb

def either_l(a: Bool, -b: Bool, e: Not(G.either(a, b))) -> Not(a):
  match a:
    case False{}:
      {==}
    case True{}:
      e

def either_r(a: Bool, -b: Bool, e: Not(G.either(a, b))) -> Not(b):
  match a:
    case False{}:
      e
    case True{}:
      clash2(Not(b), e)

def either_false(a: Bool, -b: Bool, ea: Not(a), eb: Not(b)) -> Not(G.either(a, b)):
  match a:
    case False{}:
      eb
    case True{}:
      ea

def either_il(a: Bool, -b: Bool, e: Is(a)) -> Is(G.either(a, b)):
  match a:
    case False{}:
      clash(Is(b), e)
    case True{}:
      {==}

def either_ir(a: Bool, -b: Bool, e: Is(b)) -> Is(G.either(a, b)):
  match a:
    case False{}:
      e
    case True{}:
      {==}

def iff_eq(a: Bool, b: Bool, e: Is(G.iff(a, b))) -> {a == b : Bool}:
  match a b:
    case False{} False{}:
      {==}
    case False{} True{}:
      clash({False{} == True{} : Bool}, e)
    case True{} False{}:
      clash({True{} == False{} : Bool}, e)
    case True{} True{}:
      {==}

def iff_refl(a: Bool) -> Is(G.iff(a, a)):
  match a:
    case False{}:
      {==}
    case True{}:
      {==}

def not_not(a: Bool, e: Is(Bool.not(a))) -> Not(a):
  match a:
    case False{}:
      {==}
    case True{}:
      clash(Not(True{}), e)

def not_i(a: Bool, e: Not(a)) -> Is(Bool.not(a)):
  match a:
    case False{}:
      {==}
    case True{}:
      clash2(Is(False{}), e)

# Follow an equality from a known answer.
def same_true(-a: Bool, -b: Bool, e: {a == b : Bool}, t: Is(a)) -> Is(b):
  Equal.trans(Bool, b, a, True{}, Equal.sym(Bool, a, b, e), t)

def same_false(-a: Bool, -b: Bool, e: {a == b : Bool}, t: Not(a)) -> Not(b):
  Equal.trans(Bool, b, a, False{}, Equal.sym(Bool, a, b, e), t)

# Numbers
# -------

def eq_sound(a: Nat, b: Nat, e: Is(G.eq(a, b))) -> {a == b : Nat}:
  match a b:
    case 0n 0n:
      {==}
    case 0n 1n+q:
      clash({0n == 1n+q : Nat}, e)
    case 1n+p 0n:
      clash({1n+p == 0n : Nat}, e)
    case 1n+p 1n+q:
      Equal.cong(Nat, Nat, x => 1n+x, p, q, eq_sound(p, q, e))

def eq_refl(a: Nat) -> Is(G.eq(a, a)):
  match a:
    case 0n:
      {==}
    case 1n+p:
      eq_refl(p)

def eq_sym(a: Nat, b: Nat) -> {G.eq(a, b) == G.eq(b, a) : Bool}:
  match a b:
    case 0n 0n:
      {==}
    case 0n 1n+q:
      {==}
    case 1n+p 0n:
      {==}
    case 1n+p 1n+q:
      eq_sym(p, q)

def lt_ne(a: Nat, b: Nat, e: Is(G.lt(a, b))) -> Not(G.eq(b, a)):
  match a b:
    case 0n 0n:
      clash(Not(True{}), e)
    case 0n 1n+q:
      {==}
    case 1n+p 0n:
      {==}
    case 1n+p 1n+q:
      lt_ne(p, q, e)

def lt_zero(p: Nat, e: Is(G.lt(1n+p, 1n))) -> Is(False{}):
  match p:
    case 0n:
      e
    case 1n+q:
      e

# Below n + 1 and not n: below n.
def lt_last(a: Nat, n: Nat, e: Is(G.lt(a, 1n+n)), f: Not(G.eq(n, a))) -> Is(G.lt(a, n)):
  match a n:
    case 0n 0n:
      clash2(Is(False{}), f)
    case 0n 1n+m:
      {==}
    case 1n+p 0n:
      lt_zero(p, e)
    case 1n+p 1n+m:
      lt_last(p, m, e, f)

def pred(n: Nat) -> Nat:
  match n:
    case 0n:
      0n
    case 1n+p:
      p

def succ_inj(-a: Nat, -b: Nat, e: {1n+a == 1n+b : Nat}) -> {a == b : Nat}:
  Equal.cong(Nat, Nat, pred, 1n+a, 1n+b, e)

def is_zero(n: Nat) -> Bool:
  match n:
    case 0n:
      True{}
    case 1n+p:
      False{}

def zero_not_succ(-P: Type, -a: Nat, e: {0n == 1n+a : Nat}) -> P:
  clash(P, Equal.sym(Bool, True{}, False{}, Equal.cong(Nat, Bool, is_zero, 0n, 1n+a, e)))

def add_zero(a: Nat) -> {Nat.add(a, 0n) == a : Nat}:
  match a:
    case 0n:
      {==}
    case 1n+p:
      Equal.cong(Nat, Nat, x => 1n+x, Nat.add(p, 0n), p, add_zero(p))

def add_succ(a: Nat, -b: Nat) -> {Nat.add(a, 1n+b) == 1n+Nat.add(a, b) : Nat}:
  match a:
    case 0n:
      {==}
    case 1n+p:
      Equal.cong(Nat, Nat, x => 1n+x, Nat.add(p, 1n+b), 1n+Nat.add(p, b), add_succ(p, b))

def add_assoc(a: Nat, -b: Nat, -c: Nat)
  -> {Nat.add(Nat.add(a, b), c) == Nat.add(a, Nat.add(b, c)) : Nat}:
  match a:
    case 0n:
      {==}
    case 1n+p:
      Equal.cong(Nat, Nat, x => 1n+x, Nat.add(Nat.add(p, b), c), Nat.add(p, Nat.add(b, c)),
        add_assoc(p, b, c))

# Lists
# -----

def cons(-A: Data, -x: A, -xs: List<&2, A>, -ys: List<&2, A>, e: {xs == ys : List<&2, A>})
  -> {x <> xs == x <> ys : List<&2, A>}:
  Equal.cong(List<&2, A>, List<&2, A>, l => x <> l, xs, ys, e)

def cons2(-A: Data, -x: A, -y: A, -xs: List<&2, A>, -ys: List<&2, A>, d: {x == y : A},
    e: {xs == ys : List<&2, A>}) -> {x <> xs == y <> ys : List<&2, A>}:
  %d : {x <> xs == _ <> ys : List<&2, A>}
  cons(A, x, xs, ys, e)

def head_or(-A: Data, xs: List<&2, A>, d: A) -> A:
  match xs:
    case Nil{}:
      d
    case Con{x, t}:
      x

def rest(-A: Data, xs: List<&2, A>) -> List<&2, A>:
  match xs:
    case Nil{}:
      Nil{}
    case Con{x, t}:
      t

def head_eq(-A: Data, -x: A, -y: A, -xs: List<&2, A>, -ys: List<&2, A>,
    e: {x <> xs == y <> ys : List<&2, A>}) -> {x == y : A}:
  Equal.cong(List<&2, A>, A, l => head_or(A, l, x), x <> xs, y <> ys, e)

def rest_eq(-A: Data, -x: A, -y: A, -xs: List<&2, A>, -ys: List<&2, A>,
    e: {x <> xs == y <> ys : List<&2, A>}) -> {xs == ys : List<&2, A>}:
  Equal.cong(List<&2, A>, List<&2, A>, l => rest(A, l), x <> xs, y <> ys, e)

def is_nil(-A: Data, xs: List<&2, A>) -> Bool:
  match xs:
    case Nil{}:
      True{}
    case Con{x, t}:
      False{}

def nil_not_con(-A: Data, -P: Type, -x: A, -xs: List<&2, A>, e: {Nil{} == x <> xs : List<&2, A>}) -> P:
  clash(P, Equal.sym(Bool, True{}, False{},
    Equal.cong(List<&2, A>, Bool, l => is_nil(A, l), Nil{}, x <> xs, e)))

def con_not_nil(-A: Data, -P: Type, -x: A, -xs: List<&2, A>, e: {x <> xs == Nil{} : List<&2, A>}) -> P:
  clash(P, Equal.cong(List<&2, A>, Bool, l => is_nil(A, l), x <> xs, Nil{}, e))

def join_nil(-A: Data, xs: List<&2, A>) -> {G.join(A, xs, Nil{}) == xs : List<&2, A>}:
  match xs:
    case Nil{}:
      {==}
    case Con{x, t}:
      cons(A, x, G.join(A, t, Nil{}), t, join_nil(A, t))

def join_assoc(-A: Data, xs: List<&2, A>, -ys: List<&2, A>, -zs: List<&2, A>)
  -> {G.join(A, G.join(A, xs, ys), zs) == G.join(A, xs, G.join(A, ys, zs)) : List<&2, A>}:
  match xs:
    case Nil{}:
      {==}
    case Con{x, t}:
      cons(A, x, G.join(A, G.join(A, t, ys), zs), G.join(A, t, G.join(A, ys, zs)),
        join_assoc(A, t, ys, zs))

def size_join(-A: Data, xs: List<&2, A>, -ys: List<&2, A>)
  -> {G.size(A, G.join(A, xs, ys)) == Nat.add(G.size(A, xs), G.size(A, ys)) : Nat}:
  match xs:
    case Nil{}:
      {==}
    case Con{x, t}:
      Equal.cong(Nat, Nat, n => 1n+n, G.size(A, G.join(A, t, ys)),
        Nat.add(G.size(A, t), G.size(A, ys)), size_join(A, t, ys))
