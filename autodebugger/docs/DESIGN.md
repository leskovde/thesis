# Auto-Debugger: design

Auto-Debugger records real calls inside a running Java program (attaching without a restart), repeats
them in isolation, experiments on them, and reports conclusions that a small independent checker can
confirm.

## What is new, and what is not

From `RELATED_WORK.md`: attaching, recording, differential replay and tests from recorded calls all
exist (Arthas, PANKTI, RICK, Elbaum et al., ReCrash). `fixcheck` and `testgen` are therefore useful
features and never claims of novelty. The hypothesis of the paper is:

> **An explanation counts only if it survives experiments.** Small changes to deeply recorded live
> calls, replayed in isolation, let an investigator (human or AI agent) reject wrong explanations it
> would otherwise accept, and every accepted explanation carries evidence that a small checker, whose
> rules are proven sound, can validate.

Consequences for the design:

- The investigator's reasoning is untrusted and replaceable. It works through tools (record, list,
  contrast, replay, move probe, conclude); `conclude` is refused unless the checker accepts the evidence.
- The checker confirms that the replays support the claim. It cannot confirm that the recorder and
  replayer told the truth; that is what conformance and end-to-end tests are for.
- The hypothesis may be false. It must be tested against the same agent with source only, with
  Arthas, and with our tool minus contrasts. Report the result either way.

## Ubiquitous language

These words mean the same thing in code, proofs, UI and paper.

| Term | Meaning |
|---|---|
| Session | One period of recording in one JVM, from attach (or launch) to detach |
| Probe | Recording installed on one method |
| Call record | Everything observed about one call: state before, crossings, outcome, state after |
| Snapshot | A self-contained object graph; aliasing and cycles are kept |
| Interaction (crossing) | A recorded call from the program to the outside world: clock, file, network, database |
| Loss | A declared gap in a recording |
| Replay | Running one method again from its call record, in a fresh JVM, answering crossings from the record |
| Verdict | `REPRODUCED`, `DIVERGED` (with first difference), or `NOT_COMPARABLE` (with reason) |
| Neighbour | A call the tool creates by making one small change to a recorded call |
| Contrast | Two near-identical calls with different outcomes: evidence that the change matters |
| Evidence | A claim plus the records and replays that support it, checkable without trusting the tool |

## Modules

Arrows point to dependencies. Everything depends on `trace-model`; it depends on nothing.

| Module | Responsibility |
|---|---|
| `trace-model` | The vocabulary, equivalence of states (`CanonicalForm`), ports `TraceSink`/`TraceSource` |
| `trace-store` | Versioned, crash-safe file format implementing both ports |
| `agent` | Attach/detach, probes, capture of object graphs. Runs inside the target JVM |
| `replayer` | Rebuilds state in a fresh JVM, runs the method, returns a verdict |
| `contrast` | Finds a minimal state difference that flips the outcome of a call; pure search over a replay port |
| `testgen` | Turns a reproduced call into a small standalone JUnit test |
| `fixcheck` | Replays recorded calls on two program versions and reports behaviour changes |
| `investigator` | Tools for an investigating agent, and the rule that conclusions need accepted evidence |
| `evidence` | The evidence format and the independent checker |
| `cli`, `server`, `ui` | Thin layers over the above; no domain logic |
| `scenarios` | Realistic target applications and end-to-end tests |
| `proofs` | Bend model, laws and proofs; conformance vectors for the Java code |

## Laws

Each law is stated in Bend (`proofs/`), proven for the model, and tied to the Java code by comparing
both on the same generated inputs. A proof about the model is never presented as a proof about the
Java code.

1. **Transparent**: a recorded program behaves as it would without recording.
2. **Faithful**: a complete call record equals what happened.
3. **Complete or declared**: every call to a probed method is recorded or counted as dropped; every
   gap in a snapshot is a loss.
4. **Detachable**: after detach, the original bytecode runs.
5. **Canonical**: `CanonicalForm` is idempotent, and equal exactly for graphs of the same shape.
6. **Replay is sound**: `REPRODUCED` implies an equivalent outcome and an equivalent state after.
7. **Checker is sound**: accepted evidence implies that its claim follows from its replays.

## Open design question: causes in an earlier call

In the `shop` and `warehouse` scenarios the failing call is innocent: an earlier call left bad state
behind. A contrast on the failing call can only name that state ("the draft already holds a line"),
not where it came from. The planned second step is **origin tracing**: find the earlier recorded call
whose state after first contains the value the contrast names, then run a contrast on *that* call.

This needs to know that an object in one call record is the same object as in another. Snapshots do
not say so today. Candidate: a session-wide object number kept in a weak identity map by the
recorder, as extra data that `CanonicalForm` ignores. Decide after the recorder works, by measuring
its cost. If the earlier call was not recorded, that is the signal to move a probe.

**Origin tracing is not new as a question.** "Where did this object come from?" is answered by object
flow analysis and the Compass debugger (Lienhard et al., Smalltalk VM), origin tracking for null
values in Java ("Tracking Bad Apples"), and data-flow query debuggers such as Reverb; cause
transitions (Cleve and Zeller) locate when a cause starts. They record the whole execution, change
the VM or work after the fact. What our searches did not turn up is finding the origin through
sampled call records of an attached JVM, moving probes when the origin was not recorded, and
confirming it by experiment. Seen in search summaries only (2026-12-22): read these, and adaptive
in-production root-cause work such as failure sketching (named from memory, unverified), before
claiming anything.

## Principles

- **No silent loss.** Missing information is a value (`Loss`, `CallsDropped`, `ProbeFailed`,
  `NOT_COMPARABLE`), never just a log line. "Unknown" is never shown as "fine".
- **Bugs count only if reproduced.** Nothing generated is shown as working until it has been run.
- **The target application comes first.** The recorder never throws into it, blocks it without bound,
  or changes objects it observes.
- **Records are immutable values**; effects live at the edges.
- **Determinism.** Same input, same output: sorted collections, explicit seeds, no wall clock in logic.
