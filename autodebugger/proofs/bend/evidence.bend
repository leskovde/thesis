import Base
import ./graph.bend as G
import ./program.bend as P
import ./watching.bend as W

# Evidence for claims about recorded calls, and the checker.
#
# Evidence is a list of trials: replays that were run, with what they showed.
# The checker works out itself which replays a claim needs, from the recorded
# call and the edits, and looks each of them up. It never believes a trial's
# own account of which edit it tried.
#
# Everything exists in two strengths. Without gaps, every snapshot must hold all
# objects. With gaps (`gaps` is True), snapshots may lack what objects hold that
# cannot be saved; replays then run under watch and stop where they would need it.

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

def conclude(ok: Bool, k: P.Record) -> Maybe<&2, Behaviour>:
  match ok:
    case False{}:
      None{}
    case True{}:
      Some{behaviour(k)}

def ended(k: P.Record) -> Bool:
  match k:
    case P.Record{m, b, xs, P.Gave{g}, a}:
      True{}
    case P.Record{m, b, xs, P.Raised{g}, a}:
      True{}
    case P.Record{m, b, xs, P.CutShort{}, a}:
      False{}
    case P.Record{m, b, xs, P.WentAstray{}, a}:
      False{}

# Is a record good enough? With gaps, objects may be missing.
def usable(gaps: Bool, k: P.Record) -> Bool:
  match gaps:
    case False{}:
      P.complete(k)
    case True{}:
      ended(k)

def run(gaps: Bool, fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), source: P.Source) -> P.Res:
  match gaps:
    case False{}:
      P.run(fuel, code, p, env, h, source)
    case True{}:
      W.watch(fuel, code, p, env, h, source)

# Run the method of k from state g, with the crossings of k, and record that.
def again(gaps: Bool, +fuel: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph) -> P.Record:
  P.record(P.method_of(k), G.roots(g), G.nodes(g),
    run(gaps, fuel, P.body(p, P.method_of(k)), p, G.roots(g), G.nodes(g), P.Tape{crossings(behaviour(k))}))

def same_questions(j: P.Record, k: P.Record) -> Bool:
  P.same_crossings(crossings(behaviour(j)), crossings(behaviour(k)))

# What replaying call k from state g shows. Nothing, if the replay ran out of
# fuel, asked the world something else than the record, asked less than the
# record, needed something that is missing or, without gaps, met an object that
# cannot be saved.
def shows(+gaps: Bool, +fuel: Nat, +p: P.Program(), +k: P.Record, +g: G.Graph) -> Maybe<&2, Behaviour>:
  +j = again(gaps, fuel, p, k, g)
  conclude(G.both(G.well_formed(g), G.both(usable(gaps, j), same_questions(j, k))), j)

# What the program itself does, not under watch, from the state f. The crossings
# of k answer it, and what it did is described by snapshots as in a record.
def really(+fuel: Nat, +p: P.Program(), +k: P.Record, +f: G.Graph) -> Maybe<&2, Behaviour>:
  +j = again(False{}, fuel, p, k, f)
  conclude(G.both(ended(j), same_questions(j, k)), j)

# Edits
# -----
# `owner` is a path from the entry points (argument, slot, slot, ...) to an
# object; the empty path stands for the list of entry points itself. A static
# field is a slot of one more argument that holds them all.

type Edit is Data:
  # Replace the values `old`, which start at slot `at`, by `new`. With an empty
  # `old` this inserts, with an empty `new` it removes.
  Splice{owner: List<&2, Nat>, at: Nat, old: P.Vals(), new: P.Vals()}
  # Replace the content of a leaf such as a string.
  Relabel{owner: List<&2, Nat>, was: Nat, now: Nat}

def reverse(e: Edit) -> Edit:
  match e:
    case Splice{o, i, v, w}:
      Splice{o, i, w, v}
    case Relabel{o, l, k}:
      Relabel{o, k, l}

def owner(e: Edit) -> List<&2, Nat>:
  match e:
    case Splice{o, i, v, w}:
      o
    case Relabel{o, l, k}:
      o

# The slots of an owner, in the unedited graph.
def slots(path: List<&2, Nat>, +g: G.Graph) -> P.Vals():
  match path:
    case Nil{}:
      G.roots(g)
    case Con{i, t}:
      G.values_of(G.nodes(g), G.follow(i <> t, G.roots(g), G.nodes(g)))

# vs without its first n values.
def skip(n: Nat, vs: P.Vals()) -> P.Vals():
  match n vs:
    case 0n vs:
      vs
    case 1n+p Nil{}:
      Nil{}
    case 1n+p Con{v, t}:
      skip(p, t)

def keep(n: Nat, vs: P.Vals()) -> P.Vals():
  match n vs:
    case 0n _:
      Nil{}
    case 1n+p Nil{}:
      Nil{}
    case 1n+p Con{v, t}:
      v <> keep(p, t)

# vs with the n values from slot i on replaced by ws.
def splice(i: Nat, n: Nat, vs: P.Vals(), ws: P.Vals()) -> P.Vals():
  match i vs:
    case 0n vs:
      G.join(G.Value, ws, skip(n, vs))
    case 1n+p Nil{}:
      Nil{}
    case 1n+p Con{v, t}:
      v <> splice(p, n, t, ws)

def relabel(ns: P.Heap(), i: Nat, l: Nat) -> P.Heap():
  match ns i:
    case Nil{} _:
      Nil{}
    case Con{G.Node{k, vs}, t} 0n:
      G.Node{l, vs} <> t
    case Con{n, t} 1n+p:
      n <> relabel(t, p, l)

def splice_at(place: G.Value, i: Nat, n: Nat, ws: P.Vals(), g: G.Graph) -> G.Graph:
  match place g:
    case G.Null{} g:
      g
    case G.Prim{c} g:
      g
    case G.Ref{+k} G.Graph{+ns, rs}:
      G.Graph{P.store(ns, k, splice(i, n, G.held(G.find(ns, k)), ws)), rs}

def splice_roots(i: Nat, n: Nat, ws: P.Vals(), g: G.Graph) -> G.Graph:
  match g:
    case G.Graph{ns, rs}:
      G.Graph{ns, splice(i, n, rs, ws)}

def relabel_at(place: G.Value, l: Nat, g: G.Graph) -> G.Graph:
  match place g:
    case G.Null{} g:
      g
    case G.Prim{c} g:
      g
    case G.Ref{k} G.Graph{ns, rs}:
      G.Graph{relabel(ns, k, l), rs}

def write(e: Edit, +base: G.Graph, g: G.Graph) -> G.Graph:
  match e:
    case Splice{Nil{}, i, old, new}:
      splice_roots(i, G.size(G.Value, old), new, g)
    case Splice{Con{j, t}, i, old, new}:
      splice_at(G.follow(j <> t, G.roots(base), G.nodes(base)), i, G.size(G.Value, old), new, g)
    case Relabel{o, was, now}:
      relabel_at(G.follow(o, G.roots(base), G.nodes(base)), now, g)

# Paths and slots mean those of the unedited graph `base`. Later edits are
# written first, so that they do not move the slots of earlier ones.
def apply(edits: List<&2, Edit>, +base: G.Graph, g: G.Graph) -> G.Graph:
  match edits:
    case Nil{}:
      g
    case Con{e, t}:
      write(e, base, apply(t, base, g))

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

def is_object(n: Maybe<&2, G.Node>, l: Nat) -> Bool:
  match n:
    case None{}:
      False{}
    case Some{G.Node{k, vs}}:
      G.eq(k, l)

def labelled(v: G.Value, l: Nat, ns: P.Heap()) -> Bool:
  match v:
    case G.Null{}:
      False{}
    case G.Prim{c}:
      False{}
    case G.Ref{i}:
      is_object(G.find(ns, i), l)

# A call keeps its number of arguments.
def fits_owner(path: List<&2, Nat>, old: Nat, new: Nat) -> Bool:
  match path:
    case Nil{}:
      G.eq(old, new)
    case Con{i, t}:
      True{}

def holds_at(+i: Nat, +old: P.Vals(), +vs: P.Vals()) -> Bool:
  +n = G.size(G.Value, old)
  G.both(Bool.not(G.lt(G.size(G.Value, vs), Nat.add(i, n))), P.same_plains(keep(n, skip(i, vs)), old))

# The edit replaces what is there by something else.
def edit_applies(e: Edit, +g: G.Graph) -> Bool:
  match e:
    case Splice{+o, +i, +old, +new}:
      G.both(fits_owner(o, G.size(G.Value, old), G.size(G.Value, new)),
        G.both(holds_at(i, old, slots(o, g)), Bool.not(P.same_plains(old, new))))
    case Relabel{o, +was, now}:
      G.both(labelled(G.follow(o, G.roots(g), G.nodes(g)), was, G.nodes(g)), Bool.not(G.eq(was, now)))

def first_slot(e: Edit) -> Nat:
  match e:
    case Splice{o, i, v, w}:
      i
    case Relabel{o, l, k}:
      0n

def end_slot(e: Edit) -> Nat:
  match e:
    case Splice{o, i, v, w}:
      Nat.add(i, G.size(G.Value, v))
    case Relabel{o, l, k}:
      1n

def same_owner(+a: List<&2, Nat>, +b: List<&2, Nat>, +g: G.Graph) -> Bool:
  G.identical(G.follow(a, G.roots(g), G.nodes(g)), G.follow(b, G.roots(g), G.nodes(g)))

# Later edits of the same object concern later slots.
def before_all(+e: Edit, later: List<&2, Edit>, +g: G.Graph) -> Bool:
  match later:
    case Nil{}:
      True{}
    case Con{+f, t}:
      G.both(G.either(Bool.not(same_owner(owner(e), owner(f), g)), Bool.not(G.lt(first_slot(f), end_slot(e)))),
        before_all(e, t, g))

def edits_apply(edits: List<&2, Edit>, +g: G.Graph) -> Bool:
  match edits:
    case Nil{}:
      True{}
    case Con{+e, +t}:
      G.both(edit_applies(e, g), G.both(before_all(e, t, g), edits_apply(t, g)))

def applies(c: Change) -> Bool:
  match c:
    case Change{k, new, edits}:
      edits_apply(edits, with_imported(P.start(k), new))

def is_number(vs: P.Vals()) -> Bool:
  match vs:
    case Con{G.Prim{c}, Nil{}}:
      True{}
    case _:
      False{}

def changes_number(e: Edit) -> Bool:
  match e:
    case Splice{o, i, v, w}:
      G.both(is_number(v), is_number(w))
    case Relabel{o, l, k}:
      False{}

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

# The path leads through objects of the same types in both graphs.
def same_way(path: List<&2, Nat>, vs: P.Vals(), ws: P.Vals(), +ns: P.Heap(), +os: P.Heap()) -> Bool:
  match path:
    case Nil{}:
      True{}
    case Con{+i, t}:
      +v = G.pick(vs, i)
      +w = G.pick(ws, i)
      G.both(same_sight(G.sight(ns, v), G.sight(os, w)), same_way(t, G.values_of(ns, v), G.values_of(os, w), ns, os))

# The edit changes one number, at a place that means the same in another call of
# the same method.
def portable(+e: Edit, +k: P.Record, +other: P.Record) -> Bool:
  G.both(changes_number(e), G.both(G.eq(P.method_of(k), P.method_of(other)),
    same_way(owner(e), G.roots(P.start(k)), G.roots(P.start(other)), G.nodes(P.start(k)), G.nodes(P.start(other)))))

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

# A judgement sorts executions into the class that is looked for, the other
# class, and those it cannot judge. It may look at the recorded call, the state
# that the execution started from, and all of its behaviour.
type Class is Data:
  Hit{}
  Miss{}
  Unclear{}

def Judge() -> Type:
  P.Record -> G.Graph -> Behaviour -> Class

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
  # call of the method, which hits, makes that call miss, showing b.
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
def reproduces(+gaps: Bool, +ts: List<&2, Trial>, +v: Nat, +k: P.Record) -> Bool:
  G.both(usable(gaps, k), shown(ts, v, k, state(unchanged(k)), Exactly{behaviour(k)}, None{}))

# The change c of a call is shown to end up in class d.
def change_shown(+ts: List<&2, Trial>, +v: Nat, +c: Change, +d: Class) -> Bool:
  shown(ts, v, call(c), state(c), Anything{}, Some{d})

# Rule FLIP.
def flips(+gaps: Bool, +ts: List<&2, Trial>, +v: Nat, +c: Change) -> Bool:
  G.both(reproduces(gaps, ts, v, call(c)), G.both(applies(c),
    G.both(change_shown(ts, v, unchanged(call(c)), Miss{}), change_shown(ts, v, c, Hit{}))))

def deletions_miss(n: Nat, +ts: List<&2, Trial>, +v: Nat, +c: Change) -> Bool:
  match n:
    case 0n:
      True{}
    case 1n+i:
      +j = i
      G.both(change_shown(ts, v, without(c, j), Miss{}), deletions_miss(j, ts, v, c))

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
def reversal(+gaps: Bool, +ts: List<&2, Trial>, +v: Nat, +k: P.Record, +e: Edit, +other: P.Record, +b: Behaviour) -> Bool:
  +back = one_edit(other, reverse(e))
  G.both(flips(gaps, ts, v, one_edit(k, e)), G.both(portable(e, k, other), G.both(reproduces(gaps, ts, v, other), G.both(applies(back),
    G.both(change_shown(ts, v, unchanged(other), Hit{}),
      G.both(shown(ts, v, other, state(back), Exactly{b}, Some{Miss{}}),
        G.both(alike(end(behaviour(k)), end(b)),
          G.both(Bool.not(P.same_graph(state(unchanged(other)), state(one_edit(k, e)))),
            Bool.not(P.same_graph(state(back), state(unchanged(k))))))))))))

# Rule COMPARE, call by call.
def compare(ks: List<&2, P.Record>, marks: List<&2, Bool>, +gaps: Bool, +ts: List<&2, Trial>, +old: Nat, +new: Nat) -> Bool:
  match ks marks:
    case Nil{} Nil{}:
      True{}
    case Nil{} Con{m, ms}:
      False{}
    case Con{k, kt} Nil{}:
      False{}
    case Con{+k, kt} Con{m, ms}:
      G.both(reproduces(gaps, ts, old, k), G.both(shown(ts, new, k, state(unchanged(k)), expected(m, behaviour(k)), None{}),
        compare(kt, ms, gaps, ts, old, new)))

def accepts(claim: Claim, +gaps: Bool, +ts: List<&2, Trial>) -> Bool:
  match claim:
    case Reproduces{v, k}:
      reproduces(gaps, ts, v, k)
    case Flips{v, c}:
      flips(gaps, ts, v, c)
    case FlipsMinimally{+v, +c}:
      G.both(flips(gaps, ts, v, c), deletions_miss(edit_count(c), ts, v, c))
    case Reverses{v, k, e, other, b}:
      reversal(gaps, ts, v, k, e, other, b)
    case ChangesExactly{old, new, ks, marks}:
      compare(ks, marks, gaps, ts, old, new)

# The checker for evidence without gaps ...
def check(claim: Claim, +ts: List<&2, Trial>) -> Bool:
  accepts(claim, False{}, ts)

# ... and for evidence with gaps.
def check_with_gaps(claim: Claim, +ts: List<&2, Trial>) -> Bool:
  accepts(claim, True{}, ts)

# Several contrasts of one call: each change flips it.
def all_flip(cs: List<&2, Change>, +gaps: Bool, +ts: List<&2, Trial>, +v: Nat, +k: P.Record) -> Bool:
  match cs:
    case Nil{}:
      True{}
    case Con{+c, t}:
      G.both(G.both(P.same_record(call(c), k), flips(gaps, ts, v, c)), all_flip(t, gaps, ts, v, k))

def is_shown(m: Maybe<&2, Behaviour>, b: Behaviour) -> Bool:
  match m:
    case None{}:
      False{}
    case Some{a}:
      same_behaviour(a, b)

# Run every trial again. This is what makes a tool's trials believable.
def rerun(ts: List<&2, Trial>, +gaps: Bool, +fuel: Nat, +vs: Versions()) -> Bool:
  match ts:
    case Nil{}:
      True{}
    case Con{Trial{v, k, g, b, d}, t}:
      G.both(is_shown(shows(gaps, fuel, version(vs, v), k, g), b), rerun(t, gaps, fuel, vs))

# What the claims mean
# --------------------

def And(-A: Type, -B: Type) -> Type:
  Sigma<&1, &1, A, _ => B>

# A relation between a program, a call, a state and a behaviour: "p, on call k
# from state g, shows b". What a claim means is stated for any such relation.
def Relation() -> Type:
  P.Program() -> P.Record -> G.Graph -> Behaviour -> Data

def Meaning() -> Type:
  P.Program() -> P.Record -> G.Graph -> Behaviour -> Type

# A replay with some fuel shows b.
def Shows(gaps: Bool, +p: P.Program(), +k: P.Record, +g: G.Graph, +b: Behaviour) -> Data:
  Sigma<&2, &2, Nat, fuel => {shows(gaps, fuel, p, k, g) == Some{b} : Maybe<&2, Behaviour>}>

# f may be the state that the snapshot g was taken of: a snapshot of f is a
# snapshot of g. They differ in numbering, and in what g lacks.
def Completes(+f: G.Graph, +g: G.Graph) -> Data:
  Sigma<&2, &2, {G.well_formed(f) == True{} : Bool},
    _ => {P.capture(G.nodes(f), G.roots(f)) == P.capture(G.nodes(g), G.roots(g)) : G.Graph}>

# The program itself, run from any full state that g may stand for, does b.
def Really(+p: P.Program(), +k: P.Record, +g: G.Graph, +b: Behaviour) -> Type:
  @+f: G.Graph -> @fits: Completes(f, g) -> Sigma<&2, &2, Nat, fuel => {really(fuel, p, k, f) == Some{b} : Maybe<&2, Behaviour>}>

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
def Fact(judge: Judge(), shows: Meaning(), +p: P.Program(), +k: P.Record, +g: G.Graph, +w: Want, +c: Maybe<&2, Class>) -> Type:
  Sigma<&1, &1, Behaviour, b => And(shows(p, k, g, b), And(Meets(b, w), InClass(judge(k, g, b), c)))>

def Repeats(+gaps: Bool, judge: Judge(), shows: Meaning(), +p: P.Program(), +k: P.Record) -> Type:
  And({usable(gaps, k) == True{} : Bool}, Fact(judge, shows, p, k, state(unchanged(k)), Exactly{behaviour(k)}, None{}))

def Ends(judge: Judge(), shows: Meaning(), +p: P.Program(), +c: Change, +d: Class) -> Type:
  Fact(judge, shows, p, call(c), state(c), Anything{}, Some{d})

def Flip(+gaps: Bool, judge: Judge(), shows: Meaning(), +p: P.Program(), +c: Change) -> Type:
  And(Repeats(gaps, judge, shows, p, call(c)), And({applies(c) == True{} : Bool},
    And(Ends(judge, shows, p, unchanged(call(c)), Miss{}), Ends(judge, shows, p, c, Hit{}))))

def Reversal(+gaps: Bool, judge: Judge(), shows: Meaning(), +p: P.Program(), +k: P.Record, +e: Edit, +other: P.Record, +b: Behaviour) -> Type:
  +back = one_edit(other, reverse(e))
  And(Flip(gaps, judge, shows, p, one_edit(k, e)), And({portable(e, k, other) == True{} : Bool}, And(Repeats(gaps, judge, shows, p, other),
    And({applies(back) == True{} : Bool}, And(Ends(judge, shows, p, unchanged(other), Hit{}),
      And(Fact(judge, shows, p, other, state(back), Exactly{b}, Some{Miss{}}),
        And({alike(end(behaviour(k)), end(b)) == True{} : Bool},
          And({state(unchanged(other)) != state(one_edit(k, e)) : G.Graph}, {state(back) != state(unchanged(k)) : G.Graph}))))))))

def Compared(ks: List<&2, P.Record>, marks: List<&2, Bool>, +gaps: Bool, judge: Judge(), shows: Meaning(), +old: P.Program(), +new: P.Program()) -> Type:
  match ks marks:
    case Nil{} Nil{}:
      Unit
    case Nil{} Con{m, ms}:
      Empty
    case Con{k, kt} Nil{}:
      Empty
    case Con{+k, kt} Con{m, ms}:
      And(Repeats(gaps, judge, shows, old, k), And(Fact(judge, shows, new, k, state(unchanged(k)), expected(m, behaviour(k)), None{}),
        Compared(kt, ms, gaps, judge, shows, old, new)))

def Holds(claim: Claim, +gaps: Bool, judge: Judge(), shows: Meaning(), +vs: Versions()) -> Type:
  match claim:
    case Reproduces{v, k}:
      Repeats(gaps, judge, shows, version(vs, v), k)
    case Flips{v, c}:
      Flip(gaps, judge, shows, version(vs, v), c)
    case FlipsMinimally{+v, +c}:
      And(Flip(gaps, judge, shows, version(vs, v), c),
        @+i: Nat -> @in_range: {G.lt(i, edit_count(c)) == True{} : Bool} -> Ends(judge, shows, version(vs, v), without(c, i), Miss{}))
    case Reverses{v, k, e, other, b}:
      Reversal(gaps, judge, shows, version(vs, v), k, e, other, b)
    case ChangesExactly{old, new, ks, marks}:
      Compared(ks, marks, gaps, judge, shows, version(vs, old), version(vs, new))

# Every trial shows what it says ...
def Happened(ts: List<&2, Trial>, shows: Relation(), +vs: Versions()) -> Data:
  match ts:
    case Nil{}:
      Unit
    case Con{Trial{v, k, g, b, d}, t}:
      Sigma<&2, &2, shows(version(vs, v), k, g, b), _ => Happened(t, shows, vs)>

# ... and is in the class into which the judgement puts it.
def Classified(ts: List<&2, Trial>, judge: Judge()) -> Data:
  match ts:
    case Nil{}:
      Unit
    case Con{Trial{v, +k, +g, +b, d}, t}:
      Sigma<&2, &2, {judge(k, g, b) == d : Class}, _ => Classified(t, judge)>

# What a condition on the state before the call must satisfy to explain why k
# misses: every execution of k from a state in which it holds misses.
def Suffices(judge: Judge(), shows: Meaning(), +p: P.Program(), +k: P.Record, condition: G.Graph -> Bool) -> Type:
  @+g: G.Graph -> @+b: Behaviour -> @shown: shows(p, k, g, b) -> @holds: {condition(g) == True{} : Bool} -> {judge(k, g, b) == Miss{} : Class}

# The i-th of several changes of k.
def nth(cs: List<&2, Change>, i: Nat, k: P.Record) -> Change:
  match cs i:
    case Nil{} _:
      unchanged(k)
    case Con{c, t} 0n:
      c
    case Con{c, t} 1n+j:
      nth(t, j, k)
