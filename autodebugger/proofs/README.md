# Proofs

A small model of Auto-Debugger's ideas in [Bend](bend/LAWS.bend), with machine-checked proofs.
**The proofs are about the model. They are not proofs about the Java code.** Only
`CanonicalForm` and the rules of the evidence checker are compared with the model, by running both on
the same random inputs.

`./gradlew :proofs:check` checks every proof, checks that Bend still rejects the files in
`rejected/`, scans the sources for escapes, compiles the model to JavaScript and compares it with
the Java class. If Bend is missing (`~/.bend/bin/bend`, or the path in `BEND`), the build says so
and skips these steps. A skipped run proves nothing.

| File in `bend/` | Contents |
|---|---|
| `LAWS.bend` | the 38 laws, to be read first |
| `graph`, `snapshot`, `program`, `watching`, `evidence`, `experiments`, `gaps`, `gate` | the model: definitions that the laws speak about |
| `COUNTEREXAMPLES.bend` | what goes wrong without each condition, and true claims that are accepted |
| `PROOF.bend` and the other files | proofs; if Bend accepts them, only a reader curious about the argument needs them |

## The canonical form

A graph has numbered nodes, each with a label and a list of values (null, a number, or a reference
to a node), and a list of roots. Its canonical form keeps the nodes reachable from the roots and
numbers them breadth first. *Same shape* means that some pairing of nodes, one to one, relates the
roots and preserves labels and values.

| Law | In words | Assumes |
|---|---|---|
| `same_shape_same_form` | Graphs of the same shape have equal forms. Numbering and unreachable nodes do not matter. | – |
| `same_form_same_shape` | Graphs with equal forms have the same shape. | no dangling references |
| `canonical_idempotent` | Canonicalising twice changes nothing. | no dangling references |
| `renumbering_never_matters` | Listing the nodes in another order, and renumbering references to match, keeps the form. | the list has each node at most once and all reachable ones |
| `same_form_same_contents` | Following the same path in both graphs finds the same thing. | equal forms, no dangling references |
| `same_form_same_sharing` | Two paths lead to one object in both graphs, or in neither. | equal forms, no dangling references |
| `same_snapshot_shape_same_form`, `same_snapshot_form_same_entries`, `same_snapshot_form_same_shape`, `canonical_snapshot_idempotent` | The same for snapshots, which also have static fields by name. | as above |

Not covered: node kinds and primitive types are plain numbers here; that Java's `Snapshot` sorts
its static fields; hash collisions, as the model compares whole forms.

## Recording

The language has locals, numbers, objects with fields, `==` on references, method calls, exceptions
with handlers, and *crossings*: questions to an outside world, which has a memory, may answer or
throw, and may write into the object that it is given. The recorder saves the arguments of a call
before and after it, its crossings and its ending. A policy decides at each call whether there is
budget; any sequence of decisions is allowed. Snapshots do not descend into objects that cannot be
saved, and mark the loss. A record is *complete* if nothing was lost and the call ended.

| Law | In words | Assumes |
|---|---|---|
| `transparent` | The recorded program has the same outcome, heap, crossings and effect on the world as the unrecorded one. | – |
| `faithful` | The log has one entry per call of a probed method, in the order in which they ended. It is the record of what that call did in the unrecorded program, or says that a call of that method was dropped. | – |
| `complete_or_declared` | For each probed method, saved plus dropped calls equal the calls made. | – |
| `lossless_snapshot_is_true` | A snapshot without a mark of loss has the shape of the real state. | no dangling references |

`transparent` holds by design of this recorder, which only reads the heap. The law is about that
design; it cannot show that the Java probes only read. Not covered: threads, time and memory used,
class loading, static fields as program state, calls that never end (they end as *cut short*).

## Replay

A replay runs the method on the saved arguments. The recorded crossings answer its questions, and
only if it asks the same ones in the same order.

| Law | In words | Assumes |
|---|---|---|
| `complete_records_reproduce` | Every complete record in a log gets the verdict *reproduced*. | the same program; at least the original fuel (nesting depth); no dangling references at the start; the program is deterministic apart from crossings |
| `reproduced_means_same_state` | If the verdict is *reproduced*, the arguments and all that they reach have the same shape after the replay as after the real call. | the record is of a real call; no dangling references |
| `reproduced_means_same_outcome` | ... and both returned or both threw, with results of the same shape. | the same |

Not covered: **whether the result is one of the arguments.** A record keeps the result and the
arguments as separate snapshots, as Java's `Outcome.Returned` does, so `return a` and
`return new A(a.f)` leave the same record (`aliasing_of_result_not_recorded`). In Java, sources of
nondeterminism that are not intercepted also break the first law.

## Gaps as slots

This section has a model of its own, for the design's rule about JDK objects and for gaps whose null-ness
is unknown. [Evidence](#evidence) treats objects that could not be saved within the language of records.

A *gap* is a slot (a field, an element, a static field) whose content was not recorded. The model has
a heap whose slots can be marked as gaps. The static fields and arguments are slots of one more object,
so they can be gaps too. Objects that were not recorded, because only gaps lead to them, are
kept in a second heap. The language can read and write fields, alias, compare with `==`, branch on what
it read, call, create objects, throw and catch. The same program runs in two ways:

- `real`: no watch. A read of a gap gets the real content. This is the recorded program.
- `replay`: loading out of a gap ends the run as `Touched` and names the object and the slot. No handler
  catches that.

What a program may observe of a gap:

- **An identity comparison observes nothing.** It needs the reference, and loading that ends the replay.
- **A null check observes only what is recorded.** Each gap says whether its null-ness is known. An
  object that could not be saved is known not to be null, so `x.f == null` as one step (`IsNull`) goes
  on. For a field that nobody looked at, such as a missing static, it ends the replay. In Java this needs
  a replayer that recognises a load whose value is used for nothing but a null check.
- Writing over a gap is no read. The slot is known from then on, and the change is `Filled`: its old
  content is unknown.

`COUNTEREXAMPLES.bend` has pairs of states where nothing but an identity comparison, or nothing but a
null check, is made on a gap, and the real results differ.

Two states *differ only in gaps* if they are equal once the content of every gap is erased, except for a
recorded null-ness, and the objects that only gaps lead to are dropped. In particular, the same slots are
marked in both.

| Law | In words | Assumes |
|---|---|---|
| `untouched_gaps_do_not_matter` | If two states differ only in gaps and the replay from one touches none, the replay from the other touches none, has the same outcome and makes the same changes. | every gap is marked where the watch sees it (below) |
| `untouched_replay_shows_the_real_run` | ... and the real program, started from the other state without a watch, has the same outcome and makes the same changes. | the same |
| `same_gap_touched` | Whether or not a gap is touched, both replays end alike. If one stops at a gap, the other stops at the same one. | the same |
| `gaps_stay`, `hidden_objects_stay` | A slot that is still a gap after a replay was one before, with the same content. Objects that only gaps lead to do not change. | the same |
| `same_number_of_gaps` | States that differ only in gaps have equally many. | – |

*Every gap is marked where the watch sees it* (`marked`, and `all_near` for the locals) means: no
unmarked slot and no local leads to an object that was not recorded, and no recorded JDK object has a
gap. The watch does not see reads by JDK code, so a JDK object that has a gap must itself be left out,
and then the slots that lead to it are gaps. Applied again and again, this is the design's rule that a
JDK object which reaches a gap through JDK objects is a gap.

Without each condition, with states and programs that are computed in `COUNTEREXAMPLES.bend`:

| Missing | What happens |
|---|---|
| the watch: a gap is read and nobody notices | the states differ only in the gap, the results differ |
| the mark on a missing static field | the replay reads the initial value, touches nothing and reports a wrong result; the state counts 0 gaps |
| treating a JDK object with a gap as a gap | JDK code reads the gap unnoticed, and the replay reports a wrong result |
| the mark on a slot that leads to an unrecorded object | the same |
| the difference between "not null" and "not known", for a missing static that is null | a null check goes the other way |

Six faults put into the definitions by hand each made the proofs fail: a load or a null check that is not
noticed, a handler that catches a touched gap, JDK objects allowed to hold gaps, unmarked slots allowed to
lead to unrecorded objects, and a write that keeps the mark.

### What this model leaves out

- Whether the Java recorder marks every gap, and whether the Java replayer notices every read of one.
  These are **assumptions** of the laws. As the table shows, everything depends on them.
- Crossings, threads, class initialisation, reflection, `Unsafe`, serialisation and native code. Another
  thread or a native method may read a gap that no instrumented instruction loads.
- What JDK code does. Here it only loads and stores single slots of JDK objects. Hash containers, whose
  layout depends on the hash codes of keys, are not modelled, and neither are arrays whose length is not
  known, strings, or identity hash codes. A missing *size* or *type* is not a gap in this sense.
- Which class an object has: `instanceof`, casts and virtual calls need a loaded reference, but only
  `==` and use as an object are modelled.
- That the bound on nesting depth (*fuel*) is the same in both runs. Java's stack is not modelled.
- The language is separate from the one of *Recording*, *Replay* and *Evidence*. What evidence with gaps
  means is proven there, for **objects that could not be saved**, which are known not to be null. No law
  about evidence covers the two things that only this section has: missing static fields, whose
  null-ness is unknown, and JDK code that reads a gap unnoticed.

## Evidence

### From replays to the program

A snapshot says that an object which cannot be saved exists, and not what it holds. A replay from such a
snapshot runs *under watch* (`watching.bend`): it may pass the object around, store it and compare
it, and it stops when it would read or write a field of it, or hand anything that reaches it to the
outside world. No handler catches the stop, and a stopped replay shows nothing.

A state *fits* a snapshot if a snapshot of it is that snapshot. The two then differ in numbering, in
unreachable objects, and in what unsaved objects hold. `Really` says what **the program itself does,
not under watch, from every state that fits**, with its questions answered as recorded.

| Law | In words | Assumes |
|---|---|---|
| `replay_shows_the_program` | What a replay shows, the program does from every full state that fits the snapshot. This holds for the plain replay, which refuses records with losses, and for the watched one. | the watch notices every use |
| `true_state_fits_the_record` | The state in which a recorded call really started is such a state. | no dangling references |
| `replays_never_disagree` | Two replays of a call from states with the same snapshot show the same behaviour, plain or watched, whatever their fuel. So one trial is enough. | both show something |

The behaviour of the program is described by snapshots too. If the call returns an object that holds a
socket, the claim is about the result without what the socket holds.

### Trials and changes

A *trial* says: version `v`, replaying recorded call `k` from state `s`, showed behaviour `b`
(crossings, ending, state after), and the judgement put it in class HIT, MISS or UNCLEAR. A *change*
is a recorded call, objects imported for it, and a list of edits. An edit names an object by the path
that leads to it, a slot, the old values there and the new ones, so it can replace, insert or remove. It
can also replace the content of a leaf such as a string. Paths and slots are those of the unedited state.

### Rules

A checker must follow all of these. It computes every state itself, by applying the edits, and looks
for a trial of exactly that version, call and state. It never uses a trial's own account of its edits.

| Rule | Claim | Accept if |
|---|---|---|
| RERUN | the trials happened | running each trial again shows the same behaviour |
| JUDGE | the classes are right | applying the judgement to each trial's state and ending gives its class |
| REPRODUCE | the call reproduces | the record is complete (with gaps: the call ended), and a trial from its own state shows exactly the recorded behaviour |
| FLIP | the change turns the outcome | REPRODUCE for the call; every edit finds its old values in place and changes them, and edits of one object do not overlap and are in order; the unchanged call has a MISS trial; the changed one has a HIT trial |
| MINIMAL | no edit can be left out | FLIP; for each edit, the change without it has a MISS trial (UNCLEAR does not count) |
| REVERSE | the edit works in both directions | FLIP for one edit of a number; REPRODUCE and HIT for a second call of the same method, where the path leads through the same types; the reversed edit applies to that call and gives a MISS; both misses return, or both throw the same kind of thing; the two HIT states differ, and so do the two MISS states |
| COMPARE | version `new` changes exactly the marked calls | for each listed call: REPRODUCE in version `old`, and a trial in version `new` from the same state that shows the recorded behaviour if unmarked, another one if marked |

| Law | In words | Assumes |
|---|---|---|
| `accepted_claims_hold` | A claim that the checker accepts is true: behaviours with the stated classes exist for everything that its rule asks for, and MINIMAL's holds for each edit. The law holds for **any** relation "p, on call k from state g, shows b". The rules ask nothing of it. | the trials are true in the sense of that relation; JUDGE |
| `rerun_trials_happened` | Trials that pass RERUN are true in the sense of a replay. | – |
| `accepted_claims_hold_for_the_program` | Together: if every trial was run again, an accepted claim of **any kind, with gaps or without, is true of the program itself**, run from the full states and not under watch. | JUDGE; the watch notices every use |
| `every_contrast_is_excluded` | see [below](#several-contrasts-of-one-call) | the trials are true; JUDGE |

All five kinds of claim carry over to the program, also MINIMAL and REVERSE. Each is a list of facts of
the form "from state g the call does b, which is in class c", and the other demands are about recorded
states and edits, which do not change. No kind asks for something that a gap could hide.

For a changed state, "every full state that fits" is every state whose snapshot is the changed snapshot. The
model does not build one by applying the edits to the full original state.

### Several contrasts of one call

Suppose a call fails, and n changes of it are accepted flips. **What follows:** take any condition on the
state before the call that suffices for the failure, which means that every execution of the call from a state
with this condition fails. The condition is false in the state of each flip (`every_contrast_is_excluded`). So a
sufficient condition that is true of the recorded state must mention something that each of the n
changes alters. If each change alters one place, a condition that is silent about one of the places does not
suffice.

**What does not follow**, each with a program computed in `COUNTEREXAMPLES.bend`:

| Tempting sentence | Counterexample |
|---|---|
| "It fails while all of these hold", that is, the listed places together suffice | it fails if `x && y && z`. Flips of `x` and `y` are found. With `x` and `y` as recorded and another `z`, it succeeds. |
| "Changing several of them avoids the failure too" | it fails if `x == y`. Changing either one helps, changing both does not. |
| "Any other value there avoids the failure" | it fails if `x != 0`. Changing `x` from 1 to 0 helps, to 2 does not. |

A tool may therefore write: *"In the recorded state, each of these changes on its own avoids the failure.
Other places may matter as well."* It may not write "fails while all of these hold" as a finding. As a
conjecture that further experiments try to refute, it may, if the text says so.

What this does not say:

- MINIMAL is about leaving out one edit at a time. A smaller change with other edits may exist.
- REVERSE is about two calls. It does not find the faulty line or show how common the effect is.
- COMPARE is about the listed calls only. It cannot show that a fix is correct. A call whose
  replay in the new version asks the world something else has no trial, so no claim is accepted.
- A changed state may be one that the real program never reaches.
- A judgement can be wrong. The laws hold for any judgement and say nothing about its quality.
- The checker may reject a true claim. No law says that it accepts all of them. The examples in
  `COUNTEREXAMPLES.bend` show it accepting true claims of the kinds REPRODUCE, FLIP, MINIMAL,
  REVERSE and COMPARE.

### The model and Java

The `evidence` module implements these rules. Where Java has more than the model:

| In Java | Here |
|---|---|
| inserting and removing elements and whole map entries, editing strings | modelled as edits of slots and labels, so the laws cover them. That a map has no equal keys, or an array only elements of its type, is not modelled; a replay from an impossible state fails and gives no trial. |
| static fields | one more argument, an object that holds them. The laws then speak of programs that reach static fields only through it. |
| crossings of a trial | a strict replay ends only after exactly the recorded ones, so Java does not list them. The strict tape is modelled. |
| relaxed crossings (`MATCH_RECORDED`) | **not modelled.** The checker never gives such claims the proven status. |
| objects that could not be saved (`Claim.WithGaps`) | modelled, and covered by all laws above. Java also counts the gaps, takes JDK objects that reach one for gaps, and refuses edits that move one and records whose losses its gaps do not explain. That only makes it stricter. An unsaved object that the replayed code itself creates is out of bounds under the model's watch; if Java's replayer lets code use it, the laws do not cover that trial. |
| missing static fields | **not covered by these laws**, see [Gaps as slots](#gaps-as-slots) |
| a judgement by a Java property or a second version | a judgement may look at the call, the state and the whole behaviour, and must give equal things the same class. It sees snapshots, so with gaps the class is that of the snapshot. |
| edits that no Java object could take | not modelled; the Java checker refuses them |
| JUDGE, RERUN and reading files | assumptions of the law, not proven for the Java code |

## Conditions and fixes

An *experimenter* tries states and sees for each whether the program is right or wrong there. What it
tries next may depend on all answers so far. In the end it outputs something: a condition, a fix, a report.

| Law | In words | Assumes |
|---|---|---|
| `same_wrong_states_same_output` | If two programs are wrong in the same states, every experimenter outputs the same for both. So its output depends on nothing but the set of wrong states. | it sees only right or wrong, always stops, and is deterministic (for a random one, fix its random numbers) |
| `right_calls_stay_right` | If a condition is exact, and a fix changes results only where the condition holds, then every call that was right stays right. | – |

**How much is in them.** The first is a short induction over the experimenter; its content is that being
adaptive does not help. **The second is trivial**: a call that was right lies outside an exact condition, and
nothing changes there. It uses only half of "exact", that the condition holds for no right call. It is here
for what it does not say. Computed or proven in `COUNTEREXAMPLES.bend`, on orders that pay cash or not:

| Not implied | Counterexample |
|---|---|
| The experiments around one call determine the wrong states | One program bills every cash order wrong, the other only cash orders with a fraction. Around one express cash order with a fraction, every combination of the edits "not cash" and "not express" gives the same answers. A cash order without a fraction tells them apart. |
| An exact condition and a fix that changes nothing outside it make a right program | Cash is to be rounded down. The condition "cash with a fraction" is exact, and the fix rounds up. |
| A condition and a fix that agree are right | From "fractions are never billed" follow a condition and a fix. For every order, the fix changes the bill exactly if the condition holds, and the order complained about is repaired. The condition blames right orders, and the fix breaks them. |

Limits: an experimenter that also sees *what* a program did, such as the bill or the state after, can
learn more, and the first law does not speak about it. The third answer of the tool, *not comparable*, is not
modelled. The first counterexample depends on the edits: adding "no fraction" to them would tell these two
programs apart. The laws are about functions on states, and nothing connects them to a Java patch. The
statistical bound for calls drawn at random is not proven here.

## The gate

The gate decides whether a change may be merged without a person. `decide` in `gate.bend` is the whole
decision; the Java translation is in [Decision.java](../gate/src/main/java/cz/cuni/mff/d3s/autodebugger/gate/Decision.java). A version is a program with its contracts. A change comes with a
*permission*: for a state, the old and the new behaviour, may the one become the other? `decide` gets the
current version, the calls compared by the previous change, and a report. It accepts if, in this order,

1. the change was checked against the current version,
2. every call that the previous change was compared on is compared again,
3. each new contract rejects a known wrong behaviour (*teeth*),
4. the new contracts are proven not weaker than the old ones, or a person approved the weakening,
5. for every call: the new contracts hold, and the behaviours are equal or the difference is permitted. A person
   can approve a call that is not comparable, not judged or not permitted, but not one that breaks a contract.

Provers and judges answer yes, no or unknown. Unknown always stops. "Weaker" compares all contracts of a
version together: the new ones are not weaker if every behaviour that they all accept, from any state, was
accepted by all old ones.

| Law | In words |
|---|---|
| `only_an_approval_weakens` | If the last version allows a behaviour that an earlier one refused, some change in between let it in, and a person approved that change as a weakening. |
| `without_approval_never_weaker` | With no approved weakening, whatever the last version allows was allowed by the first. |
| `no_silent_change` | A compared call ends as it began, or the last change that may have altered it was permitted to alter it to exactly the final behaviour, or a person approved the call in that change. This covers changing and changing back. |
| `contracts_hold_on_compared_calls` | After an accepted change its contracts hold for every compared call, or a person approved that call. |
| `a_permission_cannot_overrule_a_contract` | With no approval, the new behaviour of a compared call also satisfies the contracts from *before* the change. |
| `unknown_needs_a_person` | Nothing unknown or not comparable is accepted without a person. **Trivial**: a look at each case of `decide`. |

`contracts_hold_on_compared_calls` is nearly trivial too: `decide` asks for just this. The work is in the
two laws over histories, and these are short inductions. The laws assume that

- **every report is true**: a yes of the prover, a judgement, and "equal" are right. False alarms do no harm;
- contracts, programs and permissions are functions that never change for a given version;
- a history starts somewhere. What was wrong in the first version, and calls recorded later, are not covered
  before that point.

The model has no recorded behaviour. "Equal" compares what the two versions do from the state in which the
recorded call started. For most calls the old behaviour is also the recorded one, for *re-based* calls it is
what two replays of the old version showed ([gate](../gate/README.md#calls-that-the-old-version-does-not-repeat)).
So the laws say the same about both, and nothing about the recorded run of either. In particular "ends as it
began" means as the first *version* ends from this state. That programs are functions is assumed, and
for a re-based call only the two equal replays support it: the recording disagreed.

No law uses the teeth. They are a check against one kind of mistake, and the examples show how little they imply.

**What passing does not mean.** Computed or proven in `COUNTEREXAMPLES.bend`; the reports are true unless noted:

| Accepted without a person | What is wrong |
|---|---|
| Contract, permission and program all say "fractions are never billed" | A right card order is now billed 0. The contract has teeth, and the complaint is repaired. |
| A change that no recorded call reaches, or with no recorded call at all | An order that was never recorded is billed 0. |
| The next change, compared on that order for the first time | The order differs between the first and the last version, and nothing in the history permits it. `no_silent_change` would be false for calls recorded later. |
| The contract "never more than the order", which is right and has teeth, with the permission "anything may change" | Nothing is billed. |
| A change after two approved weakenings: cash no longer checked, then cards neither | Nothing is billed, and nothing is checked. |
| A contract that calls a helper of the program, which the change made wrong | The text is the same, but the contract is weaker. Here the report is false. |
| A permission that speaks of the bill but not of the rest | The change also takes the customer's points. |
| The wrong contract "billed to the cent", which only adds a check | From then on the right fix is stopped, with or without the right contract. |

A contract that checks nothing passes the ratchet and is stopped only by the teeth. Approving a weakening for
the one example that was shown lets others in. Two changes to one version can each be accepted and break a
contract together; rule 1 stops the second. Leaving out a call that is not comparable would let the change
pass; rule 2 notices this only if an earlier change was compared on the call.

**For Java.** The conformance test compares 6,000 reports against compiled Bend, half deliberately
spoiled, including the first reason and call. This tests the translation. The extra recording,
applicability and coverage checks in [gate](../gate/README.md) lie outside the laws.

## Do the laws have teeth?

`COUNTEREXAMPLES.bend` has 161 computed or proven examples. They prove, among others:

| Broken variant or missing assumption | What then fails |
|---|---|
| no renumbering | graphs of the same shape differ |
| a form that ignores sharing | a shared object and two copies look the same |
| dangling references allowed | equal forms, different contents |
| static fields without names | different states look the same |
| arguments written down at the end of the call | the replay diverges |
| a recorder that reads the clock through the program's world | the program gets another answer |
| dropping without saying so | saved and dropped do not add up |
| an object that cannot be saved | the replay differs, and the verdict is *not comparable* |
| MINIMAL without the deletions | accepts a change with a superfluous edit |
| no RERUN | a forged trial makes a false claim pass |
| no watch over an object that cannot be saved | the replay from the snapshot reports a result that the program does not have |

Ten faults were put by hand into the definitions behind the laws on evidence with gaps: a read, a write
or a crossing that is not watched, a stop that a handler catches, gaps without any watch, a stopped replay
that counts, dangling references, flips of another call, states that fit without the same snapshot, and
snapshots that keep what they should drop. Each broke a proof, and seven also a computed example.

For the two laws on conditions and fixes, dropping any one of these broke the proof: that the answers are
true, that the wrong states are the same, that the condition is exact, that the fix changes nothing else.

Twelve faults in `decide`, one for each check that is left out or answer that is let through, each broke a
proof and an example. Without the teeth only the bookkeeping of a proof breaks, not a law; the example with
the empty contract is what shows the loss.

`rejected/` holds a false law, a law without a proof and an unsafe proof. The build fails if Bend
accepts any of them, or if a source uses `@unsafe`, a hole, or an import from outside this folder.

## Conformance

`CanonicalFormConformanceTest` makes 6,000 seeded random snapshots (up to 24 nodes, all node kinds,
sharing, cycles, garbage, static fields), and compares `CanonicalForm.of` with the compiled model.
This is testing: it can miss a difference. Ten hand-made faults in `CanonicalForm.java` were each
caught: node 0 forgotten, old numbers kept in references, static values not renamed, map keys and
values swapped, array elements not renamed, a field's owner and name swapped, another discovery
order, unreachable nodes kept, only the first level walked, static fields visited before roots.

`CheckerConformanceTest` makes 6,000 seeded pieces of evidence around random snapshots with random
edits, spoils half of them with up to three faults, and compares the rules in `evidence` with the
compiled `check`. Both answers are common for each kind of claim, and every kind of edit occurs, or the
test fails. The same is done with 6,000 pieces around states with gaps, against `check_with_gaps`. There the
answers may differ only where Java refuses more, for the reasons in the table above.
Of 22 faults put into the Java rules by hand, it caught 20. The other two each remove one of
REVERSE's demands that the two HIT states, or the two MISS states, differ. Each follows from the other
when the reversed edit fits, and removing both is caught.

`ExplicitEditsTest` checks that the search and the checker reach the same states from 5,000 random plans.

Nothing compares the recorder or the replayer with the model.

## What has to be trusted

Bend 2.0.41's checker, its compiler to JavaScript (for conformance only) and the reading of
`LAWS.bend` with the definitions it uses.

`recheckProofs`, part of `check`, checks everything a second time (`bend --verdict`) with a small
kernel. A Lean proof in Bend's own sources shows that this kernel accepts no proof of a falsehood; it
uses only Lean's standard axioms (`propext`, `Classical.choice`, `Quot.sound`). All proofs and
counterexamples pass. The task also hands the kernel a false and a circular proof, which it rejects.
What this leaves to trust: the translation from Bend to the kernel's language, which has no proof,
Lean 4.34.0 itself, and that the laws say what we mean. Without Lean at `LEAN_HOME` the task is skipped
with a warning.
