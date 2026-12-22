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
| Condition | A predicate over the state before a call, claiming exactly when the call goes wrong |
| Counterexample | A call, recorded or created, on which a condition and the outcome disagree |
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
| `condition` | Tries to refute a condition on recorded calls and neighbours; scores it on held-out calls |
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

## Gaps matter only when touched

First live run on the four scenarios (2026-12-22, 1,000 operations each): every record agreed with
the independent ground truth and every missing call was declared. But 88 to 95 % of calls were
dropped in three scenarios because snapshots were large, and many recorded calls could not be
replayed because of one object the method never uses (a log file, a lambda in a decorator). At the
same time, static fields that only other classes read were left out *without* a loss, so a replay
could read a fresh initial value and nobody would know.

One rule answers all three. **A gap is a place in the state, not a property of the whole record.**
A replay may start with gaps. If the replayed code reads one, the replay ends as `NOT_COMPARABLE`
and names the place; no catch block can hide it. If it reads none, the result does not depend on
what was missing.

- *Gap*: an opaque or unexpanded object, or an application static field that is not in the record
  and may differ from its initial value.
- *Read*: loading the reference out of a field, array, static or container by application code. JDK
  code is not instrumented, so a JDK object that can reach a gap through JDK objects only is itself
  a gap.
- The law to prove: runs from two states that differ only in gaps, and that read no gap, give the
  same outcome and the same changes.
- A contrast or a claim must say when its state had untouched gaps. The checker has to accept that
  explicitly.
- The name of a touched gap tells the recorder what to capture next time. So snapshots can start
  small and grow where needed.

*Prior work.* **The core idea is not ours.** SCARPE (Joshi and Orso, ICSM 2007; technique, assumptions
and related work read) states it: "we only need to capture the subsets of those objects that affect
the computation", found "incrementally and on demand". It records object IDs, types and every scalar
that the observed code reads across a boundary, so the log is complete for the recorded run by
construction. A replay whose events do not match the log is reported and the user may stop or skip.
It also numbers objects through a weak map, as we consider for origin tracing. ReCrash (ECOOP 2008,
read in part) copies arguments to a limited depth and accepts that deeper fields may be "possibly
incorrect". Test factoring (ASE 2005, read in part) raises a replay exception on unexpected calls.

What differs, and may be claimed only after a wider search:

- SCARPE instruments the program before it starts and replays the run that was recorded. We attach to
  a running program and replay **changed** inputs, which may read what the original run never read. So
  a gap must be found during the replay; it cannot be ruled out when recording.
- A touched gap always ends the replay; there is no skipping. That an untouched one cannot matter is
  to be proven for the model.
- The touched place drives the next recording.

Still to read: Clause and Orso, "A Technique for Enabling and Supporting Debugging of Field Failures"
(ICSE 2007), which minimises captured failing executions; carving (Elbaum et al., FSE 2006).

*Shared state.* In `warehouse`, other threads change the stock during a recorded call, so the state
after differs although the outcome agrees. That stays `DIVERGED`. Whether a weaker, separately named
verdict is worth having is open.

## One minimal contrast is not an explanation

First study with a realistic wrong answer (2026-12-22, `live/BILLING.md`): 20 wrong invoices recorded
in a running program, judged against the fixed version and, separately, against a property. All 40
searches ended in a one-minimal contrast that passed the independent rerun. **All 40 said the same
thing: pay by card instead of cash.** That is true and minimal, and it only avoids the faulty branch.
None pointed to the premature rounding of fractional amounts. Seed 1 is development data from now on.

So "accepted" means *true*, not *helpful*, and the paper must measure the two separately.

In the second study, all 80 searches reached their budget of 48 trials. Among the accepted
one-minimal contrasts, both cash payment and a fractional line amount were named for 1 of 40
invoices against the fixed version and 4 of 40 with the property. For 38 of 40 invoices, the
property also accepted at least one misleading one-minimal change. A different price can make
the wrong rounding land on the right crown. A single flip cannot distinguish a cause from a
lucky value. The next section proposes testing conditions on many calls.

*Prior work.* Causal Testing (Johnson, Brun and Meliou, ICSE 2020) already returns a small set of
minimally different executions without the fault, for unit tests in Java, and reports a study with 37
developers. Alhazen (FSE 2020) learns the circumstances of a failure from generated inputs, and DDSet
generalises a failing input; both work on grammars. Known from search summaries only: read all three
before claiming anything. A set of contrasts is therefore not new as an idea. What may differ is the
object graph of a live call as the input, and that every member is checked independently.

## An explanation is a condition that experiments try to refute

Proposal (2026-12-22), prompted by the invoice study. "Cash instead of card flips the outcome" was
accepted because it is true. As an *explanation* it says more: "cash invoices are wrong". That is
false, and one correct cash invoice refutes it. So the investigator must say what it means in a form
that can be wrong:

> A **condition** is a small Java predicate over the state before a call. It claims: *a call of this
> method goes wrong exactly when the condition holds.*

The tool then tries to refute it, on recorded calls first and then on neighbours that it creates:

- *Too wide*: the condition holds and the call is right. "Cash" fails here.
- *Too narrow*: the condition does not hold and the call is wrong.
- The most telling neighbours sit at the boundary: small edits that flip the outcome must flip the
  condition, and the other way round. The contrast search already finds the first kind.

One counterexample refutes a condition for good, and is evidence that the checker can validate.
Surviving is never proof. It is reported as numbers: how many recorded calls and neighbours, how many
of each outcome, how many could not be compared. A condition that only ever saw one outcome counts as
untested, and one that calls the method under investigation is refused.

This makes the quality of an explanation measurable without a human judge: score the condition on
calls that the investigator never saw (precision and recall against the fixed version). The question
for the paper becomes: *how often do investigating agents give an explanation that is refuted by an
experiment they did not run, and does running it make the final explanation right more often?* The
answer may be no.

First study, on fresh seeds with a protocol committed beforehand
([CONDITIONS](../live/CONDITIONS.md)): of 36 wrong conditions 29 were refuted, 24 by a recorded call and
5 by a created input. 7 survived, 6 of them with perfect scores on held-out calls. The two exact
conditions were never refuted. The author of the tool wrote the conditions, so this measures the
refuter and says nothing about explanations by agents.

A condition does not name the faulty line, and it explains one method's input, not where a bad state
came from. Those need origin tracing and a fix.

*Prior work* is in `RELATED_WORK.md`, "Explanations and failure conditions". In short: refuting
conditions with generated inputs is known for grammar-based inputs (Alhazen, Avicenna), and scoring a
condition as a predictor is too. FORECAST (Nov 2026) shows that a computed diagnosis helps repair
agents a lot, and names experiments that alter the program state as what it lacks.

## Direction: fixes that are checked against real calls

Agreed with the user (2026-12-22): conditions are a stepping stone, not the end. The step after them:

> An agent gets one complaint about a running program. It returns a fix, the condition that says which
> calls were wrong, and a report on real recorded calls: the fix changed these N calls, the condition
> explains every one of them, and at most a stated share of similar calls can still surprise you.

**The parts are not new.** Poracle (TOSEM 2023) rejects patches that change behaviour where a condition
written by the user says they must not. Kiro (Amazon, blog post of 19 Feb 2026) has the agent write the
bug condition C, a fix property and a preservation property, and tests them on generated inputs. What we
found in neither: inputs that are a sample of the calls of the running program, with their object graphs
and answers from the outside world; a bound that follows from that sample; evidence checked by others.
**Replaying recorded calls on two versions is old too** (differential unit tests, RICK, AREX, Unlogged;
`RELATED_WORK.md`, section B). So `fixcheck` alone is engineering. What may be new is what stands on it:
a condition that has to account for every difference, and a verdict that others can check.

**What can be proven, and what cannot.**

1. *Limit.* Two programs that go wrong on the same states cannot be told apart by any experiment that
   only sees "right" or "wrong", however it chooses the next one (proven in Bend,
   `same_wrong_states_same_output`). So a condition that is exact is all that such experiments can give.
   The flips of a single call can give less: a counterexample shows two programs that agree on every
   combination of a fixed set of edits and still differ on another order. More needs other information:
   values inside the call, earlier calls, or the code. Our tool also sees the result and the state
   after, and the law does not speak about that.
2. *Bound.* If a condition, chosen without looking at them, agrees with n calls drawn at random, then
   with 95 % confidence it is wrong on at most about 3/n of such calls: 0.125 % for n = 2,400. Up to a
   constant no method can promise more from n calls. This is textbook statistics, not a contribution.
   It needs a random sample: calls that were dropped because they are large make it void, and a
   condition revised after a refutation needs fresh calls.
3. *No free lunch.* A condition and a fix built on the same misunderstanding agree with each other.
   Something outside must say that some call was wrong: a complaint, a property, a person.
4. *Usefulness cannot be proven, only measured.*

**First numbers**, from a simulation of the billing rules only (300 runs of 2,400 orders, no tool
involved): "cash" meets a counterexample after 25 calls in the median. The plausible wrong fix repairs
most of the 55 wrong calls, leaves 8 wrong and changes 4 that were right; against the exact condition
that shows in 298 of 300 runs. This is the best case, since the exact condition came from the right fix.

**The experiment that decides.** Real Java bugs; several agents write patches; keep those that pass the
visible tests; label them with the developers' fix. Compare how many wrong ones are rejected, and how
many right ones wrongly, by (a) tests only, (b) a Kiro-style condition with generated inputs, (c) ours.
**If (c) does not reject clearly more than (b), drop the claim.** For comparison, one study estimates
that 11.0 % of the patches that pass on SWE-bench are wrong (arXiv 2503.15223). Main risk:
benchmark bugs are in libraries without a running program, so real workloads have to be found or built,
and a workload we write ourselves is not "real traffic".

## Main goal: a gate for changes made by agents

**Decided by the user on 2026-12-22: this is the main goal of the paper**, if the pilot in
[PILOT.md](PILOT.md) supports it. The purpose is better software, so a result against it is published too.

Idea of the user, after Lauren Tan's talk "All Code Is Slop (Except Mine)": where agents
write most of the code, trust has to come from checks. Her rule is to turn every correction of an agent
into a deterministic check. Treude (arXiv 2612.01434, 1 Dec 2026) argues that people should review the
checks and the exceptions, not the code, and names what is missing: "To our knowledge, no general
automated method exists for determining whether an arbitrary change introduces unspecified behavior."
There can be no complete one. We can offer one that is exact for the calls it has seen:

> A change may be merged without a person only if, on real recorded calls, **every difference in
> behaviour is one that the change was permitted to make, all contracts hold, and none became weaker**, and
> the evidence passes an independent checker. Everything else goes to a person, as one concrete call: the
> state before, the old and the new behaviour, and the rule that objects.

The policy is modelled in Bend (`gate.bend`, section "The gate" of the proofs README). The model showed that
the first wording of this section promised too much. What follows is the corrected policy.

- A **contract** is an executable Java predicate over a call: state before, outcome, state after. It holds for
  every call of its method, in this and all later versions.
- A **permission** belongs to one change. It relates state before, old behaviour and new behaviour: may the one
  become the other? It names what may differ, and everything else must stay the same. A contract cannot do
  this job: one that both behaviours satisfy explains nothing.
- **Accept** needs all of: the change was checked against the current version; every recorded call was
  replayed on both versions and is comparable; every difference is permitted; all contracts hold; no
  contract became weaker; each new contract rejects some known wrong behaviour; and every changed method ran
  in some replay. Otherwise a person gets one concrete call. "Unknown" always stops.
- **Ratchet.** Agents may add contracts. "Not weaker" is certain only if the old contracts are still there and
  the program code that they call is unchanged. A counterexample means weaker; no counterexample means
  unknown. Both need a person, whose approval is bound to the exact contracts.
- **The set of recorded calls only grows.** When calls are added, the contracts are first judged on the current
  version, and failures go to a person: an old bug must not block the next innocent change.

*Proven in the model*, for any history of accepted changes, if replays, judges and provers report the truth:
no behaviour that a contract refused becomes allowed without an approval by a person; a compared call ends
as it began, or its last change was permitted or approved. *Not guaranteed*, each with a computed example:

- A misunderstanding shared by contract, permission and program passes. Teeth do not help.
- A right contract can be too weak to notice a wrong change.
- A wrong contract is easy to add and then blocks the right fix.
- Many small approved weakenings can leave nothing checked.
- Nothing is said about calls that were never recorded, nor about the time before a call was recorded.
- Exact contracts send every change of a rule to a person. That may be the price that makes it useless.

The direction in the previous section is one case of this: there the change is a bug fix.

*What exists* (details in `RELATED_WORK.md`, section "Checked changes"). Rules from corrections: TellOnce (arXiv 2606.13174). Strength of generated contracts:
Spec-Harness (arXiv 2604.00280), where 22.7 % of the verified specifications had no postcondition at all;
AutoJML. Bug conditions for agents: Kiro. Refinement between contracts is textbook (behavioural
subtyping). Differential replay is old. We found no tool that joins replayed real calls, contracts and a
ratchet; Treude's paper describes the policy, not a tool.

**Who writes the contract.** An agent that explains its own change can explain a wrong one just as well:
see the first row of "What passing does not mean" in the proofs README. So the contract is written by a second agent
that sees the task and the old code, but not the change. Where change and contract disagree, a person
gets one concrete call.

The pilot has 30 changes by agents and four arms: tests and lint, a reviewing model that may run code, the
contract on generated calls, and the gate on recorded calls. The likeliest failure is that the gate asks
about most changes: features change behaviour on purpose, so contracts must be cheap to write.

## Principles

- **No silent loss.** Missing information is a value (`Loss`, `CallsDropped`, `ProbeFailed`,
  `NOT_COMPARABLE`), never just a log line. "Unknown" is never shown as "fine".
- **Bugs count only if reproduced.** Nothing generated is shown as working until it has been run.
- **The target application comes first.** The recorder never throws into it, blocks it without bound,
  or changes objects it observes.
- **Records are immutable values**; effects live at the edges.
- **Determinism.** Same input, same output: sorted collections, explicit seeds, no wall clock in logic.
