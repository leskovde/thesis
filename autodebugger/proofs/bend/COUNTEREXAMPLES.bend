import Base
import ./graph.bend as G
import ./snapshot.bend as S
import ./program.bend as P
import ./evidence.bend as E
import ./gaps.bend as U
import ./gate.bend as T
import ./experiments.bend as X
import ./lemmas.bend as L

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

def judge_end(e: P.Ending) -> E.Class:
  match e:
    case P.Gave{G.Graph{ns, Con{G.Prim{0n}, t}}}:
      E.Miss{}
    case P.Gave{G.Graph{ns, Con{G.Prim{1n+c}, t}}}:
      E.Hit{}
    case _:
      E.Unclear{}

def judge(k: P.Record, g: G.Graph, b: E.Behaviour) -> E.Class:
  judge_end(E.end(b))

def called(+m: Nat, x: Nat, y: Nat) -> P.Record:
  recorded(E.version(versions(), 0n), m, [G.Ref{0n}], [G.Node{1n, [G.Prim{x}, G.Prim{y}]}], nowhere())

def trial_of(m: Maybe<&2, E.Behaviour>, v: Nat, +k: P.Record, +g: G.Graph) -> List<&2, E.Trial>:
  match m:
    case None{}:
      Nil{}
    case Some{+b}:
      [E.Trial{v, k, g, b, judge(k, g, b)}]

def class_shown(ts: List<&2, E.Trial>) -> E.Class:
  match ts:
    case Nil{}:
      E.Unclear{}
    case Con{E.Trial{v, k, g, b, c}, t}:
      c

# Run version v on the changed call.
def try(+v: Nat, +c: E.Change) -> List<&2, E.Trial>:
  trial_of(E.shows(False{}, 20n, E.version(versions(), v), E.call(c), E.state(c)), v, E.call(c), E.state(c))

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

def trials_confirmed() -> Yes(E.rerun(all_trials(set_both(1n)), False{}, 20n, versions())):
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

def forgery_found_by_rerun() -> No(E.rerun(forged(), False{}, 20n, versions())):
  {==}

# What several contrasts do not say
# ---------------------------------
# A call "fails" here if it returns 0. The contrasts below are accepted, and each
# makes the call succeed.

# x && y && z ? 0 : 1
def all_three() -> P.Code:
  P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, P.Let{P.Do{P.Get{1n, 1n}}, P.If{0n, P.Let{P.Do{P.Get{2n, 2n}}, P.If{0n, zero(), one()}}, one()}}, one()}}

# x == y ? 0 : 1
def equal_two() -> P.Code:
  P.Let{P.Do{P.Get{0n, 0n}}, P.Let{P.Do{P.Get{1n, 1n}}, P.Let{P.Do{P.Same{0n, 1n}}, P.If{0n, zero(), one()}}}}

# x != 0 ? 0 : 1
def not_zero() -> P.Code:
  P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, zero(), one()}}

# x && y ? 0 : 1
def first_two() -> P.Code:
  P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, P.Let{P.Do{P.Get{1n, 1n}}, P.If{0n, zero(), one()}}, one()}}

def failing() -> E.Versions():
  [[all_three(), equal_two(), not_zero(), first_two()]]

# The call with x = y = z = 1, which fails in all four methods.
def ones(+m: Nat) -> P.Record:
  recorded(E.version(failing(), 0n), m, [G.Ref{0n}], [G.Node{1n, [G.Prim{1n}, G.Prim{1n}, G.Prim{1n}]}], nowhere())

def set(i: Nat, n: Nat) -> E.Edit:
  E.Splice{[0n], i, [G.Prim{1n}], [G.Prim{n}]}

def tried(+c: E.Change) -> List<&2, E.Trial>:
  trial_of(E.shows(False{}, 20n, E.version(failing(), 0n), E.call(c), E.state(c)), 0n, E.call(c), E.state(c))

def after(+m: Nat, es: List<&2, E.Edit>) -> E.Class:
  class_shown(tried(E.Change{ones(m), Nil{}, es}))

def x_and_y(+m: Nat) -> List<&2, E.Change>:
  [E.one_edit(ones(m), set(0n, 0n)), E.one_edit(ones(m), set(1n, 0n))]

def contrasts_accepted(+m: Nat) -> Bool:
  E.all_flip(x_and_y(m), False{}, G.join(E.Trial, tried(E.unchanged(ones(m))),
    G.join(E.Trial, tried(E.one_edit(ones(m), set(0n, 0n))), tried(E.one_edit(ones(m), set(1n, 0n))))), 0n, ones(m))

# 1. The listed places together need not suffice for the failure. x and y are
# listed, and nobody tried z. With x and y as recorded and another z, the call
# succeeds. So "it fails while x = 1 and y = 1" is false.
def two_of_three_accepted() -> Yes(contrasts_accepted(0n)):
  {==}

def listed_places_do_not_suffice() -> {after(0n, [set(2n, 0n)]) == E.Hit{} : E.Class}:
  {==}

# 2. Changing two listed places together may fail again.
def either_side_accepted() -> Yes(contrasts_accepted(1n)):
  {==}

def both_sides_fail_again() -> {after(1n, [set(0n, 0n), set(1n, 0n)]) == E.Miss{} : E.Class}:
  {==}

# 3. A contrast is about its new value. Another value at that place may still fail.
def zero_avoids_it() -> {after(2n, [set(0n, 0n)]) == E.Hit{} : E.Class}:
  {==}

def two_does_not() -> {after(2n, [set(0n, 2n)]) == E.Miss{} : E.Class}:
  {==}

# What one call cannot tell
# -------------------------
# An order pays cash (x), has a fraction of a unit (y) and is express (z). Method
# 2 bills every cash order wrong, method 3 only those with a fraction. The
# recorded order has all three. Its neighbours that were tried differ in x and z.
def bills_agree(+es: List<&2, E.Edit>) -> Bool:
  E.same_class(after(2n, es), after(3n, es))

def recorded_order_agrees() -> Yes(bills_agree(Nil{})):
  {==}

def not_cash_agrees() -> Yes(bills_agree([set(0n, 0n)])):
  {==}

def not_express_agrees() -> Yes(bills_agree([set(2n, 0n)])):
  {==}

def neither_agrees() -> Yes(bills_agree([set(0n, 0n), set(2n, 0n)])):
  {==}

# A cash order without a fraction, which nobody tried, tells them apart.
def cash_is_wrong() -> {after(2n, [set(1n, 0n)]) == E.Miss{} : E.Class}:
  {==}

def cash_and_fraction_is_right() -> {after(3n, [set(1n, 0n)]) == E.Hit{} : E.Class}:
  {==}

# The two sets of wrong orders, and an experimenter that tries this order. It
# outputs something else for each: the law about equal sets is not empty.
type Order is Data:
  Order{cash: Bool, cents: Nat}

def cash(o: Order) -> Bool:
  match o:
    case Order{c, n}:
      c

def cash_and_fraction(o: Order) -> Bool:
  match o:
    case Order{c, n}:
      G.both(c, Bool.not(G.eq(n, 0n)))

def tries_whole_cash() -> X.Experimenter<Order, Nat>:
  X.Try{Order{True{}, 0n}, X.Stop{1n}, X.Stop{2n}}

def tells_cash() -> X.Outputs(Order, Nat, tries_whole_cash(), cash, 2n):
  (True{}, ({==}, {==}))

def tells_cash_and_fraction() -> X.Outputs(Order, Nat, tries_whole_cash(), cash_and_fraction, 1n):
  (False{}, ({==}, {==}))

# Conditions and fixes
# --------------------
# Cash is to be rounded down, and everything else billed to the cent. The program
# never rounds. A bill is its number of cents here.
def due(o: Order) -> Nat:
  match o:
    case Order{False{}, n}:
      n
    case Order{True{}, n}:
      0n

def bill(o: Order) -> Nat:
  match o:
    case Order{c, n}:
      n

def is_right(+o: Order, n: Nat) -> Bool:
  G.eq(n, due(o))

# cash_and_fraction is the exact condition ...
def condition_is_exact(o: Order) -> {cash_and_fraction(o) == Bool.not(is_right(o, bill(o))) : Bool}:
  match o:
    case Order{False{}, +n}:
      %Equal.sym(Bool, G.eq(n, n), True{}, L.eq_refl(n)) : {False{} == Bool.not(_) : Bool}
      {==}
    case Order{True{}, n}:
      {==}

# ... and this fix changes nothing outside it, but rounds up to one cent.
def round_up(o: Order) -> Nat:
  match o:
    case Order{False{}, n}:
      n
    case Order{True{}, 0n}:
      0n
    case Order{True{}, 1n+n}:
      1n

def changes_only_there(o: Order, e: {cash_and_fraction(o) == False{} : Bool}) -> {round_up(o) == bill(o) : Nat}:
  match o:
    case Order{False{}, n}:
      {==}
    case Order{True{}, 0n}:
      {==}
    case Order{True{}, 1n+n}:
      L.clash({1n == 1n+n : Nat}, Equal.sym(Bool, True{}, False{}, e))

def still_wrong_inside() -> No(is_right(Order{True{}, 5n}, round_up(Order{True{}, 5n}))):
  {==}

# A misunderstanding: "fractions are never billed". The condition and the fix that
# follow from it agree on every order: the fix changes a bill exactly where the
# condition says that it was wrong. The order that was complained about is even
# repaired. Both are wrong.
def fraction(o: Order) -> Bool:
  match o:
    case Order{c, n}:
      Bool.not(G.eq(n, 0n))

def never_bill(o: Order) -> Nat:
  0n

def they_agree(o: Order) -> {fraction(o) == Bool.not(G.eq(bill(o), never_bill(o))) : Bool}:
  match o:
    case Order{c, n}:
      {==}

def complaint_repaired() -> Yes(is_right(Order{True{}, 5n}, never_bill(Order{True{}, 5n}))):
  {==}

def condition_blames_right_order() -> Yes(G.both(fraction(Order{False{}, 5n}), is_right(Order{False{}, 5n}, bill(Order{False{}, 5n})))):
  {==}

def fix_breaks_right_order() -> No(is_right(Order{False{}, 5n}, never_bill(Order{False{}, 5n}))):
  {==}

# Evidence with gaps
# ------------------
# The argument has a number x and a socket, which cannot be saved and holds 3.

def with_socket(x: Nat, n: Nat) -> P.Heap():
  [G.Node{1n, [G.Prim{x}, G.Ref{1n}]}, G.Node{0n, [G.Prim{n}]}]

# r = new R(a.socket); a.socket == r.f && a.x != 0
def passes_socket() -> P.Code:
  P.Let{P.Do{P.Get{0n, 1n}}, P.Let{P.Do{P.New{2n, [0n]}}, P.Let{P.Do{P.Get{0n, 0n}}, P.Let{P.Do{P.Same{0n, 2n}},
    P.If{0n, P.Let{P.Do{P.Get{4n, 0n}}, P.If{0n, one(), zero()}}, zero()}}}}}

# a.socket.n != 0
def reads_socket() -> P.Code:
  P.Let{P.Do{P.Get{0n, 1n}}, P.Let{P.Do{P.Get{0n, 0n}}, P.If{0n, one(), zero()}}}

# try { a.socket.n = 0; return 1 } catch (...) { return 0 }
def writes_socket() -> P.Code:
  P.Try{P.Let{P.Do{P.Get{0n, 1n}}, P.Let{P.Do{P.Number{0n}}, P.Let{P.Do{P.Put{1n, 0n, 0n}}, one()}}}, zero()}

# ask(a.socket)
def sends_socket() -> P.Code:
  P.Let{P.Do{P.Get{0n, 1n}}, P.Ask{7n, 0n}}

def sockets() -> E.Versions():
  [[passes_socket(), reads_socket(), writes_socket(), sends_socket()]]

def with_gap(+m: Nat, +x: Nat) -> P.Record:
  recorded(E.version(sockets(), 0n), m, [G.Ref{0n}], with_socket(x, 3n), nowhere())

def watched(+m: Nat, +x: Nat) -> Maybe<&2, E.Behaviour>:
  E.shows(True{}, 20n, E.version(sockets(), 0n), with_gap(m, x), E.state(E.unchanged(with_gap(m, x))))

# What the program does without a watch from the state f.
def unwatched(+m: Nat, +f: G.Graph) -> Maybe<&2, E.Behaviour>:
  E.really(20n, E.version(sockets(), 0n), with_gap(m, 1n), f)

def full(+x: Nat, +n: Nat) -> G.Graph:
  G.Graph{with_socket(x, n), [G.Ref{0n}]}

def class_of(m: Maybe<&2, E.Behaviour>) -> E.Class:
  match m:
    case None{}:
      E.Unclear{}
    case Some{b}:
      judge_end(E.end(b))

def nothing_shown(m: Maybe<&2, E.Behaviour>) -> Bool:
  match m:
    case None{}:
      True{}
    case Some{b}:
      False{}

# The snapshot fits states with any content of the socket ...
def three_fits() -> E.Completes(full(1n, 3n), E.state(E.unchanged(with_gap(1n, 1n)))):
  ({==}, {==})

def zero_fits() -> E.Completes(full(1n, 0n), E.state(E.unchanged(with_gap(1n, 1n)))):
  ({==}, {==})

# ... on which the program, if it reads the socket, does different things. An
# unwatched replay from the snapshot would report one of them.
def socket_holds_three() -> {class_of(unwatched(1n, full(1n, 3n))) == E.Hit{} : E.Class}:
  {==}

def socket_holds_zero() -> {class_of(unwatched(1n, full(1n, 0n))) == E.Miss{} : E.Class}:
  {==}

def unwatched_replay_errs() -> {class_of(unwatched(1n, E.state(E.unchanged(with_gap(1n, 1n))))) == E.Miss{} : E.Class}:
  {==}

# The watched replay shows nothing, also for a write inside a handler, and when
# the socket is handed to the outside world.
def socket_read_stops() -> Yes(nothing_shown(watched(1n, 1n))):
  {==}

def socket_write_stops() -> Yes(nothing_shown(watched(2n, 1n))):
  {==}

def socket_sent_stops() -> Yes(nothing_shown(watched(3n, 1n))):
  {==}

# Storing the socket and comparing it is allowed. This flip is accepted with gaps
# and confirmed, refused without gaps, and true of the program on the full states.
def gap_flip() -> E.Change:
  E.one_edit(with_gap(0n, 0n), E.Splice{[0n], 0n, [G.Prim{0n}], [G.Prim{1n}]})

def gap_trial(+c: E.Change) -> List<&2, E.Trial>:
  trial_of(E.shows(True{}, 20n, E.version(sockets(), 0n), E.call(c), E.state(c)), 0n, E.call(c), E.state(c))

def gap_trials() -> List<&2, E.Trial>:
  G.join(E.Trial, gap_trial(E.unchanged(with_gap(0n, 0n))), gap_trial(gap_flip()))

def gap_flip_accepted() -> Yes(E.check_with_gaps(E.Flips{0n, gap_flip()}, gap_trials())):
  {==}

def gap_flip_confirmed() -> Yes(E.rerun(gap_trials(), True{}, 20n, sockets())):
  {==}

def gap_flip_refused_without_gaps() -> No(E.check(E.Flips{0n, gap_flip()}, gap_trials())):
  {==}

def gap_flip_really_misses() -> {class_of(unwatched(0n, full(0n, 3n))) == E.Miss{} : E.Class}:
  {==}

def gap_flip_really_hits() -> {class_of(unwatched(0n, full(1n, 3n))) == E.Hit{} : E.Class}:
  {==}

# Gaps as slots
# -------------

# Object 0 holds the static fields and the arguments. Local 0 refers to it.
def holder() -> U.Vals():
  [U.Ref{0n}]

def known_slot(v: U.Value) -> U.Slot:
  U.Slot{False{}, True{}, v}

# A gap that may hold null, and one that is known to hold an object or known not to.
def gap(v: U.Value) -> U.Slot:
  U.Slot{True{}, False{}, v}

def unsaved(v: U.Value) -> U.Slot:
  U.Slot{True{}, True{}, v}

def app(ss: List<&2, U.Slot>) -> U.Object:
  U.Object{False{}, 1n, ss}

def jdk(ss: List<&2, U.Slot>) -> U.Object:
  U.Object{True{}, 1n, ss}

def one_slot(s: U.Slot) -> U.State:
  U.State{[app([s])], []}

# if (holder.f != null && holder.f != 0) 1 else 2
def reads() -> U.Code:
  U.Let{U.Do{U.Get{0n, 0n}}, U.If{0n, U.Do{U.Number{1n}}, U.Do{U.Number{2n}}}}

def replayed(code: U.Code, s: U.State) -> U.Out:
  U.out(U.replay(20n, code, [], holder(), s))

def happened(code: U.Code, s: U.State) -> U.Out:
  U.out(U.real(20n, code, [], holder(), s))

def Same(+s: U.State, +t: U.State) -> Data:
  {U.known(s) == U.known(t) : U.State}

def Ends(+o: U.Out, +n: Nat) -> Data:
  {o == U.Returned{U.Prim{n}} : U.Out}

# 1. A gap that is read without notice. The states differ only in the gap, and
# the unwatched runs differ. The watched ones stop, both at slot 0 of object 0.
def unnoticed_same() -> Same(one_slot(gap(U.Prim{0n})), one_slot(gap(U.Prim{7n}))):
  {==}

def unnoticed_marked() -> Yes(U.marked(one_slot(gap(U.Prim{0n})))):
  {==}

def unnoticed_one() -> Ends(happened(reads(), one_slot(gap(U.Prim{0n}))), 2n):
  {==}

def unnoticed_other() -> Ends(happened(reads(), one_slot(gap(U.Prim{7n}))), 1n):
  {==}

def noticed() -> {replayed(reads(), one_slot(gap(U.Prim{0n}))) == U.Touched{0n, 0n} : U.Out}:
  {==}

# The same with nothing but a null check after the load: null here, an object there.
def null_check_one() -> Ends(happened(reads(), one_slot(gap(U.Null{}))), 2n):
  {==}

def null_check_other() -> Ends(happened(reads(), U.State{[app([gap(U.Far{0n})])], [app([])]}), 1n):
  {==}

def null_check_noticed() -> {replayed(reads(), one_slot(gap(U.Null{}))) == U.Touched{0n, 0n} : U.Out}:
  {==}

# holder.f == null as one step. If nobody knows whether f is null, it stops too.
def tests() -> U.Code:
  U.Do{U.IsNull{0n, 0n}}

def null_test_noticed() -> {replayed(tests(), one_slot(gap(U.Null{}))) == U.Touched{0n, 0n} : U.Out}:
  {==}

# An object that could not be saved is known not to be null, so the check passes,
# and loading the object still stops.
def null_test_allowed() -> Ends(replayed(tests(), one_slot(unsaved(U.Prim{0n}))), 0n):
  {==}

def null_test_real() -> Ends(happened(tests(), U.State{[app([unsaved(U.Far{0n})])], [app([])]}), 0n):
  {==}

def null_test_same() -> Same(one_slot(unsaved(U.Prim{0n})), U.State{[app([unsaved(U.Far{0n})])], [app([])]}):
  {==}

def unsaved_load_noticed() -> {replayed(reads(), one_slot(unsaved(U.Prim{0n}))) == U.Touched{0n, 0n} : U.Out}:
  {==}

# A field that nobody looked at must not be marked like that. This one was null:
# the replay says 0, the real run 1.
def null_test_wrong_mark() -> Ends(happened(tests(), one_slot(gap(U.Null{}))), 1n):
  {==}

# And with nothing but ==: is the content of the gap the holder itself?
def compares() -> U.Code:
  U.Let{U.Do{U.Get{0n, 0n}}, U.Do{U.Same{0n, 1n}}}

def identity_one() -> Ends(happened(compares(), one_slot(gap(U.Null{}))), 0n):
  {==}

def identity_other() -> Ends(happened(compares(), one_slot(gap(U.Ref{0n}))), 1n):
  {==}

def identity_noticed() -> {replayed(compares(), one_slot(gap(U.Null{}))) == U.Touched{0n, 0n} : U.Out}:
  {==}

# 2. A static field that is missing but not marked. The replay sees its initial
# value 0 and touches nothing, although the real run saw 7. The states have no
# gaps, and what is known of them differs.
def missing_static_replayed() -> Ends(replayed(reads(), one_slot(known_slot(U.Prim{0n}))), 2n):
  {==}

def missing_static_real() -> Ends(happened(reads(), one_slot(known_slot(U.Prim{7n}))), 1n):
  {==}

def missing_static_uncounted() -> {U.gaps(one_slot(known_slot(U.Prim{0n}))) == 0n : Nat}:
  {==}

# 3. A JDK object (object 1) with a gap, that is not treated as a gap itself.
# holder.list.get(0): the JDK code reads the gap, and nobody notices.
def jdk_state(v: U.Value) -> U.State:
  U.State{[app([known_slot(U.Ref{1n})]), jdk([gap(v)])], []}

def reads_through() -> U.Code:
  U.Let{U.Do{U.Get{0n, 0n}}, U.Let{U.Do{U.Get{0n, 0n}}, U.If{0n, U.Do{U.Number{1n}}, U.Do{U.Number{2n}}}}}

def jdk_same() -> Same(jdk_state(U.Prim{0n}), jdk_state(U.Prim{7n})):
  {==}

def jdk_replayed() -> Ends(replayed(reads_through(), jdk_state(U.Prim{0n})), 2n):
  {==}

def jdk_real() -> Ends(happened(reads_through(), jdk_state(U.Prim{7n})), 1n):
  {==}

# Only the condition `marked` excludes it.
def jdk_unmarked() -> No(U.marked(jdk_state(U.Prim{0n}))):
  {==}

# If the slot that leads to the JDK object is the gap, the replay stops there.
def jdk_as_gap() -> U.State:
  U.State{[app([gap(U.Far{0n})])], [jdk([known_slot(U.Prim{7n})])]}

def jdk_as_gap_marked() -> Yes(U.marked(jdk_as_gap())):
  {==}

def jdk_as_gap_noticed() -> {replayed(reads_through(), jdk_as_gap()) == U.Touched{0n, 0n} : U.Out}:
  {==}

# 4. An object that was not recorded, behind a slot that is not marked.
def opaque(n: Nat) -> U.State:
  U.State{[app([known_slot(U.Far{0n})])], [app([known_slot(U.Prim{n})])]}

def opaque_same() -> Same(opaque(0n), opaque(7n)):
  {==}

def opaque_replayed() -> Ends(replayed(reads_through(), opaque(0n)), 2n):
  {==}

def opaque_real() -> Ends(happened(reads_through(), opaque(7n)), 1n):
  {==}

def opaque_unmarked() -> No(U.marked(opaque(0n))):
  {==}

# A handler does not hide a touched gap.
def touch_not_caught() -> {replayed(U.Try{reads(), U.Do{U.Number{3n}}}, one_slot(gap(U.Prim{0n}))) == U.Touched{0n, 0n} : U.Out}:
  {==}

# The laws are not empty. This run starts with two gaps (slots 1 and 2 of the
# holder). It writes through one alias and reads through the other, calls,
# branches on what it read, overwrites a gap and then reads that slot:
#   a = holder.f; b = a; a.g = 5; if (b.g) call m0(holder) else throw 0
#   m0(h): h.log = 9; return h.log
def busy() -> U.Code:
  U.Let{U.Do{U.Get{0n, 0n}},
    U.Let{U.Do{U.Local{0n}},
      U.Let{U.Do{U.Number{5n}},
        U.Let{U.Do{U.Put{2n, 0n, 0n}},
          U.Let{U.Do{U.Get{2n, 0n}},
            U.If{0n, U.Call{0n, [5n]}, U.Do{U.Throw{0n}}}}}}}}

def logs() -> U.Program():
  [U.Let{U.Do{U.Number{9n}}, U.Let{U.Do{U.Put{1n, 1n, 0n}}, U.Do{U.Get{2n, 1n}}}}]

def busy_state(a: U.Value, b: U.Value) -> U.State:
  U.State{[app([known_slot(U.Ref{1n}), gap(a), gap(b)]), app([known_slot(U.Prim{3n})])], [app([])]}

def busy_same() -> Same(busy_state(U.Null{}, U.Null{}), busy_state(U.Far{0n}, U.Prim{4n})):
  {==}

def busy_marked() -> Yes(U.marked(busy_state(U.Null{}, U.Null{}))):
  {==}

def busy_gaps() -> {U.gaps(busy_state(U.Null{}, U.Null{})) == 2n : Nat}:
  {==}

def busy_replayed() -> Ends(U.out(U.replay(20n, busy(), logs(), holder(), busy_state(U.Null{}, U.Null{}))), 9n):
  {==}

def busy_real() -> Ends(U.out(U.real(20n, busy(), logs(), holder(), busy_state(U.Far{0n}, U.Prim{4n}))), 9n):
  {==}

def busy_changes() -> {U.changes(busy_state(U.Far{0n}, U.Prim{4n}),
      U.after(U.real(20n, busy(), logs(), holder(), busy_state(U.Far{0n}, U.Prim{4n}))))
    == [U.Kept{}, U.Filled{U.Prim{9n}}, U.Kept{}, U.Changed{U.Prim{3n}, U.Prim{5n}}] : List<&2, U.Change>}:
  {==}

# The gate
# --------
# What passing the gate does not mean. A bill is again a number of cents, and
# `due` is what is right. A version number stands for a program, its contracts,
# and the permission of the change that made it.

def zero_if(b: Bool, n: Nat) -> Nat:
  match b:
    case True{}:
      0n
    case False{}:
      n

def except_seven(o: Order) -> Nat:
  match o:
    case Order{True{}, n}:
      n
    case Order{False{}, +n}:
      zero_if(G.eq(n, 7n), n)

def program(v: Nat, o: Order) -> Nat:
  match v:
    case 0n:              # never rounds
      bill(o)
    case 1n:              # right
      due(o)
    case 2n:              # follows from "fractions are never billed"
      never_bill(o)
    case 3n:              # bills nothing for a card order of 7 cents
      except_seven(o)
    case 4n:
      except_seven(o)
    case 5n:
      never_bill(o)
    case 6n:
      due(o)
    case 7n:
      due(o)
    case 8n:
      never_bill(o)
    case 9n:
      never_bill(o)
    case 10n:
      bill(o)
    case 11n:             # one cent too much
      1n+bill(o)
    case 12n:
      bill(o)
    case 13n:
      due(o)
    case 14n:
      bill(o)
    case 15n:
      bill(o)
    case _:
      due(o)

def to_the_cent(o: Order, b: Nat) -> Bool:
  G.eq(b, bill(o))

def right_for_cards(+o: Order, b: Nat) -> Bool:
  G.either(cash(o), is_right(o, b))

def not_too_much(o: Order, b: Nat) -> Bool:
  G.lt(b, 1n+bill(o))

def contracts(v: Nat, o: Order, b: Nat) -> Bool:
  match v:
    case 0n:              # nothing is checked yet
      True{}
    case 1n:
      is_right(o, b)
    case 2n:
      G.eq(b, 0n)
    case 3n:
      True{}
    case 4n:
      True{}
    case 5n:
      not_too_much(o, b)
    case 6n:
      right_for_cards(o, b)
    case 7n:              # nothing is checked any more
      True{}
    case 8n:
      True{}
    case 9n:              # the text of version 1, whose helper now returns 0
      G.eq(b, never_bill(o))
    case 10n:
      not_too_much(o, b)
    case 11n:
      True{}
    case 12n:
      to_the_cent(o, b)
    case 13n:
      to_the_cent(o, b)
    case 14n:
      is_right(o, b)
    case 15n:
      is_right(o, b)
    case _:
      is_right(o, b)

def cash_made_right(+o: Order, b: Nat) -> Bool:
  G.both(cash(o), is_right(o, b))

def permission(v: Nat, o: Order, a: Nat, b: Nat) -> Bool:
  match v:
    case 1n:              # cash may change to what is right
      cash_made_right(o, b)
    case 2n:              # any bill may become 0
      G.eq(b, 0n)
    case 5n:              # anything may change
      True{}
    case 8n:
      True{}
    case 11n:             # cash may change
      cash(o)
    case 13n:
      cash_made_right(o, b)
    case _:
      False{}

# Recorded call 0 is the cash order that was complained about.
def start(c: Nat) -> Order:
  match c:
    case 0n:
      Order{True{}, 5n}
    case 1n:
      Order{False{}, 5n}
    case _:
      Order{False{}, 7n}

# Every report below is computed from the programs, so it is true by
# construction (true_rows); its ratchet is proven where it says Yes.
def yes_no(b: Bool) -> T.Answer:
  match b:
    case True{}:
      T.Yes{}
    case False{}:
      T.No{}

def same_or_not(b: Bool) -> T.Compared:
  match b:
    case True{}:
      T.Equal{}
    case False{}:
      T.Different{}

def row(+base: Nat, +to: Nat, +c: Nat) -> T.Row:
  +o = start(c)
  T.Row{c, same_or_not(G.eq(program(base, o), program(to, o))), yes_no(permission(to, o, program(base, o), program(to, o))),
    yes_no(contracts(to, o, program(to, o))), False{}}

def rows(+base: Nat, +to: Nat, cs: List<&2, Nat>) -> List<&2, T.Row>:
  match cs:
    case Nil{}:
      Nil{}
    case Con{+c, t}:
      row(base, to, c) <> rows(base, to, t)

# A change with a proven ratchet that no person looked at. Its new
# contracts must refuse a bill of `wrong` cents for call 0. 5 cents are what was
# complained about.
def change(+base: Nat, +to: Nat, wrong: Nat, cs: List<&2, Nat>) -> T.Report:
  T.Report{base, to, T.Yes{}, False{}, yes_no(Bool.not(contracts(to, start(0n), wrong))), rows(base, to, cs)}

# The same without new contracts: then no contract has to show its teeth.
def change_code(+base: Nat, +to: Nat, cs: List<&2, Nat>) -> T.Report:
  T.Report{base, to, T.Yes{}, False{}, T.Yes{}, rows(base, to, cs)}

def approved_weakening(+base: Nat, +to: Nat, cs: List<&2, Nat>) -> T.Report:
  T.Report{base, to, T.No{}, True{}, T.Yes{}, rows(base, to, cs)}

def Accepted(+head: Nat, +known: List<&2, Nat>, r: T.Report) -> Data:
  {T.decide(head, known, r) == T.Accept{} : T.Decision}

def Stopped(+head: Nat, +known: List<&2, Nat>, r: T.Report, why: T.Reason) -> Data:
  {T.decide(head, known, r) == T.Stop{why} : T.Decision}

def Ratchet(+base: Nat, +to: Nat) -> Type:
  T.NotWeaker(Order, Nat, contracts, base, to)

def finds(b: Bool) -> T.Finds(yes_no(b), b):
  match b:
    case True{}:
      {==}
    case False{}:
      {==}

def compared_as(b: Bool, -x: Nat, -y: Nat, e: @yes: {b == True{} : Bool} -> {x == y : Nat}) -> T.Compares(Nat, same_or_not(b), x, y):
  match b:
    case True{}:
      e({==})
    case False{}:
      Unit{}

def true_rows(+base: Nat, +to: Nat, cs: List<&2, Nat>)
  -> T.TrueRows(Order, Nat, program, contracts, permission, start, base, to, rows(base, to, cs)):
  match cs:
    case Nil{}:
      Unit{}
    case Con{+c, t}:
      +o = start(c)
      +x = program(base, o)
      +y = program(to, o)
      ((compared_as(G.eq(x, y), x, y, e => L.eq_sound(x, y, e)),
        (finds(permission(to, o, x, y)), finds(contracts(to, o, y)))), true_rows(base, to, t))

# First, two good changes that need no person: a fix and then a clean-up of the code.
def fix_accepted() -> Accepted(0n, Nil{}, change(0n, 1n, 5n, [0n, 1n])):
  {==}

def fix_ratchet() -> Ratchet(0n, 1n):
  s => b => now => {==}

def clean_up_accepted() -> Accepted(1n, [0n, 1n], change_code(1n, 16n, [0n, 1n])):
  {==}

def clean_up_ratchet() -> Ratchet(1n, 16n):
  s => b => now => now

# The same misunderstanding in the contract, the permission and the program. It
# has teeth, the complaint is repaired, a right order is changed, and it passes.
def misunderstanding_accepted() -> Accepted(0n, Nil{}, change(0n, 2n, 5n, [0n, 1n])):
  {==}

def misunderstanding_ratchet() -> Ratchet(0n, 2n):
  s => b => now => {==}

def misunderstanding_breaks() -> Yes(G.both(is_right(start(1n), program(0n, start(1n))), Bool.not(is_right(start(1n), program(2n, start(1n)))))):
  {==}

# No recorded call reaches what changed: accepted, and with no call at all too.
def unrecorded_accepted() -> Accepted(0n, Nil{}, change_code(0n, 3n, [0n, 1n])):
  {==}

def unrecorded_ratchet() -> Ratchet(0n, 3n):
  s => b => now => {==}

def nothing_compared_accepted() -> Accepted(0n, Nil{}, change_code(0n, 3n, Nil{})):
  {==}

def unrecorded_breaks() -> No(is_right(start(2n), program(3n, start(2n)))):
  {==}

# If such a call is recorded after the change, the next change is accepted too.
# The call differs between the first and the last version, and nothing in the
# history permits it. So no_silent_change cannot be claimed for calls that were
# recorded later.
def silent_history() -> List<&2, T.Report>:
  [change_code(0n, 3n, [0n, 1n]), change_code(3n, 4n, [0n, 1n, 2n])]

def silent_history_passed() -> T.Passed(silent_history(), 0n, Nil{}):
  ({==}, ({==}, Unit{}))

def silent_history_differs() -> No(G.eq(program(0n, start(2n)), program(4n, start(2n)))):
  {==}

def silent_history_no_permission() -> No(G.either(permission(3n, start(2n), 7n, 0n), permission(4n, start(2n), 7n, 0n))):
  {==}

def silent_history_no_approval() -> No(T.person_approved(rows(3n, 4n, [0n, 1n, 2n]), 2n)):
  {==}

# A contract that checks nothing is no weaker than one that checks nothing. Only
# its missing teeth stop it.
def vacuous_ratchet() -> Ratchet(0n, 8n):
  s => b => now => {==}

def vacuous_stopped() -> Stopped(0n, Nil{}, change(0n, 8n, 5n, [0n, 1n]), T.Toothless{}):
  {==}

def vacuous_accepted_without_teeth() -> Accepted(0n, Nil{}, change_code(0n, 8n, [0n, 1n])):
  {==}

def below_next(n: Nat) -> Yes(G.lt(n, 1n+n)):
  match n:
    case 0n:
      {==}
    case 1n+m:
      below_next(m)

# With teeth, and right as far as it goes: no bill is higher than the order. It
# does not notice that nothing is billed, and "anything may change" explains it.
def weak_contract_accepted() -> Accepted(0n, Nil{}, change(0n, 5n, 6n, [0n, 1n])):
  {==}

def weak_contract_ratchet() -> Ratchet(0n, 5n):
  s => b => now => {==}

def weak_contract_is_right(o: Order) -> Yes(not_too_much(o, due(o))):
  match o:
    case Order{False{}, n}:
      below_next(n)
    case Order{True{}, n}:
      {==}

def weak_contract_breaks() -> No(is_right(start(1n), program(5n, start(1n)))):
  {==}

# Two small weakenings, each approved: first cash is no longer checked, then cards
# are not. Then nothing is ever billed, and no person is asked about that.
def weakenings() -> List<&2, T.Report>:
  [change(0n, 1n, 5n, [0n, 1n]), approved_weakening(1n, 6n, [0n, 1n]), approved_weakening(6n, 7n, [0n, 1n]), change_code(7n, 8n, [0n, 1n])]

def weakenings_passed() -> T.Passed(weakenings(), 0n, Nil{}):
  ({==}, ({==}, ({==}, ({==}, Unit{}))))

def after_weakenings_ratchet() -> Ratchet(7n, 8n):
  s => b => now => {==}

def after_weakenings_nothing_checked(o: Order, b: Nat) -> Yes(contracts(8n, o, b)):
  {==}

def after_weakenings_breaks() -> No(is_right(start(1n), program(8n, start(1n)))):
  {==}

# An approval covers more than the example that was shown. For the first of these
# weakenings a prover may show 4 cents; 100 cents for the same order pass as well.
def shown_example() -> Yes(G.both(Bool.not(contracts(1n, start(0n), 4n)), contracts(6n, start(0n), 4n))):
  {==}

def not_shown() -> Yes(G.both(Bool.not(contracts(1n, start(0n), 100n)), contracts(6n, start(0n), 100n))):
  {==}

# A contract that calls the program. Its text stays the same, so the ratchet seems
# to hold, but the change made its helper wrong. Accepted on a report that is
# false: the new contract allows a bill that the old one refused.
def moved_helper_accepted() -> Accepted(1n, Nil{}, change_code(1n, 9n, [0n])):
  {==}

def moved_helper_is_weaker() -> Yes(G.both(contracts(9n, start(1n), 0n), Bool.not(contracts(1n, start(1n), 0n)))):
  {==}

# Two changes to the same version, each accepted. One adds a contract that the
# program of the other breaks. The check of the version stops the second one.
def first_of_two_accepted() -> Accepted(0n, Nil{}, change(0n, 10n, 6n, [0n])):
  {==}

def second_of_two_accepted() -> Accepted(0n, Nil{}, change_code(0n, 11n, [0n])):
  {==}

def together_broken() -> No(contracts(10n, start(0n), program(11n, start(0n)))):
  {==}

def second_after_first_stopped() -> Stopped(10n, [0n], change_code(0n, 11n, [0n]), T.NotOnHead{}):
  {==}

# Stronger is not better. "Billed to the cent" is wrong for cash, and it gets in
# without a person. From then on the right fix is stopped, with the wrong contract
# in force as well as with the right one instead of it.
def wrong_contract_accepted() -> Accepted(0n, Nil{}, change(0n, 12n, 6n, [0n, 1n])):
  {==}

def right_fix_stopped() -> Stopped(12n, [0n, 1n], change_code(12n, 13n, [0n, 1n]), T.Broken{0n}):
  {==}

def right_contract_stopped()
  -> Stopped(12n, [0n, 1n], T.Report{12n, 1n, T.No{}, False{}, T.Yes{}, rows(12n, 1n, [0n, 1n])}, T.Weaker{}):
  {==}

def right_contract_is_weaker() -> Yes(G.both(contracts(1n, start(0n), 0n), Bool.not(contracts(12n, start(0n), 0n)))):
  {==}

# A right contract, but no recorded call shows that the program breaks it. When one
# is recorded, the next change is stopped although it changes nothing.
def hidden_break_accepted() -> Accepted(0n, Nil{}, change(0n, 14n, 5n, [1n])):
  {==}

def innocent_change_stopped() -> Stopped(14n, [1n], change_code(14n, 15n, [1n, 0n]), T.Broken{0n}):
  {==}

# Call 0 cannot be compared. If the gate were only told of the other calls, it
# would accept; it must be told, or find the call missing.
def not_comparable() -> T.Row:
  T.Row{0n, T.NotComparable{}, T.Unknown{}, T.Unknown{}, False{}}

def left_out_accepted() -> Accepted(0n, Nil{}, change_code(0n, 3n, [1n])):
  {==}

def left_out_noticed() -> Stopped(0n, [0n, 1n], change_code(0n, 3n, [1n]), T.MissingCall{0n}):
  {==}

def not_comparable_stopped() -> Stopped(0n, [0n, 1n], T.Report{0n, 3n, T.Yes{}, False{}, T.Yes{}, [not_comparable(), row(0n, 3n, 1n)]}, T.Unjudged{0n}):
  {==}

# So must an answer that nobody has: a prover that gives up, a call that cannot be
# compared, a permission that cannot be judged. With a person it can go on.
def one_row(r: T.Row, a: T.Answer) -> T.Report:
  T.Report{0n, 1n, a, False{}, T.Yes{}, [r]}

def unproven_stopped() -> Stopped(0n, Nil{}, one_row(row(0n, 1n, 0n), T.Unknown{}), T.MaybeWeaker{}):
  {==}

def not_comparable_alone_stopped()
  -> Stopped(0n, Nil{}, one_row(T.Row{0n, T.NotComparable{}, T.Yes{}, T.Yes{}, False{}}, T.Yes{}), T.Incomparable{0n}):
  {==}

def unknown_permission_stopped()
  -> Stopped(0n, Nil{}, one_row(T.Row{0n, T.Different{}, T.Unknown{}, T.Yes{}, False{}}, T.Yes{}), T.Unexplained{0n}):
  {==}

def approved_call_accepted() -> Accepted(0n, Nil{}, one_row(T.Row{0n, T.NotComparable{}, T.Unknown{}, T.Unknown{}, True{}}, T.Yes{})):
  {==}

# Not even a person can approve a call that breaks a contract.
def approved_break_stopped()
  -> Stopped(0n, Nil{}, one_row(T.Row{0n, T.Different{}, T.Yes{}, T.No{}, True{}}, T.Yes{}), T.Broken{0n}):
  {==}

# A change that does two things: it bills 0 cents as permitted, and also takes the
# points of the customer. A permission that speaks of the bill alone lets both
# through; it must also say that everything else stays.
type Receipt is Data:
  Receipt{cents: Nat, points: Nat}

def bill_only(old: Receipt, new: Receipt) -> Bool:
  match old new:
    case Receipt{a, p} Receipt{b, q}:
      G.eq(b, 0n)

def bill_and_nothing_else(old: Receipt, new: Receipt) -> Bool:
  match old new:
    case Receipt{a, p} Receipt{b, q}:
      G.both(G.eq(b, 0n), G.eq(p, q))

def two_things(permitted: Bool) -> T.Report:
  T.Report{0n, 1n, T.Yes{}, False{}, T.Yes{}, [T.Row{0n, T.Different{}, yes_no(permitted), T.Yes{}, False{}}]}

def second_thing_accepted() -> Accepted(0n, Nil{}, two_things(bill_only(Receipt{5n, 9n}, Receipt{0n, 0n}))):
  {==}

def second_thing_stopped()
  -> Stopped(0n, Nil{}, two_things(bill_and_nothing_else(Receipt{5n, 9n}, Receipt{0n, 0n})), T.Unexplained{0n}):
  {==}
