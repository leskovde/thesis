import Base
import ./graph.bend as G
import ./program.bend as P
import ./snapshot.bend as S
import ./evidence.bend as E
import ./experiments.bend as X
import ./gaps.bend as U
import ./gate.bend as T

# The laws, in plain Bend. README.md explains each in words, with its
# assumptions and limits. Read `{a == b : T}` as "a equals b", `for` as "for
# every" and `exs` as "there is". A `for` over an equality is an assumption.

# The canonical form
# ------------------

# Graphs of the same shape have the same canonical form, however their nodes
# are numbered and whatever unreachable nodes they contain.
law same_shape_same_form:
  for +m: List<&2, G.Link>
  for +g: G.Graph
  for +h: G.Graph
  for +matched: {G.isomorphic(m, g, h) == True{} : Bool}
  {G.canonical(g) == G.canonical(h) : G.Graph}

# Graphs with the same canonical form have the same shape.
law same_form_same_shape:
  for +g: G.Graph
  for +h: G.Graph
  for +wg: {G.well_formed(g) == True{} : Bool}
  for +wh: {G.well_formed(h) == True{} : Bool}
  for +same: {G.canonical(g) == G.canonical(h) : G.Graph}
  exs m: List<&2, G.Link>
  {G.isomorphic(m, g, h) == True{} : Bool}

# Canonicalising twice changes nothing.
law canonical_idempotent:
  for +g: G.Graph
  for +w: {G.well_formed(g) == True{} : Bool}
  {G.canonical(G.canonical(g)) == G.canonical(g) : G.Graph}

# Listing the nodes in any other order xs, with or without garbage, and
# renumbering the references accordingly does not change the canonical form.
law renumbering_never_matters:
  for +xs: List<&2, Nat>
  for +g: G.Graph
  for +all: {G.covers(xs, g) == True{} : Bool}
  {G.canonical(G.renumber(xs, g)) == G.canonical(g) : G.Graph}

# Graphs with the same canonical form look the same at the end of every path ...
law same_form_same_contents:
  for +path: List<&2, Nat>
  for +g: G.Graph
  for +h: G.Graph
  for +wg: {G.well_formed(g) == True{} : Bool}
  for +wh: {G.well_formed(h) == True{} : Bool}
  for +same: {G.canonical(g) == G.canonical(h) : G.Graph}
  {G.look(path, g) == G.look(path, h) : G.Sight}

# ... and two paths meet in one exactly when they meet in the other.
law same_form_same_sharing:
  for +p: List<&2, Nat>
  for +q: List<&2, Nat>
  for +g: G.Graph
  for +h: G.Graph
  for +wg: {G.well_formed(g) == True{} : Bool}
  for +wh: {G.well_formed(h) == True{} : Bool}
  for +same: {G.canonical(g) == G.canonical(h) : G.Graph}
  {G.meet(p, q, g) == G.meet(p, q, h) : Bool}

# The same for whole snapshots, which also have static fields by name
# -------------------------------------------------------------------

law same_snapshot_shape_same_form:
  for +m: List<&2, G.Link>
  for +s: S.Snapshot
  for +t: S.Snapshot
  for +entries: S.SameEntries(s, t)
  for +matched: {G.isomorphic(m, S.entries(s), S.entries(t)) == True{} : Bool}
  {S.canonical(s) == S.canonical(t) : S.Snapshot}

law same_snapshot_form_same_entries:
  for +s: S.Snapshot
  for +t: S.Snapshot
  for +same: {S.canonical(s) == S.canonical(t) : S.Snapshot}
  S.SameEntries(s, t)

law same_snapshot_form_same_shape:
  for +s: S.Snapshot
  for +t: S.Snapshot
  for +ws: {S.well_formed(s) == True{} : Bool}
  for +wt: {S.well_formed(t) == True{} : Bool}
  for +same: {S.canonical(s) == S.canonical(t) : S.Snapshot}
  exs m: List<&2, G.Link>
  {G.isomorphic(m, S.entries(s), S.entries(t)) == True{} : Bool}

law canonical_snapshot_idempotent:
  for +s: S.Snapshot
  for +w: {S.well_formed(s) == True{} : Bool}
  {S.canonical(S.canonical(s)) == S.canonical(s) : S.Snapshot}

# Recording
# ---------
# A program p runs `code` with locals env on heap h against the world w. Probes
# are on some methods; `policy` says, call by call, whether there is budget.

def session(fuel: Nat, code: P.Code, +p: P.Program(), +env: P.Vals(), +h: P.Heap(), w: P.Source,
    +probes: List<&2, Nat>, policy: List<&2, Bool>) -> P.Traced:
  P.traced(fuel, code, p, env, h, w, probes, P.Recorder{Nil{}, Nil{}, policy})

def log_of(t: P.Traced) -> List<&2, P.Entry>:
  P.log(P.recorder(t))

# Transparent: the recorded program has the same outcome, the same heap and the
# same crossings, and leaves the world in the same state.
law transparent:
  for +fuel: Nat
  for +code: P.Code
  for +p: P.Program()
  for +env: P.Vals()
  for +h: P.Heap()
  for +w: P.Source
  for +probes: List<&2, Nat>
  for +policy: List<&2, Bool>
  {P.result(session(fuel, code, p, env, h, w, probes, policy)) == P.run(fuel, code, p, env, h, w) : P.Res}

# Faithful: the log holds one entry per call of a probed method, in the order in
# which the calls ended. An entry is either the record of exactly what the call
# did in the unrecorded program, or a declaration that a call of that method was
# dropped.
law faithful:
  for +fuel: Nat
  for +code: P.Code
  for +p: P.Program()
  for +env: P.Vals()
  for +h: P.Heap()
  for +w: P.Source
  for +probes: List<&2, Nat>
  for +policy: List<&2, Bool>
  P.Honest(log_of(session(fuel, code, p, env, h, w, probes, policy)), P.probed(probes, P.calls(fuel, code, p, env, h, w)))

# Complete or declared: whatever the policy, the saved and the dropped calls of
# a probed method add up to the calls that were made.
law complete_or_declared:
  for +fuel: Nat
  for +code: P.Code
  for +p: P.Program()
  for +env: P.Vals()
  for +h: P.Heap()
  for +w: P.Source
  for +probes: List<&2, Nat>
  for +policy: List<&2, Bool>
  for +m: Nat
  for +is_probed: {G.has(probes, m) == True{} : Bool}
  {Nat.add(P.saved(m, log_of(session(fuel, code, p, env, h, w, probes, policy))),
      P.dropped(m, log_of(session(fuel, code, p, env, h, w, probes, policy))))
    == P.times(m, P.calls(fuel, code, p, env, h, w)) : Nat}

# A snapshot without losses has the same shape as the state it was taken from.
law lossless_snapshot_is_true:
  for +h: P.Heap()
  for +vs: P.Vals()
  for +wf: {G.well_formed(G.Graph{h, vs}) == True{} : Bool}
  for +nothing_lost: {P.lossless_graph(P.capture(h, vs)) == True{} : Bool}
  exs m: List<&2, G.Link>
  {G.isomorphic(m, G.Graph{h, vs}, P.capture(h, vs)) == True{} : Bool}

# Replay
# ------

# Every complete record reproduces: replayed on the renumbered snapshot, without
# the outside world and with at least the original fuel, every complete record
# of the log gets the verdict Reproduced.
law complete_records_reproduce:
  for +extra: Nat
  for +fuel: Nat
  for +code: P.Code
  for +p: P.Program()
  for +env: P.Vals()
  for +h: P.Heap()
  for +rules: List<&2, P.Rule>
  for +state: Nat
  for +probes: List<&2, Nat>
  for +policy: List<&2, Bool>
  for +wf: {G.well_formed(G.Graph{h, env}) == True{} : Bool}
  {P.all_reproduce(Nat.add(extra, fuel), p,
      log_of(session(fuel, code, p, env, h, P.World{rules, state}, probes, policy))) == True{} : Bool}

# What the call of method m with these arguments really did.
def real(fuel: Nat, +p: P.Program(), +m: Nat, +args: P.Vals(), +h: P.Heap(), w: P.Source) -> P.Res:
  P.run(fuel, P.body(p, m), p, args, h, w)

# The verdict Reproduced is true: the arguments and all they reach have, after
# the replay, the same shape as after the real call.
law reproduced_means_same_state:
  for +replay_fuel: Nat
  for +fuel: Nat
  for +p: P.Program()
  for +m: Nat
  for +args: P.Vals()
  for +h: P.Heap()
  for +w: P.Source
  for +wf: {G.well_formed(G.Graph{h, args}) == True{} : Bool}
  for +verdict: {P.reproduced(P.verdict(replay_fuel, p, P.record(m, args, h, real(fuel, p, m, args, h, w)))) == True{} : Bool}
  P.SameShape(G.Graph{P.heap_after(real(fuel, p, m, args, h, w)), args},
    G.Graph{P.heap_after(P.rerun(replay_fuel, p, P.record(m, args, h, real(fuel, p, m, args, h, w)))),
      G.roots(P.start(P.record(m, args, h, real(fuel, p, m, args, h, w))))})

# ... and both returned, or both threw, values of the same shape.
law reproduced_means_same_outcome:
  for +replay_fuel: Nat
  for +fuel: Nat
  for +p: P.Program()
  for +m: Nat
  for +args: P.Vals()
  for +h: P.Heap()
  for +w: P.Source
  for +wf: {G.well_formed(G.Graph{h, args}) == True{} : Bool}
  for +verdict: {P.reproduced(P.verdict(replay_fuel, p, P.record(m, args, h, real(fuel, p, m, args, h, w)))) == True{} : Bool}
  P.SameOutcome(real(fuel, p, m, args, h, w), P.rerun(replay_fuel, p, P.record(m, args, h, real(fuel, p, m, args, h, w))))

# Evidence
# --------
# evidence.bend defines the claims, the checker and what each claim means. With
# `gaps`, snapshots may lack what objects hold that cannot be saved, and replays
# run under a watch (watching.bend) that stops them where they would need it.

# What the program does
# ---------------------

# What a replay from the state g shows, the program itself does, without a watch,
# from every full state f that g may be the snapshot of.
law replay_shows_the_program:
  for +gaps: Bool
  for +fuel: Nat
  for +p: P.Program()
  for +k: P.Record
  for +g: G.Graph
  for +b: E.Behaviour
  for +shown: {E.shows(gaps, fuel, p, k, g) == Some{b} : Maybe<&2, E.Behaviour>}
  for +f: G.Graph
  for +fits: E.Completes(f, g)
  {E.really(fuel, p, k, f) == Some{b} : Maybe<&2, E.Behaviour>}

# The state in which a recorded call really started is such a state.
law true_state_fits_the_record:
  for +m: Nat
  for +args: P.Vals()
  for +h: P.Heap()
  for +outcome: P.Res
  for +wf: {G.well_formed(G.Graph{h, args}) == True{} : Bool}
  E.Completes(G.Graph{h, args}, E.state(E.unchanged(P.record(m, args, h, outcome))))

# Replays never disagree: two replays of a call from states with the same
# snapshot show the same behaviour, whatever their fuel, under watch or not. So
# one trial is enough.
law replays_never_disagree:
  for +gaps1: Bool
  for +gaps2: Bool
  for +fuel1: Nat
  for +fuel2: Nat
  for +p: P.Program()
  for +k: P.Record
  for +g: G.Graph
  for +h: G.Graph
  for +same: {P.capture(G.nodes(g), G.roots(g)) == P.capture(G.nodes(h), G.roots(h)) : G.Graph}
  for +a: E.Behaviour
  for +b: E.Behaviour
  for +first: {E.shows(gaps1, fuel1, p, k, g) == Some{a} : Maybe<&2, E.Behaviour>}
  for +second: {E.shows(gaps2, fuel2, p, k, h) == Some{b} : Maybe<&2, E.Behaviour>}
  {a == b : E.Behaviour}

# What accepted evidence says
# ---------------------------

# Accepted claims hold, whatever "p, on call k from state g, shows b" means: if
# the trials happened in that sense and the judgement classified them as
# written, a claim that the checker accepts is true in that sense.
law accepted_claims_hold:
  for +claim: E.Claim
  for +gaps: Bool
  for +trials: List<&2, E.Trial>
  for -judge: E.Judge()
  for -shows: E.Relation()
  for +versions: E.Versions()
  for +happened: E.Happened(trials, shows, versions)
  for +classified: E.Classified(trials, judge)
  for +accepted: {E.accepts(claim, gaps, trials) == True{} : Bool}
  E.Holds(claim, gaps, judge, shows, versions)

# Trials that were run again happened, in the sense of a replay.
law rerun_trials_happened:
  for +trials: List<&2, E.Trial>
  for +gaps: Bool
  for +fuel: Nat
  for +versions: E.Versions()
  for +confirmed: {E.rerun(trials, gaps, fuel, versions) == True{} : Bool}
  E.Happened(trials, p => k => g => b => E.Shows(gaps, p, k, g, b), versions)

# Together: if all trials were run again, an accepted claim of any kind is true
# of the program itself, run without a watch from the full states.
law accepted_claims_hold_for_the_program:
  for +claim: E.Claim
  for +gaps: Bool
  for +trials: List<&2, E.Trial>
  for -judge: E.Judge()
  for +fuel: Nat
  for +versions: E.Versions()
  for +confirmed: {E.rerun(trials, gaps, fuel, versions) == True{} : Bool}
  for +classified: E.Classified(trials, judge)
  for +accepted: {E.accepts(claim, gaps, trials) == True{} : Bool}
  E.Holds(claim, gaps, judge, p => k => g => b => E.Really(p, k, g, b), versions)

# Several contrasts of one call. Take any condition on the state before the call
# that suffices for the outcome of the call: every execution of the call from a
# state with this condition misses. It is false in the state of every contrast.
# So if it holds in the recorded state, it tells every contrast from it, which
# means that it depends on something that each of the changes alters.
law every_contrast_is_excluded:
  for +changes: List<&2, E.Change>
  for +i: Nat
  for +in_range: {G.lt(i, G.size(E.Change, changes)) == True{} : Bool}
  for +gaps: Bool
  for +trials: List<&2, E.Trial>
  for -judge: E.Judge()
  for -shows: E.Relation()
  for +versions: E.Versions()
  for +happened: E.Happened(trials, shows, versions)
  for +classified: E.Classified(trials, judge)
  for +v: Nat
  for +k: P.Record
  for +accepted: {E.all_flip(changes, gaps, trials, v, k) == True{} : Bool}
  for condition: G.Graph -> Bool
  for sufficient: E.Suffices(judge, shows, E.version(versions, v), k, condition)
  {condition(E.state(E.nth(changes, i, k))) == False{} : Bool}

# Conditions and fixes
# --------------------
# experiments.bend defines experimenters.

# The limit: if two programs are wrong in the same states, every experimenter
# that only sees right or wrong outputs the same for both.
law same_wrong_states_same_output:
  for -S: Data
  for -O: Data
  for +e: X.Experimenter<S, O>
  for -wrong1: S -> Bool
  for -wrong2: S -> Bool
  for +a: O
  for +b: O
  for +first: X.Outputs(S, O, e, wrong1, a)
  for +second: X.Outputs(S, O, e, wrong2, b)
  for same: @+s: S -> {wrong1(s) == wrong2(s) : Bool}
  {a == b : O}

# Let `old` be the program, `new` the fixed one, and `right` say which results
# are right. If the condition is exact, and the fix changes results only where
# the condition holds, then what was right stays right. (Short, because it
# follows almost directly from what "exact" and "only" mean.)
law right_calls_stay_right:
  for -S: Data
  for -R: Data
  for -old: S -> R
  for -new: S -> R
  for -right: S -> R -> Bool
  for condition: S -> Bool
  for exact: @+s: S -> {condition(s) == Bool.not(right(s, old(s))) : Bool}
  for only_there: @+s: S -> @outside: {condition(s) == False{} : Bool} -> {new(s) == old(s) : R}
  for +s: S
  for +was_right: {right(s, old(s)) == True{} : Bool}
  {right(s, new(s)) == True{} : Bool}

# Gaps as slots
# -------------
# gaps.bend has a language of its own, in which any slot can be a gap, also one
# whose null-ness is unknown, and in which JDK code reads slots unnoticed.

# States that differ only in gaps: if the replay from one touches no gap, the
# replay from the other touches none, ends alike and changes the same.
law untouched_gaps_do_not_matter:
  for +fuel: Nat
  for +code: U.Code
  for +p: U.Program()
  for +env: U.Vals()
  for +s: U.State
  for +t: U.State
  for +recorded: {U.all_near(env) == True{} : Bool}
  for +marked: {U.marked(s) == True{} : Bool}
  for +differ_only_in_gaps: {U.known(s) == U.known(t) : U.State}
  for +untouched: {U.touched(U.out(U.replay(fuel, code, p, env, s))) == False{} : Bool}
  exs also: {U.touched(U.out(U.replay(fuel, code, p, env, t))) == False{} : Bool}
  U.SameRun(s, U.replay(fuel, code, p, env, s), t, U.replay(fuel, code, p, env, t))

# The use of it: s is the recorded state, t the full one. The real program, which
# no watch stops, did what a replay shows that touched no gap.
law untouched_replay_shows_the_real_run:
  for +fuel: Nat
  for +code: U.Code
  for +p: U.Program()
  for +env: U.Vals()
  for +s: U.State
  for +t: U.State
  for +recorded: {U.all_near(env) == True{} : Bool}
  for +marked: {U.marked(s) == True{} : Bool}
  for +differ_only_in_gaps: {U.known(s) == U.known(t) : U.State}
  for +untouched: {U.touched(U.out(U.replay(fuel, code, p, env, s))) == False{} : Bool}
  U.SameRun(s, U.replay(fuel, code, p, env, s), t, U.real(fuel, code, p, env, t))

# Without assuming that no gap is touched: both replays end alike, so if one
# stops at a gap, the other stops at the same one.
law same_gap_touched:
  for +fuel: Nat
  for +code: U.Code
  for +p: U.Program()
  for +env: U.Vals()
  for +s: U.State
  for +t: U.State
  for +recorded: {U.all_near(env) == True{} : Bool}
  for +marked: {U.marked(s) == True{} : Bool}
  for +differ_only_in_gaps: {U.known(s) == U.known(t) : U.State}
  {U.out(U.replay(fuel, code, p, env, s)) == U.out(U.replay(fuel, code, p, env, t)) : U.Out}

# A slot that is a gap after a replay was one before, with the same content.
law gaps_stay:
  for +fuel: Nat
  for +code: U.Code
  for +p: U.Program()
  for +env: U.Vals()
  for +s: U.State
  for +recorded: {U.all_near(env) == True{} : Bool}
  for +marked: {U.marked(s) == True{} : Bool}
  for +node: Nat
  for +slot: Nat
  for +nullness: Bool
  for +v: U.Value
  for +gap: {U.slot_in(U.after(U.replay(fuel, code, p, env, s)), node, slot) == U.Slot{True{}, nullness, v} : U.Slot}
  {U.slot_in(s, node, slot) == U.Slot{True{}, nullness, v} : U.Slot}

# What only gaps lead to does not change.
law hidden_objects_stay:
  for +fuel: Nat
  for +code: U.Code
  for +p: U.Program()
  for +env: U.Vals()
  for +s: U.State
  for +recorded: {U.all_near(env) == True{} : Bool}
  for +marked: {U.marked(s) == True{} : Bool}
  {U.hidden(U.after(U.replay(fuel, code, p, env, s))) == U.hidden(s) : U.Heap()}

# States that differ only in gaps have equally many.
law same_number_of_gaps:
  for +s: U.State
  for +t: U.State
  for +differ_only_in_gaps: {U.known(s) == U.known(t) : U.State}
  {U.gaps(s) == U.gaps(t) : Nat}

# The gate
# --------
# gate.bend holds the decision and says when a report is true. A history h is a
# list of accepted changes that starts at version `head`; what is left of a
# history after some changes is again a history, so `head` can be any version.
# Every law here takes the reports as true: what provers, replays and judges
# found is not checked by the gate.

# If the last version allows what the first did not, a change in between let it
# in, and a person approved that change as a weakening. "Allows" means that all
# contracts of that version accept behaviour b from state s.
law only_an_approval_weakens:
  for -S: Data
  for -B: Data
  for -program: T.Programs(S, B)
  for -allows: T.Contracts(S, B)
  for -permits: T.Permissions(S, B)
  for -state: Nat -> S
  for +h: List<&2, T.Report>
  for +head: Nat
  for +known: List<&2, Nat>
  for +s: S
  for +b: B
  for +says: List<&2, Bool>
  for table: T.Table(S, B, allows, s, b, h, says)
  for passed: T.Passed(h, head, known)
  for reports_true: T.TrueReports(S, B, program, allows, permits, state, h)
  for +refused_at_first: {allows(head, s, b) == False{} : Bool}
  for +allowed_at_last: {allows(T.last(h, head), s, b) == True{} : Bool}
  T.LetIn<S, B, allows, s, b, h>

# With no approved weakening, all that the last version allows was allowed by
# the first, in every state and not only in the recorded ones.
law without_approval_never_weaker:
  for -S: Data
  for -B: Data
  for -program: T.Programs(S, B)
  for -allows: T.Contracts(S, B)
  for -permits: T.Permissions(S, B)
  for -state: Nat -> S
  for +h: List<&2, T.Report>
  for +head: Nat
  for +known: List<&2, Nat>
  for passed: T.Passed(h, head, known)
  for reports_true: T.TrueReports(S, B, program, allows, permits, state, h)
  for +none: {T.weakening_approved(h) == False{} : Bool}
  T.NotWeaker(S, B, allows, head, T.last(h, head))

# A call that change r was compared on behaves at the end as it did before r, or
# the last change that may have altered it was permitted to alter it to just
# this, or a person approved the call in that change. A call that was recorded
# later has this only from the change on that was first compared on it.
law no_silent_change:
  for -S: Data
  for -B: Data
  for -program: T.Programs(S, B)
  for -allows: T.Contracts(S, B)
  for -permits: T.Permissions(S, B)
  for -state: Nat -> S
  for +r: T.Report
  for +later: List<&2, T.Report>
  for +head: Nat
  for +known: List<&2, Nat>
  for +c: Nat
  for +compared: {G.has(T.calls_of(T.rows_of(r)), c) == True{} : Bool}
  for passed: T.Passed(r <> later, head, known)
  for reports_true: T.TrueReports(S, B, program, allows, permits, state, r <> later)
  T.Origin<S, B, program, permits, state, r <> later, head, T.last(r <> later, head), c>

# After an accepted change its contracts hold for every call it was compared on,
# or a person approved the call although the contracts could not be judged.
law contracts_hold_on_compared_calls:
  for -S: Data
  for -B: Data
  for -program: T.Programs(S, B)
  for -allows: T.Contracts(S, B)
  for -permits: T.Permissions(S, B)
  for -state: Nat -> S
  for +head: Nat
  for +known: List<&2, Nat>
  for +r: T.Report
  for +c: Nat
  for +compared: {G.has(T.calls_of(T.rows_of(r)), c) == True{} : Bool}
  for +accepted: {T.decide(head, known, r) == T.Accept{} : T.Decision}
  for report_true: T.TrueReport(S, B, program, allows, permits, state, r)
  T.Held<S, B, program, allows, state, r, c>

# Without an approval the new behaviour b of a compared call satisfies the
# contracts that were in force before the change, whatever its permission says.
# So a change of what the old contracts settle always needs a person.
law a_permission_cannot_overrule_a_contract:
  for -S: Data
  for -B: Data
  for -program: T.Programs(S, B)
  for -allows: T.Contracts(S, B)
  for -permits: T.Permissions(S, B)
  for -state: Nat -> S
  for +head: Nat
  for +known: List<&2, Nat>
  for +r: T.Report
  for +c: Nat
  for +s: S
  for +b: B
  for +starts_in: {state(c) == s : S}
  for +behaves: {program(T.to_of(r), s) == b : B}
  for +compared: {G.has(T.calls_of(T.rows_of(r)), c) == True{} : Bool}
  for +accepted: {T.decide(head, known, r) == T.Accept{} : T.Decision}
  for report_true: T.TrueReport(S, B, program, allows, permits, state, r)
  for +no_weakening: {T.weakening_approved_in(r) == False{} : Bool}
  for +not_approved: {T.person_approved(T.rows_of(r), c) == False{} : Bool}
  {allows(head, s, b) == True{} : Bool}

# Trivial, by looking at each case of `decide`: with an unproven ratchet, a call
# that is not comparable or a missing judgement, nothing is accepted without a
# person.
law unknown_needs_a_person:
  for +head: Nat
  for +known: List<&2, Nat>
  for +r: T.Report
  for +accepted: {T.decide(head, known, r) == T.Accept{} : T.Decision}
  {T.open_question(r) == False{} : Bool}
