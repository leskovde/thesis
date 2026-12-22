import Base
import ./graph.bend as G
import ./program.bend as P

# Evidence for claims about recorded calls, and the checker.
#
# Evidence is a list of trials: replays that were run, with what they showed.
# The checker works out itself which replays a claim needs, from the recorded
# call and the edits, and looks each of them up. It never believes a trial's
# own account of which edit it tried.

# What a replay shows
# -------------------

type Behaviour is Data:
  Behaviour{crossings: List<&2, P.Crossing>, end: P.Ending, after: G.Graph}

def behaviour(k: P.Record) -> Behaviour:
  match k:
    case P.Record{m, b, xs, e, a}:
      Behaviour{xs, e, a}

def end(b: Behaviour) -> P.Ending:
  match b:
    case Behaviour{xs, e, a}:
      e

def crossings(b: Behaviour) -> List<&2, P.Crossing>:
  match b:
    case Behaviour{xs, e, a}:
      xs

def same_behaviour(a: Behaviour, b: Behaviour) -> Bool:
  match a b:
    case Behaviour{xs, e, g} Behaviour{ys, f, h}:
      G.both(P.same_crossings(xs, ys), G.both(P.same_end(e, f), P.same_graph(g, h)))

# The call k, started in another state.
def from_state(k: P.Record, g: G.Graph) -> P.Record:
  match k:
    case P.Record{m, b, xs, e, a}:
      P.Record{m, g, xs, e, a}

def conclude(ok: Bool, k: P.Record) -> Maybe<&2, Behaviour>:
  match ok:
    case False{}:
      None{}
    case True{}:
      Some{behaviour(k)}

# What replaying call k from state g shows. Nothing, if the replay ran out of
# fuel, asked the world something else than the record, asked less than the
# record, or met an object that cannot be saved.
def shows(+fuel: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph) -> Maybe<&2, Behaviour>:
  +again = P.replay(fuel, p, from_state(k, g))
  conclude(G.both(P.complete(again), P.same_crossings(crossings(behaviour(again)), crossings(behaviour(k)))), again)

# Edits
# -----

# Replace the value at the end of `path` (root, slot, slot, ...).
type Edit is Data:
  Edit{path: List<&2, Nat>, old: G.Value, new: G.Value}

def reverse(e: Edit) -> Edit:
  match e:
    case Edit{path, v, w}:
      Edit{path, w, v}

def write_slot(owner: G.Value, i: Nat, w: G.Value, g: G.Graph) -> G.Graph:
  match owner g:
    case G.Null{} g:
      g
    case G.Prim{c} g:
      g
    case G.Ref{+n} G.Graph{+ns, rs}:
      G.Graph{P.store(ns, n, P.change(G.held(G.find(ns, n)), i, w)), rs}

def write_root(i: Nat, w: G.Value, g: G.Graph) -> G.Graph:
  match g:
    case G.Graph{ns, rs}:
      G.Graph{ns, P.change(rs, i, w)}

# Write w where `path` leads in the unedited graph with nodes ns; `from` is the
# object that the path has reached.
def write_below(path: List<&2, Nat>, +from: G.Value, w: G.Value, +ns: P.Heap(), g: G.Graph) -> G.Graph:
  match path:
    case Nil{}:
      g
    case Con{i, Nil{}}:
      write_slot(from, i, w, g)
    case Con{i, Con{j, t}}:
      write_below(j <> t, G.pick(G.values_of(ns, from), i), w, ns, g)

def write(path: List<&2, Nat>, w: G.Value, +base: G.Graph, g: G.Graph) -> G.Graph:
  match path:
    case Nil{}:
      g
    case Con{i, Nil{}}:
      write_root(i, w, g)
    case Con{i, Con{j, t}}:
      write_below(j <> t, G.pick(G.roots(base), i), w, G.nodes(base), g)

def apply(edits: List<&2, Edit>, +base: G.Graph, g: G.Graph) -> G.Graph:
  match edits:
    case Nil{}:
      g
    case Con{Edit{path, v, w}, t}:
      apply(t, base, write(path, w, base, g))

# A recorded call, objects brought in from elsewhere for the edits to refer to
# (numbered after the call's own), and the edits.
type Change is Data:
  Change{call: P.Record, imported: P.Heap(), edits: List<&2, Edit>}

def with_imported(g: G.Graph, new: P.Heap()) -> G.Graph:
  match g:
    case G.Graph{ns, rs}:
      G.Graph{G.join(G.Node, ns, new), rs}

# The state that a change starts the call from.
def state(c: Change) -> G.Graph:
  match c:
    case Change{k, new, edits}:
      +base = with_imported(P.start(k), new)
      G.canonical(apply(edits, base, base))

def call(c: Change) -> P.Record:
  match c:
    case Change{k, new, edits}:
      k

def unchanged(k: P.Record) -> Change:
  Change{k, Nil{}, Nil{}}

# The edit replaces what is there by something else.
def edit_applies(e: Edit, +g: G.Graph) -> Bool:
  match e:
    case Edit{path, +v, w}:
      G.both(G.identical(G.follow(path, G.roots(g), G.nodes(g)), v), Bool.not(G.identical(v, w)))

def edits_apply(edits: List<&2, Edit>, +g: G.Graph) -> Bool:
  match edits:
    case Nil{}:
      True{}
    case Con{e, t}:
      G.both(edit_applies(e, g), edits_apply(t, g))

def applies(c: Change) -> Bool:
  match c:
    case Change{k, new, edits}:
      edits_apply(edits, with_imported(P.start(k), new))

def is_number(v: G.Value) -> Bool:
  match v:
    case G.Null{}:
      False{}
    case G.Prim{c}:
      True{}
    case G.Ref{i}:
      False{}

def changes_number(e: Edit) -> Bool:
  match e:
    case Edit{path, v, w}:
      G.both(is_number(v), is_number(w))

def drop_at(edits: List<&2, Edit>, i: Nat) -> List<&2, Edit>:
  match edits i:
    case Nil{} _:
      Nil{}
    case Con{e, t} 0n:
      t
    case Con{e, t} 1n+p:
      e <> drop_at(t, p)

# The change without its i-th edit.
def without(c: Change, i: Nat) -> Change:
  match c:
    case Change{k, new, edits}:
      Change{k, new, drop_at(edits, i)}

def edit_count(c: Change) -> Nat:
  match c:
    case Change{k, new, edits}:
      G.size(Edit, edits)

# Trials
# ------

# A judgement sorts executions, by their input and outcome, into the class that
# is looked for, the other class, and those it cannot judge.
type Class is Data:
  Hit{}
  Miss{}
  Unclear{}

def Judge() -> Type:
  G.Graph -> P.Ending -> Class

# Version v of the program, replaying call k from `state`, showed `seen`.
type Trial is Data:
  Trial{v: Nat, call: P.Record, state: G.Graph, seen: Behaviour, class: Class}

def Versions() -> Data:
  List<&2, List<&2, P.Code>>

def version(vs: Versions(), v: Nat) -> P.Program():
  match vs v:
    case Nil{} _:
      Nil{}
    case Con{p, t} 0n:
      p
    case Con{p, t} 1n+n:
      version(t, n)

# What a rule asks of a trial.
type Want is Data:
  Anything{}
  Exactly{b: Behaviour}
  OtherThan{b: Behaviour}

def meets(b: Behaviour, w: Want) -> Bool:
  match w:
    case Anything{}:
      True{}
    case Exactly{a}:
      same_behaviour(b, a)
    case OtherThan{a}:
      Bool.not(same_behaviour(b, a))

def same_class(a: Class, b: Class) -> Bool:
  match a b:
    case Hit{} Hit{}:
      True{}
    case Miss{} Miss{}:
      True{}
    case Unclear{} Unclear{}:
      True{}
    case _ _:
      False{}

def in_class(c: Class, want: Maybe<&2, Class>) -> Bool:
  match want:
    case None{}:
      True{}
    case Some{w}:
      same_class(c, w)

# Do the trials contain call k replayed by version v from state g, with a
# behaviour that meets w, and in class c if one is given?
def shown(ts: List<&2, Trial>, +v: Nat, +k: P.Record, +g: G.Graph, +w: Want, +c: Maybe<&2, Class>) -> Bool:
  match ts:
    case Nil{}:
      False{}
    case Con{Trial{u, j, h, b, d}, t}:
      G.either(G.both(G.eq(u, v), G.both(P.same_record(j, k), G.both(P.same_graph(h, g), G.both(meets(b, w), in_class(d, c))))),
        shown(t, v, k, g, w, c))

# Claims and rules
# ----------------

type Claim is Data:
  # The call does again what its record says.
  Reproduces{v: Nat, k: P.Record}
  # The recorded call misses the class, and the change makes it hit.
  Flips{v: Nat, c: Change}
  # ... and without any one of the edits it still misses.
  FlipsMinimally{v: Nat, c: Change}
  # One edit of a number makes call k hit, and the same edit undone in another
  # call, which hits, makes that call miss, showing b.
  Reverses{v: Nat, k: P.Record, e: Edit, other: P.Record, b: Behaviour}
  # Between two versions, exactly the marked calls change their behaviour.
  ChangesExactly{old: Nat, new: Nat, calls: List<&2, P.Record>, marks: List<&2, Bool>}

def expected(mark: Bool, b: Behaviour) -> Want:
  match mark:
    case False{}:
      Exactly{b}
    case True{}:
      OtherThan{b}

# Rule REPRODUCE.
def reproduces(+ts: List<&2, Trial>, +v: Nat, +k: P.Record) -> Bool:
  G.both(P.complete(k), shown(ts, v, k, state(unchanged(k)), Exactly{behaviour(k)}, None{}))

# The change c of a call is shown to end up in class d.
def change_shown(+ts: List<&2, Trial>, +v: Nat, +c: Change, +d: Class) -> Bool:
  shown(ts, v, call(c), state(c), Anything{}, Some{d})

# Rule FLIP.
def flips(+ts: List<&2, Trial>, +v: Nat, +c: Change) -> Bool:
  G.both(reproduces(ts, v, call(c)), G.both(applies(c),
    G.both(change_shown(ts, v, unchanged(call(c)), Miss{}), change_shown(ts, v, c, Hit{}))))

def deletions_miss(n: Nat, +ts: List<&2, Trial>, +v: Nat, +c: Change) -> Bool:
  match n:
    case 0n:
      True{}
    case 1n+i:
      +j = i
      G.both(change_shown(ts, v, without(c, j), Miss{}), deletions_miss(j, ts, v, c))

def same_sight(a: G.Sight, b: G.Sight) -> Bool:
  match a b:
    case G.Nothing{} G.Nothing{}:
      True{}
    case G.Number{c} G.Number{d}:
      G.eq(c, d)
    case G.Object{k} G.Object{l}:
      G.eq(k, l)
    case _ _:
      False{}

# Two executions end alike: both return, or both throw the same number or
# objects of the same type.
def alike(e: P.Ending, f: P.Ending) -> Bool:
  match e f:
    case P.Gave{g} P.Gave{h}:
      True{}
    case P.Raised{+g} P.Raised{+h}:
      same_sight(G.look([0n], g), G.look([0n], h))
    case _ _:
      False{}

def one_edit(k: P.Record, e: Edit) -> Change:
  Change{k, Nil{}, [e]}

# Rule REVERSE, besides the flip of k.
def reversal(+ts: List<&2, Trial>, +v: Nat, +k: P.Record, +e: Edit, +other: P.Record, +b: Behaviour) -> Bool:
  +back = one_edit(other, reverse(e))
  G.both(flips(ts, v, one_edit(k, e)), G.both(changes_number(e), G.both(reproduces(ts, v, other), G.both(applies(back),
    G.both(change_shown(ts, v, unchanged(other), Hit{}),
      G.both(shown(ts, v, other, state(back), Exactly{b}, Some{Miss{}}),
        G.both(alike(end(behaviour(k)), end(b)),
          G.both(Bool.not(P.same_graph(state(unchanged(other)), state(one_edit(k, e)))),
            Bool.not(P.same_graph(state(back), state(unchanged(k))))))))))))

# Rule COMPARE, call by call.
def compare(ks: List<&2, P.Record>, marks: List<&2, Bool>, +ts: List<&2, Trial>, +old: Nat, +new: Nat) -> Bool:
  match ks marks:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{m, ms}:
      False{}
    case Con{k, kt} Nil{}:
      False{}
    case Con{+k, kt} Con{m, ms}:
      G.both(reproduces(ts, old, k), G.both(shown(ts, new, k, state(unchanged(k)), expected(m, behaviour(k)), None{}),
        compare(kt, ms, ts, old, new)))

def check(claim: Claim, +ts: List<&2, Trial>) -> Bool:
  match claim:
    case Reproduces{v, k}:
      reproduces(ts, v, k)
    case Flips{v, c}:
      flips(ts, v, c)
    case FlipsMinimally{+v, +c}:
      G.both(flips(ts, v, c), deletions_miss(edit_count(c), ts, v, c))
    case Reverses{v, k, e, other, b}:
      reversal(ts, v, k, e, other, b)
    case ChangesExactly{old, new, ks, marks}:
      compare(ks, marks, ts, old, new)

def is_shown(m: Maybe<&2, Behaviour>, b: Behaviour) -> Bool:
  match m:
    case None{}:
      False{}
    case Some{a}:
      same_behaviour(a, b)

# Run every trial again. This is what makes a tool's trials believable.
def rerun(ts: List<&2, Trial>, +fuel: Nat, +vs: Versions()) -> Bool:
  match ts:
    case Nil{}:
      True{}
    case Con{Trial{v, k, g, b, d}, t}:
      G.both(is_shown(shows(fuel, version(vs, v), k, g), b), rerun(t, fuel, vs))

# What the claims mean
# --------------------

def And(-A: Type, -B: Type) -> Type:
  Sigma<&1, &1, A, _ => B>

# With some fuel, version p of the program, replaying call k from state g, shows b.
def Shows(+p: P.Program(), +k: P.Record, +g: G.Graph, +b: Behaviour) -> Data:
  Sigma<&2, &2, Nat, fuel => {shows(fuel, p, k, g) == Some{b} : Maybe<&2, Behaviour>}>

def Meets(+b: Behaviour, w: Want) -> Type:
  match w:
    case Anything{}:
      Unit
    case Exactly{a}:
      {b == a : Behaviour}
    case OtherThan{a}:
      {b != a : Behaviour}

def InClass(c: Class, want: Maybe<&2, Class>) -> Type:
  match want:
    case None{}:
      Unit
    case Some{w}:
      {c == w : Class}

# The replay shows a behaviour that meets w and that the judgement puts in class c.
def Fact(judge: Judge(), +p: P.Program(), +k: P.Record, +g: G.Graph, +w: Want, +c: Maybe<&2, Class>) -> Type:
  Sigma<&1, &1, Behaviour, b => And(Shows(p, k, g, b), And(Meets(b, w), InClass(judge(g, end(b)), c)))>

def Repeats(judge: Judge(), +p: P.Program(), +k: P.Record) -> Type:
  And({P.complete(k) == True{} : Bool}, Fact(judge, p, k, state(unchanged(k)), Exactly{behaviour(k)}, None{}))

def Ends(judge: Judge(), +p: P.Program(), +c: Change, +d: Class) -> Type:
  Fact(judge, p, call(c), state(c), Anything{}, Some{d})

def Flip(judge: Judge(), +p: P.Program(), +c: Change) -> Type:
  And(Repeats(judge, p, call(c)), And({applies(c) == True{} : Bool},
    And(Ends(judge, p, unchanged(call(c)), Miss{}), Ends(judge, p, c, Hit{}))))

def Reversal(judge: Judge(), +p: P.Program(), +k: P.Record, +e: Edit, +other: P.Record, +b: Behaviour) -> Type:
  +back = one_edit(other, reverse(e))
  And(Flip(judge, p, one_edit(k, e)), And({changes_number(e) == True{} : Bool}, And(Repeats(judge, p, other),
    And({applies(back) == True{} : Bool}, And(Ends(judge, p, unchanged(other), Hit{}),
      And(Fact(judge, p, other, state(back), Exactly{b}, Some{Miss{}}),
        And({alike(end(behaviour(k)), end(b)) == True{} : Bool},
          And({state(unchanged(other)) != state(one_edit(k, e)) : G.Graph}, {state(back) != state(unchanged(k)) : G.Graph}))))))))

def Compared(ks: List<&2, P.Record>, marks: List<&2, Bool>, judge: Judge(), +old: P.Program(), +new: P.Program()) -> Type:
  match ks marks:
    case Nil{} Nil{}:
      Unit
    case Nil{} Con{m, ms}:
      Empty
    case Con{k, kt} Nil{}:
      Empty
    case Con{+k, kt} Con{m, ms}:
      And(Repeats(judge, old, k), And(Fact(judge, new, k, state(unchanged(k)), expected(m, behaviour(k)), None{}),
        Compared(kt, ms, judge, old, new)))

def Holds(claim: Claim, judge: Judge(), +vs: Versions()) -> Type:
  match claim:
    case Reproduces{v, k}:
      Repeats(judge, version(vs, v), k)
    case Flips{v, c}:
      Flip(judge, version(vs, v), c)
    case FlipsMinimally{+v, +c}:
      And(Flip(judge, version(vs, v), c),
        @+i: Nat -> @in_range: {G.lt(i, edit_count(c)) == True{} : Bool} -> Ends(judge, version(vs, v), without(c, i), Miss{}))
    case Reverses{v, k, e, other, b}:
      Reversal(judge, version(vs, v), k, e, other, b)
    case ChangesExactly{old, new, ks, marks}:
      Compared(ks, marks, judge, version(vs, old), version(vs, new))

# Every trial really shows what it says ...
def Happened(ts: List<&2, Trial>, +vs: Versions()) -> Data:
  match ts:
    case Nil{}:
      Unit
    case Con{Trial{v, k, g, b, d}, t}:
      Sigma<&2, &2, Shows(version(vs, v), k, g, b), _ => Happened(t, vs)>

# ... and is in the class into which the judgement puts it.
def Classified(ts: List<&2, Trial>, judge: Judge()) -> Data:
  match ts:
    case Nil{}:
      Unit
    case Con{Trial{v, k, +g, +b, d}, t}:
      Sigma<&2, &2, {judge(g, end(b)) == d : Class}, _ => Classified(t, judge)>
