import Base
import ./graph.bend as G
import ./snapshot.bend as S
import ./program.bend as P
import ./evidence.bend as E

# What the laws rule out. Each proof here is a computed example: a broken
# variant or a missing assumption, and an input on which the law then fails. The
# last part shows, on small programs, that true claims are accepted.

def Yes(b: Bool) -> Data:
  {b == True{} : Bool}

def No(b: Bool) -> Data:
  {b == False{} : Bool}

# The canonical form
# ------------------

# An object of type 1 whose two fields hold objects of type 2: the same one ...
def shared() -> G.Graph:
  G.Graph{[G.Node{1n, [G.Ref{1n}, G.Ref{1n}]}, G.Node{2n, Nil{}}], [G.Ref{0n}]}

# ... the same one, with the nodes listed the other way round ...
def shared_swapped() -> G.Graph:
  G.Graph{[G.Node{2n, Nil{}}, G.Node{1n, [G.Ref{0n}, G.Ref{0n}]}], [G.Ref{1n}]}

# ... or two objects.
def unshared() -> G.Graph:
  G.Graph{[G.Node{1n, [G.Ref{1n}, G.Ref{2n}]}, G.Node{2n, Nil{}}, G.Node{2n, Nil{}}], [G.Ref{0n}]}

# Without renumbering, equal shapes look different.
def raw_graphs_differ() -> No(P.same_graph(shared(), shared_swapped())):
  {==}

def canonical_graphs_agree() -> Yes(P.same_graph(G.canonical(shared()), G.canonical(shared_swapped()))):
  {==}

# A form that prints what it reaches, breadth first, without noticing that it
# has been there before.
def printed(fuel: Nat, todo: List<&2, G.Value>, +ns: P.Heap()) -> List<&2, G.Sight>:
  match fuel todo:
    case 0n _:
      Nil{}
    case 1n+f Nil{}:
      Nil{}
    case 1n+f Con{+v, t}:
      G.sight(ns, v) <> printed(f, G.join(G.Value, t, G.values_of(ns, v)), ns)

def print_graph(+g: G.Graph) -> List<&2, G.Sight>:
  printed(10n, G.roots(g), G.nodes(g))

# It cannot tell sharing from equal copies; the canonical form can.
def printing_forgets_sharing() -> {print_graph(shared()) == print_graph(unshared()) : List<&2, G.Sight>}:
  {==}

def sharing_differs() -> Yes(G.both(G.meet([0n, 0n], [0n, 1n], shared()), Bool.not(G.meet([0n, 0n], [0n, 1n], unshared())))):
  {==}

def canonical_sees_sharing() -> No(P.same_graph(G.canonical(shared()), G.canonical(unshared()))):
  {==}

# same_form_same_contents needs well-formed graphs: a reference to a node that
# does not exist gets the form of a reference to a blank node.
def dangling() -> G.Graph:
  G.Graph{Nil{}, [G.Ref{5n}]}

def blank() -> G.Graph:
  G.Graph{[G.Node{0n, Nil{}}], [G.Ref{0n}]}

def dangling_same_form() -> {G.canonical(dangling()) == G.canonical(blank()) : G.Graph}:
  {==}

def dangling_other_contents() -> No(E.same_sight(G.look([0n], dangling()), G.look([0n], blank()))):
  {==}

# The names of static fields matter. Values held by differently named fields give
# the same graph of entry points, so a comparison that skips the names (or the
# static fields altogether) calls different states equal.
def statics_of(+a: Nat, +b: Nat) -> S.Snapshot:
  S.Snapshot{Nil{}, Nil{}, [S.Static{a, G.Prim{3n}}, S.Static{b, G.Prim{4n}}]}

def same_statics(a: S.Snapshot, b: S.Snapshot) -> Bool:
  P.same_numbers(S.static_names(S.statics(a)), S.static_names(S.statics(b)))

def nameless_statics_agree() -> {S.entries(statics_of(1n, 2n)) == S.entries(statics_of(1n, 5n)) : G.Graph}:
  {==}

def canonical_keeps_names() -> No(same_statics(S.canonical(statics_of(1n, 2n)), S.canonical(statics_of(1n, 5n)))):
  {==}

# Recording
# ---------

def ran(+p: P.Program(), +m: Nat, +args: P.Vals(), +h: P.Heap(), +w: P.Source) -> P.Res:
  P.run(20n, P.body(p, m), p, args, h, w)

def recorded(+p: P.Program(), +m: Nat, +args: P.Vals(), +h: P.Heap(), +w: P.Source) -> P.Record:
  P.record(m, args, h, ran(p, m, args, h, w))

def nowhere() -> P.Source:
  P.World{Nil{}, 0n}

def is_diverged(v: P.Verdict) -> Bool:
  match v:
    case P.Reproduced{}:
      False{}
    case P.Diverged{}:
      True{}
    case P.NotComparable{}:
      False{}

def is_not_comparable(v: P.Verdict) -> Bool:
  match v:
    case P.Reproduced{}:
      False{}
    case P.Diverged{}:
      False{}
    case P.NotComparable{}:
      True{}

# m(a): a.f = a.f + a.f
def doubling() -> P.Program():
  [P.Let{P.Do{P.Get{0n, 0n}}, P.Let{P.Do{P.Plus{0n, 0n}}, P.Do{P.Put{2n, 0n, 0n}}}}]

def three() -> P.Heap():
  [G.Node{1n, [G.Prim{3n}]}]

def doubling_reproduces() -> Yes(P.reproduced(P.verdict(20n, doubling(), recorded(doubling(), 0n, [G.Ref{0n}], three(), nowhere())))):
  {==}

# A recorder that keeps a reference to the arguments and writes them down at the
# end records the state after the call as the state before it.
def late(k: P.Record) -> P.Record:
  match k:
    case P.Record{m, b, xs, e, +a}:
      P.Record{m, a, xs, e, a}

def late_snapshot_diverges() -> Yes(is_diverged(P.verdict(20n, doubling(),
    late(recorded(doubling(), 0n, [G.Ref{0n}], three(), nowhere()))))):
  {==}

# A recorder that asks the world, for example for the time, is not transparent:
# the program then gets the world's second answer.
def clock() -> P.Source:
  P.World{[
    P.Rule{0n, 7n, G.Graph{Nil{}, [G.Null{}]}, P.Reply{True{}, 1n, Nil{}}, 1n},
    P.Rule{1n, 7n, G.Graph{Nil{}, [G.Null{}]}, P.Reply{True{}, 2n, Nil{}}, 1n}], 0n}

def read_clock() -> P.Code:
  P.Ask{7n, 0n}

def answer(r: P.Res) -> Nat:
  match r:
    case P.Res{P.Returned{G.Prim{c}}, h, s, xs}:
      c
    case P.Res{o, h, s, xs}:
      0n

def program_reads_one() -> {answer(P.run(20n, read_clock(), Nil{}, [G.Null{}], Nil{}, clock())) == 1n : Nat}:
  {==}

def asking_recorder_is_seen() -> {answer(P.run(20n, P.Let{read_clock(), P.Ask{7n, 1n}}, Nil{}, [G.Null{}], Nil{}, clock())) == 2n : Nat}:
  {==}

# A recorder that drops calls without saying so: the counts do not add up.
def silent(log: List<&2, P.Entry>) -> List<&2, P.Entry>:
  match log:
    case Nil{}:
      Nil{}
    case Con{P.Saved{k}, t}:
      P.Saved{k} <> silent(t)
    case Con{P.Dropped{m}, t}:
      silent(t)

def twice() -> P.Code:
  P.Let{P.Call{0n, [0n]}, P.Call{0n, [1n]}}

def budget_of_one() -> List<&2, P.Entry>:
  P.log(P.recorder(P.traced(20n, twice(), doubling(), [G.Ref{0n}], three(), nowhere(), [0n], P.Recorder{Nil{}, Nil{}, [True{}]})))

def accounted(+log: List<&2, P.Entry>) -> Nat:
  Nat.add(P.saved(0n, log), P.dropped(0n, log))

def calls_made() -> {P.times(0n, P.calls(20n, twice(), doubling(), [G.Ref{0n}], three(), nowhere())) == 2n : Nat}:
  {==}

def declared_adds_up() -> {accounted(budget_of_one()) == 2n : Nat}:
  {==}

def silent_does_not() -> {accounted(silent(budget_of_one())) == 1n : Nat}:
  {==}

# Replay
# ------

# complete_records_reproduce speaks of complete records only: a call that reads
# an object that cannot be saved (label 0) is not reproduced, and says so.
def reading() -> P.Program():
  [P.Do{P.Get{0n, 0n}}]

def socket() -> P.Record:
  recorded(reading(), 0n, [G.Ref{0n}], [G.Node{0n, [G.Prim{3n}]}], nowhere())

def lossy_differs() -> No(P.same_record(P.replay(20n, reading(), socket()), socket())):
  {==}

def lossy_is_not_comparable() -> Yes(is_not_comparable(P.verdict(20n, reading(), socket()))):
  {==}

# Without enough fuel, that is, when the replay is stopped by a time limit, the
# verdict abstains.
def stopped_is_not_comparable() -> Yes(is_not_comparable(P.verdict(1n, doubling(),
    recorded(doubling(), 0n, [G.Ref{0n}], three(), nowhere())))):
  {==}

# A limit of the records themselves. `return a` and `return new A(a.f)` leave
# the same record, because the result and the arguments are two snapshots. So
# "reproduced" does not say whether the result is one of the arguments.
def same_object() -> P.Program():
  [P.Do{P.Local{0n}}]

def fresh_copy() -> P.Program():
  [P.Let{P.Do{P.Get{0n, 0n}}, P.Do{P.New{1n, [0n]}}}]

def result_and_argument(r: P.Res) -> G.Graph:
  match r:
    case P.Res{P.Returned{v}, h, s, xs}:
      G.Graph{h, [v, G.Ref{0n}]}
    case P.Res{o, h, s, xs}:
      G.Graph{h, Nil{}}

def aliasing_of_result_not_recorded()
  -> {recorded(same_object(), 0n, [G.Ref{0n}], three(), nowhere()) == recorded(fresh_copy(), 0n, [G.Ref{0n}], three(), nowhere()) : P.Record}:
  {==}

def aliasing_of_result_differs() -> Yes(G.both(
    G.meet([0n], [1n], result_and_argument(ran(same_object(), 0n, [G.Ref{0n}], three(), nowhere()))),
    Bool.not(G.meet([0n], [1n], result_and_argument(ran(fresh_copy(), 0n, [G.Ref{0n}], three(), nowhere())))))):
  {==}

# Evidence
# --------
# Methods of an object with two numbers x and y. They return 1, the outcome that
# is looked for, or 0.

def one() -> P.Code:
  P.Do{P.Number{1n}}

def zero() -> P.Code:
  P.Do{P.Number{0n}}

def first() -> P.Code:           # x != 0
  P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, one(), zero()}}

def and() -> P.Code:             # x != 0 && y != 0
  P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, P.Let{P.Do{P.Get{1n, 1n}}, P.If{0n, one(), zero()}}, zero()}}

def or() -> P.Code:              # x != 0 || y != 0
  P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, one(), P.Let{P.Do{P.Get{1n, 1n}}, P.If{0n, one(), zero()}}}}

# Version 0 has all three methods; version 1 replaces the first one by `or`.
def versions() -> E.Versions():
  [[first(), and(), or()], [or(), and(), or()]]

def judge(g: G.Graph, e: P.Ending) -> E.Class:
  match e:
    case P.Gave{G.Graph{ns, Con{G.Prim{0n}, t}}}:
      E.Miss{}
    case P.Gave{G.Graph{ns, Con{G.Prim{1n+c}, t}}}:
      E.Hit{}
    case _:
      E.Unclear{}

def called(+m: Nat, x: Nat, y: Nat) -> P.Record:
  recorded(E.version(versions(), 0n), m, [G.Ref{0n}], [G.Node{1n, [G.Prim{x}, G.Prim{y}]}], nowhere())

def trial_of(m: Maybe<&2, E.Behaviour>, v: Nat, k: P.Record, +g: G.Graph) -> List<&2, E.Trial>:
  match m:
    case None{}:
      Nil{}
    case Some{+b}:
      [E.Trial{v, k, g, b, judge(g, E.end(b))}]

def class_shown(ts: List<&2, E.Trial>) -> E.Class:
  match ts:
    case Nil{}:
      E.Unclear{}
    case Con{E.Trial{v, k, g, b, c}, t}:
      c

# Run version v on the changed call.
def try(+v: Nat, +c: E.Change) -> List<&2, E.Trial>:
  trial_of(E.shows(20n, E.version(versions(), v), E.call(c), E.state(c)), v, E.call(c), E.state(c))

def set_x() -> E.Edit:
  E.Splice{[0n], 0n, [G.Prim{0n}], [G.Prim{1n}]}

def set_y() -> E.Edit:
  E.Splice{[0n], 1n, [G.Prim{0n}], [G.Prim{1n}]}

def set_both(+m: Nat) -> E.Change:
  E.Change{called(m, 0n, 0n), Nil{}, [set_x(), set_y()]}

def all_trials(+c: E.Change) -> List<&2, E.Trial>:
  G.join(E.Trial, try(0n, E.unchanged(E.call(c))), G.join(E.Trial, try(0n, c),
    G.join(E.Trial, try(0n, E.without(c, 0n)), try(0n, E.without(c, 1n)))))

def reproduction_accepted() -> Yes(E.check(E.Reproduces{0n, called(1n, 0n, 0n)}, all_trials(set_both(1n)))):
  {==}

def trials_confirmed() -> Yes(E.rerun(all_trials(set_both(1n)), 20n, versions())):
  {==}

# `and` needs both edits ...
def minimal_flip_accepted() -> Yes(E.check(E.FlipsMinimally{0n, set_both(1n)}, all_trials(set_both(1n)))):
  {==}

# ... `first` needs only one. Both together still flip it, so a checker that
# skipped the deletions would accept a false claim of minimality.
def larger_flip_accepted() -> Yes(E.check(E.Flips{0n, set_both(0n)}, all_trials(set_both(0n)))):
  {==}

def larger_flip_not_minimal() -> No(E.check(E.FlipsMinimally{0n, set_both(0n)}, all_trials(set_both(0n)))):
  {==}

def without_y_still_hits() -> {class_shown(try(0n, E.without(set_both(0n), 1n))) == E.Hit{} : E.Class}:
  {==}

# A trial that is missing is not assumed.
def missing_deletion_noticed() -> No(E.check(E.FlipsMinimally{0n, set_both(1n)},
    G.join(E.Trial, try(0n, E.unchanged(called(1n, 0n, 0n))), try(0n, set_both(1n))))):
  {==}

# Setting x makes the call hit, and unsetting it in another call makes that miss.
def back(+m: Nat) -> E.Change:
  E.one_edit(called(m, 1n, 1n), E.reverse(set_x()))

def behaviour_or(ts: List<&2, E.Trial>, d: E.Behaviour) -> E.Behaviour:
  match ts:
    case Nil{}:
      d
    case Con{E.Trial{v, k, g, b, c}, t}:
      b

def reverses(+m: Nat) -> E.Claim:
  E.Reverses{0n, called(m, 0n, 0n), set_x(), called(m, 1n, 1n), behaviour_or(try(0n, back(m)), E.behaviour(called(m, 0n, 0n)))}

def pair_trials(+m: Nat) -> List<&2, E.Trial>:
  G.join(E.Trial, try(0n, E.unchanged(called(m, 0n, 0n))), G.join(E.Trial, try(0n, E.one_edit(called(m, 0n, 0n), set_x())),
    G.join(E.Trial, try(0n, E.unchanged(called(m, 1n, 1n))), try(0n, back(m)))))

def reversal_accepted() -> Yes(E.check(reverses(0n), pair_trials(0n))):
  {==}

# In `or`, y keeps the other call a hit.
def failed_reversal_noticed() -> No(E.check(reverses(2n), pair_trials(2n))):
  {==}

def undone_edit_still_hits() -> {class_shown(try(0n, back(2n))) == E.Hit{} : E.Class}:
  {==}

# Inserting, removing and replacing in one list, with slots counted in the
# unedited one: [3, 4, 5] without its first element, with 7 and 8 before the
# last one, and the last one replaced by 9.
def list_edits() -> List<&2, E.Edit>:
  [E.Splice{[0n], 0n, [G.Prim{3n}], Nil{}}, E.Splice{[0n], 2n, Nil{}, [G.Prim{7n}]},
    E.Splice{[0n], 2n, Nil{}, [G.Prim{8n}]}, E.Splice{[0n], 2n, [G.Prim{5n}], [G.Prim{9n}]}]

def a_list(vs: P.Vals()) -> G.Graph:
  G.Graph{[G.Node{1n, vs}], [G.Ref{0n}]}

def list_edits_apply() -> Yes(E.edits_apply(list_edits(), a_list([G.Prim{3n}, G.Prim{4n}, G.Prim{5n}]))):
  {==}

def list_edited() -> {E.apply(list_edits(), a_list([G.Prim{3n}, G.Prim{4n}, G.Prim{5n}]), a_list([G.Prim{3n}, G.Prim{4n}, G.Prim{5n}]))
    == a_list([G.Prim{4n}, G.Prim{7n}, G.Prim{8n}, G.Prim{9n}]) : G.Graph}:
  {==}

# Edits of one slot twice, or in the wrong order, do not apply.
def overlap_refused() -> No(E.edits_apply([E.Splice{[0n], 0n, [G.Prim{3n}], [G.Prim{6n}]}, E.Splice{[0n], 0n, [G.Prim{3n}], [G.Prim{7n}]}],
    a_list([G.Prim{3n}]))):
  {==}

# Version 1 changes what the call (0, 1) returns, and not what (0, 0) returns.
def two_calls() -> List<&2, P.Record>:
  [called(0n, 0n, 0n), called(0n, 0n, 1n)]

def compared() -> List<&2, E.Trial>:
  G.join(E.Trial, try(0n, E.unchanged(called(0n, 0n, 0n))), G.join(E.Trial, try(0n, E.unchanged(called(0n, 0n, 1n))),
    G.join(E.Trial, try(1n, E.unchanged(called(0n, 0n, 0n))), try(1n, E.unchanged(called(0n, 0n, 1n))))))

def exact_change_accepted() -> Yes(E.check(E.ChangesExactly{0n, 1n, two_calls(), [False{}, True{}]}, compared())):
  {==}

def hidden_change_noticed() -> No(E.check(E.ChangesExactly{0n, 1n, two_calls(), [False{}, False{}]}, compared())):
  {==}

def claimed_change_noticed() -> No(E.check(E.ChangesExactly{0n, 1n, two_calls(), [True{}, True{}]}, compared())):
  {==}

# The checker alone believes what a trial says it showed. A forged trial passes
# it, and is found when the trials are run again.
def forged() -> List<&2, E.Trial>:
  +k = called(0n, 0n, 1n)
  [E.Trial{1n, k, E.state(E.unchanged(k)), E.behaviour(k), E.Miss{}}]

def forgery_accepted() -> Yes(E.check(E.Reproduces{1n, called(0n, 0n, 1n)}, forged())):
  {==}

def forgery_found_by_rerun() -> No(E.rerun(forged(), 20n, versions())):
  {==}
