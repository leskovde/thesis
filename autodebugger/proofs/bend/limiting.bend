import Base
import ./lemmas.bend as L
import ./experiments.bend as X

# Either the outputs are equal, or some state that was tried is right in one
# program and wrong in the other.
type Compared<-S: Data, -O: Data, -w: S -> Bool, -v: S -> Bool, -a: O, -b: O> is Data:
  Equals{same: {a == b : O}}
  RightWrong{state: S, in_w: {w(state) == False{} : Bool}, in_v: {v(state) == True{} : Bool}}
  WrongRight{state: S, in_w: {w(state) == True{} : Bool}, in_v: {v(state) == False{} : Bool}}

def compared(-S: Data, -O: Data, e: X.Experimenter<S, O>, -w: S -> Bool, -v: S -> Bool, -a: O, -b: O,
    x: X.Outputs(S, O, e, w, a), y: X.Outputs(S, O, e, v, b)) -> Compared<S, O, w, v, a, b>:
  match e x y:
    case X.Stop{o} x y:
      Equals{Equal.trans(O, a, o, b, Equal.sym(O, o, a, x), y)}
    case X.Try{s, r, f} Tuple{False{}, Tuple{p, x}} Tuple{False{}, Tuple{q, y}}:
      compared(S, O, r, w, v, a, b, x, y)
    case X.Try{s, r, f} Tuple{True{}, Tuple{p, x}} Tuple{True{}, Tuple{q, y}}:
      compared(S, O, f, w, v, a, b, x, y)
    case X.Try{s, r, f} Tuple{False{}, Tuple{p, x}} Tuple{True{}, Tuple{q, y}}:
      RightWrong{s, p, q}
    case X.Try{s, r, f} Tuple{True{}, Tuple{p, x}} Tuple{False{}, Tuple{q, y}}:
      WrongRight{s, p, q}

def same_output(-S: Data, -O: Data, -w: S -> Bool, -v: S -> Bool, -a: O, -b: O, c: Compared<S, O, w, v, a, b>,
    same: @+s: S -> {w(s) == v(s) : Bool}) -> {a == b : O}:
  match c:
    case Equals{e}:
      e
    case RightWrong{+s, p, q}:
      L.clash({a == b : O}, Equal.trans(Bool, False{}, w(s), True{}, Equal.sym(Bool, w(s), False{}, p),
        Equal.trans(Bool, w(s), v(s), True{}, same(s), q)))
    case WrongRight{+s, p, q}:
      L.clash({a == b : O}, Equal.trans(Bool, False{}, v(s), True{}, Equal.sym(Bool, v(s), False{}, q),
        Equal.trans(Bool, v(s), w(s), True{}, Equal.sym(Bool, w(s), v(s), same(s)), p)))

# Outside the condition nothing changed; inside it nothing was right.
def stays_right(-S: Data, -R: Data, +s: S, -old: S -> R, -new: S -> R, -right: S -> R -> Bool, holds: Bool, -condition: S -> Bool,
    +h: {condition(s) == holds : Bool}, exact: {condition(s) == Bool.not(right(s, old(s))) : Bool},
    only: @h: {condition(s) == False{} : Bool} -> {new(s) == old(s) : R}, +was: {right(s, old(s)) == True{} : Bool})
  -> {right(s, new(s)) == True{} : Bool}:
  match holds:
    case False{}:
      %Equal.sym(R, new(s), old(s), only(h)) : {right(s, _) == True{} : Bool}
      was
    case True{}:
      L.clash({right(s, new(s)) == True{} : Bool},
        (%was : {Bool.not(_) == True{} : Bool}
        Equal.trans(Bool, Bool.not(right(s, old(s))), condition(s), True{},
          Equal.sym(Bool, condition(s), Bool.not(right(s, old(s))), exact), h)))
