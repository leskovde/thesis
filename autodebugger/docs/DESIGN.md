# Auto-Debugger: design

Auto-Debugger records real calls inside a running Java program (attaching without a restart), repeats
them in isolation, experiments on them, and reports conclusions that a small independent checker can
confirm.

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
| `testgen` | Turns a reproduced call into a small standalone JUnit test |
| `fixcheck` | Replays recorded calls on two program versions and reports behaviour changes |
| `investigator` | Forms explanations, creates neighbours, moves probes |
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

## Principles

- **No silent loss.** Missing information is a value (`Loss`, `CallsDropped`, `ProbeFailed`,
  `NOT_COMPARABLE`), never just a log line. "Unknown" is never shown as "fine".
- **Bugs count only if reproduced.** Nothing generated is shown as working until it has been run.
- **The target application comes first.** The recorder never throws into it, blocks it without bound,
  or changes objects it observes.
- **Records are immutable values**; effects live at the edges.
- **Determinism.** Same input, same output: sorted collections, explicit seeds, no wall clock in logic.
