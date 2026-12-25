# Related work

Searched and checked on 2026-12-22, with additions on checked changes on 2026-12-25.
References are keys in [references.bib](references.bib).

## How far each source was read

| Mark | Meaning |
|---|---|
| **F** | Full text obtained; approach, evaluation and limitations read in the relevant parts (not always cover to cover) |
| **P** | Full text obtained, only some parts read |
| **A** | Abstract only |
| **D** | Official documentation or project README |
| **S** | Secondary source only (search summary, another paper's description, or bibliographic metadata) |

"We found no X" means our searches found none. It is not proof that none exists.

## Short answer

| Idea | Verdict | Confidence |
|---|---|---|
| A. Live investigator | **Partly done.** Every ingredient exists, including AI agents that attach to a JVM and place probes. We found nothing that experiments on recorded live state in a separate JVM. | Medium |
| B. Fix checker | **Already done** as a technique. A careful implementation may still be better engineered. | High |
| C. Bug to test | **Already done.** | High |
| D. Checked explanations | **Technique established elsewhere; appears new for debugging conclusions.** | Medium-low |

Novelty should not be claimed for recording and replay, for test generation from live calls, for differential
replay, or for "attach without restart". The defensible claim is narrow: see [What is left](#what-is-left).

## A. Live investigator

*Attach, form an explanation, move recording points, test it by replaying recorded calls with small changes
in isolation.*

### Closest tools

**Arthas** (`arthas-tt`, `arthas-mcp`; D). Attaches to a running JVM. `tt` records parameters, return values
and exceptions of each call and can replay a recorded call (`tt -p`). `line` inserts probes at source lines.
`ognl` can invoke methods with arbitrary arguments. An experimental MCP server exposes 33 tools (another reading of the documentation gave 26; recheck before citing) to AI
assistants, including `tt`, `watch`, `trace` and `line`.
*Does not:* replay in isolation. `tt` keeps object references, so later mutation changes the "recording";
replay runs in the live process on another thread (ThreadLocals are lost) and repeats side effects. It gives no
reproduced/diverged verdict and does not check conclusions.

**BTrace 3** (`btrace`; D, README). Attaches, adds and removes verified probes, detaches without restart, and
ships an MCP server for coding agents. *Does not:* snapshot object graphs for replay, or replay. "Move
recording points under agent control while the program runs" is therefore already a product feature.

**Lightrun** (`lightrun-mcp`; D and S). AI agents add logs, snapshots and metrics to a running application and
read snapshot history. The Java agent is loaded at JVM start with `-agentpath` (S). No replay found.

**Byteman** (`byteman`; D, table of contents), **Pivot Tracing** (`mace2015pivot`; S). Runtime instrumentation
under human control; Pivot Tracing installs queries at run time across distributed systems.

### Closest research

**Causal Testing / Holmes** (`johnson2020causal`; F). Perturbs the inputs of a failing test, finds minimally
different passing inputs and shows both with traces. This is the "small changes" idea, with a developer study
(37 people, root cause found 86% vs 80%) and applicability on Defects4J (71% of examined defects, helpful for
77% of those). *Does not:* work from a live program (needs an existing failing test), handle non-trivial
objects (the Holmes prototype takes single String or primitive arguments), or collect traces automatically.

**Delta debugging and cause-effect chains** (`zeller2002dd`, `zeller2002chains`; P; `cleve2005locating`; S).
Minimise failing inputs, and narrow the difference between the *program states* of a passing and a failing
run by altering state and re-executing. This is the intellectual origin of "neighbours" and "contrasts" on
live state. The FSE 2002 prototype works on C programs under a debugger, needs a passing and a failing run,
and does not attach to production or isolate side effects.

**AID** (`fariha2020aid`; P: abstract, introduction, approach). Ranks runtime predicates, then re-runs the
application with fault injection to confirm which ones cause the failure, choosing interventions adaptively.
This is "test the explanation by intervening". *Does not:* attach to a running program or replay recorded
calls; it targets intermittent failures that can be re-executed many times.

**LLM debugging agents.**
InspectCoder (`wang2026inspectcoder`; P) drives an interactive debugger, places breakpoints and *perturbs
intermediate state* to test hypotheses (Python, self-contained benchmark programs).
Debug2Fix (`garg2026debug2fix`; P) gives an agent JDB and reports gains on GitBug-Java.
LDB (`zhong2024ldb`; S) and ChatDBG (`levin2025chatdbg`; S) let a model inspect runtime state.
TraceCoder (`huang2026tracecoder`; P), TraceRepair (`wu2026tracerepair`; P), ReLog (`wang2026relog`; A) and
SemLoc (`yang2026semloc`; A) add instrumentation or checks to **source code**, re-run tests, and refine.
SieveFL (`farzandway2026sievefl`; A) uses coverage to prune candidates.
None of those read attaches to an already running program or replays recorded calls in isolation.

**A warning result.** Daxerer et al. (`daxerer2026debugger`; P) find that frontier agents localise 96.7 to
99.9% of seeded faults in short programs from source alone; debuggers removed part of the remaining errors at
15 to 27 times the tokens. Any evaluation of the investigator must use larger, stateful programs.

**Other.** Parikshan (`arora2018parikshan`; S and README) clones a production container and duplicates traffic
to a debug copy whose output is discarded: live debugging in isolation, at process level, not per call.
rr (`ocallahan2017rr`; A and parts of the report) records whole processes from their start; it replays exactly
and does not experiment. jRapture (`steven2000jrapture`; S) captures and replays Java program inputs.

### Verdict: partly (confidence medium)

A reviewer can fairly say "this is Arthas or BTrace plus an LLM agent" unless the evaluation shows what
isolation adds. What we did not find anywhere: deep snapshots of live calls, replayed in a fresh JVM, with
automatically generated small changes, a verdict per replay, and probe placement driven by those results.

## B. Fix checker

*Replay thousands of recorded real calls on the old and new version and show exactly what changes.*

**Differential unit tests** (`elbaum2006carving`, `elbaum2009carving`; F). Carves method-level pre-state from
system test runs, replays it on a new version and compares post-states, with configurable state projections
and differencing. This is the idea, published in 2006. *Does not:* use production calls, attach, or mock the
outside world; the tool is not thread safe; evaluated on versions of one program (Siena) with seeded faults,
plus targeted case studies.

**PANKTI** (`tiwari2022pankti`; F) and **RICK** (`tiwari2024rick`; F). Monitor production Java applications,
serialise receiver, parameters and result (XStream), and generate JUnit tests whose oracle is the observed
behaviour, explicitly to detect changes in later versions. RICK also records calls from the method to its
collaborators and turns them into Mockito mocks with output, parameter and call-sequence oracles.
Results: PANKTI, three applications, for example 244 of 351 Broadleaf tests pass (69.5%); RICK, 128 methods,
52.4% of tests mimic the production execution, and mutation analysis shows they detect injected faults.
*Do not:* compare state after the call, address attaching to a running JVM (both build on the Glowroot agent),
experiment with inputs, or evaluate on real bug-fix pairs. RICK's evaluation uses the first observed
invocation per method, not thousands.

**TestGen at Meta** (`alshahwan2024testgen`; F). Carves regression tests from observations recorded during app
execution and runs them on every change: 518 landed tests, 9,617,349 executions, 5,702 faults reported.
Industrial scale for "old behaviour against new code". Kotlin, build-time instrumentation, depth-limited
serialisation.

**Traffic and live comparison.** Diffy (`diffy`; D) sends each request to old, new and a second old instance
and subtracts nondeterministic noise. Scientist (`scientist`; D) runs old and new code paths on live calls and
reports mismatches. AREX (`arex`; D) records Java traffic and dependency calls and replays with mocks.
Unlogged (`unlogged`; D) records Java method executions, replays them against changed code, shows response
differences, mocks downstream calls and generates JUnit tests. Mx (`hosek2013mx`; S) runs two versions side by
side.

**Generated-input behavioural differencing.** BERT (`jin2010bert`; P), DiffGen (`taneja2008diffgen`; S),
EvoSuite's regression mode (`shamshiri2015evolving`; S) and Testora (`pradel2026testora`; P, which also judges
whether a difference was intended, on Python pull requests).

### Verdict: already done (confidence high)

Possible engineering contributions, none of them a new idea: comparing state after as well as outcome,
crossing-sequence differences, an honest `NOT_COMPARABLE` class with reasons, and grouping thousands of
differences into a readable report. Diffy's noise control is a baseline idea worth copying.

## C. Bug to test

*Turn a failure seen in a live program into a standalone unit test, accepted only if it reproduces the
recorded outcome.*

**ReCrash** (`artzi2008recrash`; F). Keeps partial copies of method arguments on a shadow stack; on a crash,
generates a unit test per stack frame and **outputs only those that reproduce the original failure**. A
"second chance" mode adds monitoring only to methods seen in an earlier crash, which is also adaptive
recording. Reproduced all crashes in its study (Javac-jsr308, SVNKit, Eclipse compiler, BST).
*Does not:* attach (the program is instrumented beforehand), handle external resources or concurrency, or
handle failures that are wrong results instead of exceptions.

**Carving and factoring.** `elbaum2009carving` (F), test factoring with mocked environment (`saff2005factoring`;
S), selective capture and replay (`orso2005scarpe`; S), PANKTI, RICK, TestGen, Modest (`darbord2025modest`; S
bibliographic data only), Unlogged.

**Without recorded state.** LIBRO (`kang2023libro`; A) writes reproducing tests from bug reports (33% of 750
Defects4J cases). Search-based crash reproduction (EvoCrash and Botsing `derakhshanfar2020botsing`; S) works
from stack traces; on JCrashPack's 200 crashes EvoCrash reproduced 43% (`soltani2020jcrashpack`; S).

**In-vivo testing** (`murphy2009invivo`; S) runs tests inside the deployed application on live state.

### Verdict: already done (confidence high)

Differences that remain are incremental: attach instead of pre-instrumentation, wrong-result failures chosen
by a user, and mocked crossings (RICK has mocks, ReCrash has the failure filter; we found none that reports
doing both on a live attached JVM).

## D. Checked explanations

*Conclusions ship with evidence that a small independent checker, with rules proven in a proof assistant,
can validate.*

**Explainable monitoring** (`lima2023mtl`; S; `lima2024mfotl`; P; `basin2022verimon`; S). A monitor emits, for
each verdict over an event trace, a proof tree; a checker **formally verified in Isabelle/HOL** certifies it,
and a GUI explains it. This is the same architecture: untrusted producer, verified checker, explanation as
certificate. It explains why a temporal-logic property holds or fails on a trace, not why a program misbehaves,
and it performs no interventions.

**Foundations.** Certifying algorithms (`mcconnell2011certifying`; S), verified checkers for them
(`alkassar2014framework`; S), proof-carrying code (`necula1997pcc`; S).

**Unverified cousins.** Several 2026 preprints pair LLM agents with proof-assistant checkers for other
domains (instruction auditing, action authorisation). We saw them only in search summaries and do not cite
them; check before claiming "first LLM agent with a verified checker".

We found no verified checker for fault localisation, root cause or failure explanation. Searches: web search
and arXiv API queries combining proof assistant, certificate, fault localisation, root cause, delta debugging.

### Verdict: appears new in this application (confidence medium-low)

The architecture is not new. The risk for the paper is that the claim being checked is too weak. A checker can
confirm "these replay records support this claim"; it cannot confirm that the recorder captured the truth, that
the replayer executed faithfully, or that a contrast is *the* cause. State the trusted base (JVM, recorder,
replayer, file format, the Java checker's conformance to the Bend model) and never call an explanation proven
when only its bookkeeping is. Confidence is medium-low because the search was short and terms vary.

## Comparison

`yes`, `no`, `part.` (partial), `?` (not established from what we read), `n/a`.

| Work | Attaches without restart | Records object state | Handles side effects | Replays in isolation | Creates new inputs | Adapts what it records | Checks its conclusions | Evaluated on which bugs |
|---|---|---|---|---|---|---|---|---|
| Arthas `tt` + MCP | yes | part. (references) | no | no | part. (manual, OGNL) | yes (user or agent) | no | none (tool) |
| BTrace 3 + MCP | yes | part. (what the probe reads) | n/a | no | no | yes (user or agent) | no | none (tool) |
| Lightrun | no (start-up agent) | part. (snapshots) | n/a | no | no | yes (user or agent) | no | none found |
| ReCrash | no | yes (partial copies) | no | yes (unit test) | no | part. (second chance) | part. (keeps reproducing tests) | real crashes, 4 programs |
| Elbaum DUTs | no | yes (pre and post) | ? | yes | no | no | part. (state diff) | SIR Siena, seeded faults |
| PANKTI | ? | yes (before, result) | no | yes | no | no | part. (run generated test) | no bug set; 3 apps |
| RICK | ? | yes (before, result, calls) | yes (mocks) | yes | no | no | part. (run generated test) | mutants; 3 apps |
| TestGen (Meta) | no (build-time) | yes (depth-limited) | ? | yes | no | ? | part. (reliability filtering) | industrial regressions |
| Unlogged | ? | yes | yes (mocks) | part. (in developer's process) | part. (manual) | ? | part. (response diff) | none found |
| Diffy | n/a (proxy) | no (responses) | part. | yes (separate instances) | no | no | part. (noise filtering) | none found |
| rr | no (from start) | yes (whole process) | yes (replays recorded I/O) | yes | no | no | exact replay | case experience |
| Parikshan | yes (container clone, S) | yes (whole container) | yes (output discarded) | yes | no | no | no | real service bugs (S) |
| Causal Testing | n/a | no | no | yes (tests) | **yes** | part. (traces) | by execution | Defects4J |
| Delta debugging on state | no | part. (memory graph) | no | no | **yes** (state) | yes | by execution | GCC case study |
| AID | no | no (predicates) | no | no | part. (fault injection) | yes (interventions) | by execution | 6 applications, synthetic |
| InspectCoder | no | part. (debugger) | no | no | **yes** (perturbs state) | yes (breakpoints) | by tests | BigCodeBench-R, LiveCodeBench-R |
| Debug2Fix | no | part. (debugger) | no | no | ? | yes (breakpoints) | by tests | GitBug-Java, SWE-bench-Live |
| Verified explanation monitor | n/a | no (event trace) | n/a | n/a | no | no | **yes, verified checker** | not a debugging study |

## The single most dangerous prior work

**RICK with PANKTI** (`tiwari2024rick`, `tiwari2022pankti`): open source, Java, journal-published, and already
the path record in production → mock the outside world → replay as a unit test → detect changes. It removes
the novelty of B and C and of the recording half of A. A submission must run it as a baseline or explain why it
cannot. For idea A alone, the sharper threat is Arthas with its MCP server.

## What is left

A claim that survives this review, to be tested and not assumed:

> Automatically generated small changes to deeply recorded live calls, replayed in isolation with explicit
> verdicts, let an agent reject wrong explanations of a failure that it would otherwise accept; and its
> accepted explanations carry evidence that an independent checker validates.

It stands or falls on two ablations: isolated neighbours against the same agent with live `tt`-style tools, and
against source reading alone. See [EVALUATION_IDEAS.md](EVALUATION_IDEAS.md).

## Explanations and failure conditions (added 2026-12-22)

| Work | Read | What it does | What it leaves open |
|---|---|---|---|
| FORECAST, Smytzek et al., arXiv 2611.30574, 23 Nov 2026 | abstract, introduction, approach in part | Infers a chain of discriminating conditions and data flows from passing and failing tests and adds it to the issue text. Resolved issues on SWE-bench Lite rise from 48.5 % to 70.9 % (Claude Haiku 4.5) over five agents | "Whether removing a cause would prevent the failure could only be established by experiments that alter the program state [93], which FORECAST does not perform." Takes a reproducing test as given. Python |
| Porbeck et al., "From Program Slices to Causal Clarity", EASE 2026 (arXiv 2604.18309) | abstract, introduction | Scores explanations by language models on six criteria. Better scores go with more successful repairs; badly rated explanations can do worse than none | Most criteria are judged by a language model, checked against human ratings |
| Alhazen, FSE 2020 | searched, not read in full | Learns a decision tree over grammar features and generates inputs that refine or refute it. Scores the tree by precision and accuracy, as predictor and as producer of failures | Inputs described by a grammar, runs of a whole program |
| Semantic Debugging (Avicenna), ESEC/FSE 2023 | abstract only | The same loop with logical predicates over input elements and a constraint solver | as above |
| Causal Testing (Holmes), ICSE 2020 | searched, not read in full | Three minimally different passing executions beside the failing one. 37 developers: 80 % to 86 % correct causes | Test inputs, not object graphs from a running program |
| AutoSD, EMSE 2024 | abstract only | A language model states hypotheses and tests them with a debugger | The model also judges what the experiment showed |

Consequences:

- **Not new:** refuting failure conditions with generated inputs; scoring a condition as a predictor;
  showing several minimal contrasts; giving an agent a computed diagnosis.
- **FORECAST names our experiment as the missing step**, and is the baseline to beat or to combine
  with. Its design (same agents with and without the diagnosis, a shuffled and a foreign diagnosis as
  controls) is the one to copy. It is Python and we are Java, so a direct comparison needs a port or a
  simplified reimplementation, and must say so.
- **Possibly new, together:** the failing call comes from a running program and not from a test; the
  condition ranges over its object graph; the author of the explanation does not judge the
  experiment; and the refutation can be checked by others.
- That group works on exactly this. Expect a follow-up; search again before submission.

## Checked changes (added 2026-12-22, expanded 2026-12-25)

For the two later directions in `DESIGN.md`: fixes checked against real calls, and the gate for agents' changes.
Section B above still holds: comparing two versions on recorded calls is **not** new.

| Work | Read | What it does | What it leaves open |
|---|---|---|---|
| Change contracts, Yi et al., ISSTA 2013 (`yi2013changecontracts`) | P, language and checking approach | Extends JML to relate the pre- and post-states of a method across versions and to state what is preserved. The tool checks change contracts with tests | This is close to our *permission*, which relates old and new behaviour for one change and requires the rest to stay equal. Our gate checks that relation on replayed call records and checks lasting contracts separately |
| Dynamic software updating, Jvolve, Subramanian et al., PLDI 2009 (`subramanian2009jvolve`), and Kitsune, Hayden et al., OOPSLA 2012 (`hayden2012kitsune`) | P, state transformation | Jvolve uses class and object transformers for Java. Kitsune generates code to traverse and transform old state in C from programmer-written specifications | This is the heap-layout and schema-evolution problem behind the pilot's Lower Wall. Both migrate live state for an update. Cross-version replay needs to map a recorded snapshot into the new layout and account for how the mapping affects the comparison |
| Regression verification, Godlin and Strichman, DAC 2009 (`godlin2009regression`) | A | Seeks to prove equivalence of closely related program versions | A proof of equivalence applies to the inputs covered by its assumptions. The gate compares individual calls and uses permissions where behaviour is intended to change |
| Safe regression test selection, Rothermel and Harrold, TOSEM 1997 (`rothermel1997selection`), and Ekstazi, Gligoric et al., ISSTA 2015 (`gligoric2015ekstazi`) | P, selection and safety | Rothermel and Harrold compare control-flow graphs to select tests that can exercise changes under stated assumptions. Ekstazi checks whether files a test depended on have changed | This gives a basis for filtering incomparable calls out of the gate when they cannot reach or otherwise depend on changed code. An incomplete replay may stop before that dependency can be determined |
| Poracle, Ismayilzada et al., TOSEM 2023 | abstract, introduction | The user adds a *preservation condition* to the failing test: where it holds, the old and the patched version must agree. Fuzzing looks for an input that breaks this and so rejects the patch | A person writes the condition. Inputs are fuzzed from one test, not taken from a running program |
| Kiro, "property-aware code evolution", Amazon, blog post, 19 Feb 2026 | in part | The agent writes the bug condition C and the postcondition P. *Fix*: C implies P. *Preservation*: outside C nothing changes. Both are tested as properties | Inputs are generated. The post reports no controlled evaluation of the kind we plan |
| Treude, "Review the Checks Instead of Code", arXiv 2612.01434, 1 Dec 2026 | in part | A position: people review changes to specifications and checks, and changes outside classes that were authorised before. States that no general automated method finds unspecified behaviour in a change | No tool and no measurements |
| Spec-Harness, arXiv 2604.00280 | abstract, introduction | Measures JML written by language models: 22.7 % of the specifications that verify have no postcondition at all | Verified specifications, not contracts checked on recorded calls |
| TellOnce, arXiv 2606.13174 | abstract | Turns corrections by the user into lasting rules for the agent, with checks where possible | Rules about preferences and process, not about the behaviour of the program |

Consequences:

- **Not new:** relating old and new behaviour in a change specification (Yi et al.); a condition that
  splits "must change" from "must not change" (Poracle, Kiro); replaying
  recorded calls on two versions (section B); reviewing checks and exceptions instead of code (Treude).
- **Poracle and Kiro are the baselines** for the decisive experiment. RICK is the one for recorded calls.
- **Possibly new, together:** every difference on real calls must be explained by a permission; contracts may
  not get weaker without a person; contracts must be able to fail; the evidence can be checked by others.
- This area moves by the week. Search again before submission.

## Attaching to a running JVM

- JDK 21 and later warn when an agent is loaded dynamically; JEP 451 (`jep451`; F) states that a future release
  will disallow it by default, after which the target must start with `-XX:+EnableDynamicAgentLoading`. Attach
  for monitoring (jcmd, JMX) is unaffected, and `-javaagent` at start-up stays.
- The feature lists of JDK 25, 26, 27 and the JEPs proposed for JDK 28 (page dated 2026-12-03) contain no JEP
  that changes the default (D). A follow-up draft, "Disallow the Dynamic Loading of Agents by Default"
  (JDK-8388877), appeared in search results; the bug tracker refused our request, so its state is unverified (S).
- Consequence: "attach without restart" holds today with a warning, and in future only where the owner opted in
  at start-up. Say so in the paper and the UI. BTrace's README already gives this advice.

## Not accessed

- Full text: Modest (SANER 2025; HAL blocked by a bot check), jRapture, SCARPE, in-vivo testing (ICST 2009),
  Parikshan paper and thesis, test factoring, DiffGen, EvoSuiteR, Mx, Cleve and Zeller 2005, McConnell et al.,
  Alkassar et al., Necula, JCrashPack. These rest on metadata and secondary descriptions.
- Groucho (in-vivo testing), Chaperon and Chronon: no primary source found or read; not cited.
- JDK-8388877 (HTTP 403). Commercial internals of Lightrun, Rookout and Speedscale: vendor pages only or not
  opened; Rookout not examined.
- No tool was installed or run. Every statement about behaviour comes from text.
