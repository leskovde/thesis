# Proofs

A small model of Auto-Debugger's ideas in [Bend](bend/LAWS.bend), with machine-checked proofs.
**The proofs are about the model. They are not proofs about the Java code.** Only
`CanonicalForm` is compared with the model, by running both on the same random inputs.

`./gradlew :proofs:check` checks every proof, checks that Bend still rejects the files in
`rejected/`, scans the sources for escapes, compiles the model to JavaScript and compares it with
the Java class. If Bend is missing (`~/.bend/bin/bend`, or the path in `BEND`), the build says so
and skips these steps. A skipped run proves nothing.

| File in `bend/` | Contents |
|---|---|
| `LAWS.bend` | the 20 laws, to be read first |
| `graph`, `snapshot`, `program`, `evidence` | the model: definitions that the laws speak about |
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

## Evidence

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
| REPRODUCE | the call reproduces | the record is complete, and a trial from its own state shows exactly the recorded behaviour |
| FLIP | the change turns the outcome | REPRODUCE for the call; every edit finds its old values in place and changes them, and edits of one object do not overlap and are in order; the unchanged call has a MISS trial; the changed one has a HIT trial |
| MINIMAL | no edit can be left out | FLIP; for each edit, the change without it has a MISS trial (UNCLEAR does not count) |
| REVERSE | the edit works in both directions | FLIP for one edit of a number; REPRODUCE and HIT for a second call of the same method, where the path leads through the same types; the reversed edit applies to that call and gives a MISS; both misses return, or both throw the same kind of thing; the two HIT states differ, and so do the two MISS states |
| COMPARE | version `new` changes exactly the marked calls | for each listed call: REPRODUCE in version `old`, and a trial in version `new` from the same state that shows the recorded behaviour if unmarked, another one if marked |

| Law | In words | Assumes |
|---|---|---|
| `accepted_claims_hold` | A claim that the checker accepts is true of the programs: replays with the stated behaviours and classes exist for everything that its rule asks for, and MINIMAL's holds for each edit. | RERUN and JUDGE hold for the trials |
| `rerun_trials_happened` | Trials that pass RERUN happened. | – |
| `replays_never_disagree` | Two replays of a call from the same state show the same behaviour, so one trial is enough. | both ended without asking the world anything new |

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
| edits that no Java object could take | not modelled; the Java checker refuses them |
| JUDGE, RERUN and reading files | assumptions of the law, not proven for the Java code |

## Do the laws have teeth?

`COUNTEREXAMPLES.bend` has 39 computed examples. They prove, among others:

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
test fails. Of 22 faults put into the Java rules by hand, it caught 20. The other two each remove one of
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
