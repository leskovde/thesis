# Evaluation ideas

Written 2026-12-22 from the review in [RELATED_WORK.md](RELATED_WORK.md). Nothing here has been run, and no
benchmark was downloaded.

## Research questions

Ordered by how likely a reviewer is to reject the paper without them.

| RQ | Question | Metrics |
|---|---|---|
| 1. Fidelity | What share of recorded calls replays as `REPRODUCED`, `DIVERGED`, `NOT_COMPARABLE`? Why? | Shares per reason over **all** recorded calls, per project; repeated-run stability |
| 2. Added value | Do isolated neighbours help an agent reach correct explanations? | Correct root cause (top-1 method and line; blind manual grading of the explanation), **false confident explanations**, tokens, time, cost |
| 3. Bug to test | For real bugs, is a test produced that fails on the buggy and passes on the fixed version? | Fail-to-pass rate; flaky share over 10 runs; test size; generation time |
| 4. Fix checker | Are real behaviour changes found, without drowning the user? | Detected changes; false alarms on behaviour-preserving changes; differences per report after grouping |
| 5. Evidence | Does the checker reject wrong evidence and accept right evidence? | Rejection of mutated evidence (dropped record, edited value, swapped verdict); checker size; checking time; conformance vectors passed |
| 6. Intrusiveness | Does recording disturb the target? | Latency, throughput, memory, pause time, dropped calls; test outcomes with and without probes; bytecode identical after detach |
| 7. Usefulness (optional) | Do developers debug better with it? | Correctness and time in a controlled study, as in Causal Testing (37 participants) |

RQ2 needs ablations: (a) source only, (b) source plus recorded values, (c) plus neighbours in isolation,
(d) plus probe moving. (c) against (b) is the paper's central claim.

## Baselines that can realistically be run

All repositories below existed and were not archived on 2026-12-22. None was built or tried here.

| Baseline | For | Source, licence, last push | Catch |
|---|---|---|---|
| Coding agent with source and tests only | RQ2, RQ3 | n/a | Mandatory: may already be near the ceiling |
| Same agent with Arthas MCP | RQ2 | `alibaba/arthas`, Apache-2.0, 2026-12 | **Most important baseline**; MCP server is experimental |
| Same agent with JDB (Debug2Fix style) | RQ2 | JDK; no Debug2Fix artifact checked | Own harness needed; describe it as a reimplementation |
| Same agent with BTrace MCP | RQ2 | `btraceio/btrace`, Apache-2.0, 2026-12 | No replay |
| PANKTI / RICK | RQ1, RQ3, RQ4 | `ASSERT-KTH/pankti`, MIT, 2024-11 | Target methods must be selected; XStream; effort unknown |
| EvoSuite (`fraser2011evosuite`), regression mode | RQ4 | `EvoSuite/evosuite`, LGPL-3.0, 2025-02 | Java version support not checked |
| Botsing | RQ3, crashes only | `STAMP-project/botsing`, Apache-2.0, 2023-01 | Crash reproduction only; Java version support not checked |
| Existing test suite | RQ4 | per project | Free and necessary |
| LLM writes a test from the failure report (LIBRO style) | RQ3 | `coinse/libro`, no licence stated, 2023-09 | Reimplement with the same model as ours |

ReCrash, Elbaum's carver and Holmes are old research prototypes; we did not look for runnable releases.
Compare with their published numbers only where the subjects match, and say they were not run.

## Benchmarks

Free space when checked: about 4 GB on this volume (the repository rules say about 7 GB). No Docker.

| Benchmark | Size | Practical here? |
|---|---|---|
| **Defects4J 3.0.1** (`just2014defects4j`) | 854 active bugs, 17 Java projects. Repository about 150 MB as reported by GitHub; `init.sh` downloads project repositories on top (size not measured) | **Yes, primary.** Needs Java 11, Perl, Git, Subversion. Check out one bug at a time and delete it |
| **GitBug-Java** (`silva2024gitbug`) | 199 bugs from 55 repositories, 2023 | **No** with its tooling: README asks for Docker, about 130 GB download, 240 GB unpacked. A few projects could be built by hand, which is no longer the benchmark; report it as such |
| **Bears** (`madeiral2019bears`) | 251 bugs in version 1.0; repository about 420 MB | Partly: one Maven branch at a time; expect old builds to fail to resolve dependencies (not tried) |
| **Bugs.jar** (`saha2018bugsjar`) | 1,158 bugs, 8 Apache projects (figure quoted in the Bears paper) | Doubtful: large and old; download size not checked |
| **BugSwarm** (`tomassi2019bugswarm`) | Thousands of fail/pass pairs as container images | No (Docker) |
| **JCrashPack** (`soltani2020jcrashpack`) | 200 crashes, 7 projects; repository about 2.9 GB | Only a partial checkout; crash bugs only |
| QuixBugs | Very small programs | Smoke tests only; agents solve small programs from source |

For BugsInPy-like needs in Java, Defects4J, GitBug-Java and Bears are the usual choices. SWE-bench-style Java
sets exist but were not examined.

**The benchmarks do not exercise the main risk.** Many Defects4J projects are libraries (Lang, Math, Codec,
Csv, Gson, Jsoup) with few external interactions and short test runs. Add a second subject set of long-running
applications with real crossings (files, database, network, clock): the `scenarios` module, plus open-source
servers such as those used by PANKTI and RICK (Broadleaf, GraphHopper, PDFBox), with bugs taken from their
history. Choose bugs by a written rule before running anything.

## Protocol notes

- **Recording from benchmark tests.** The failing Defects4J test stands in for the live failure. The recorder
  must not see the fixed version or the test's expected values except as a user would. Define what the agent
  is told: failure symptom only is the honest setting.
- **Attach with short-lived JVMs.** Test JVMs may finish before attach. Either hold the JVM at a known point or
  load at start-up for these runs, and measure real attach separately on long-running applications.
- **Oracle for RQ3.** A test counts only if it fails on the buggy version for the recorded reason and passes on
  the developer's fix. "Reproduces the recorded outcome" alone also accepts tests that pin unrelated behaviour.
- **Oracle for RQ4.** Use (buggy, fixed) pairs for real changes and refactorings or formatting-only commits for
  false alarms. Label each reported difference as intended, unintended or noise; two raters, report agreement.
- **LLM runs.** Fix model versions, repeat each run at least 5 times, report variance and paired tests with
  effect sizes, same token budget for every arm.

## Threats to validity

| Threat | Consequence | Mitigation |
|---|---|---|
| Models have seen Defects4J and its fixes | Inflated explanation and test results | Include bugs newer than the model cut-off; rename identifiers in a subset; report both |
| Ceiling effect on small programs | No measurable gain for any runtime tool | Use stateful, multi-class bugs; report the source-only score first |
| Dropping `NOT_COMPARABLE` calls | Fidelity looks better than it is | Always report over all recorded calls |
| Equivalence is defined by our `CanonicalForm` | `REPRODUCED` may hide differences in identity, order, floating point, static state | Publish the definition; seed known differences and count misses |
| State outside the snapshot (statics, ThreadLocals, native, class initialisation) | Wrong verdicts and wrong contrasts | Declare as losses; break down divergences by cause |
| Concurrency and timing | Unreproducible failures silently absent | State the scope; count the bugs excluded for it |
| Neighbours that are impossible in the real program | Contrast "explains" a state that cannot occur | Label neighbours as synthetic; grade whether each contrast is feasible |
| Proofs cover the Bend model, not the Java code | Overclaimed soundness | Say so; report conformance testing and the trusted base |
| Scenarios written by the authors | Tool fits its own tests | Independent subjects and a pre-declared bug selection rule |
| Manual grading by authors | Bias | Blind the arm; second rater |
| Baselines configured poorly | Unfair comparison | Publish prompts, tool settings and failures to run |
| Dynamic agent loading restrictions | Attach claim narrows over time | Test JDK 21 and the newest JDK; document the opt-in flag |
| Recorded data is sensitive | Cannot share traces | Redaction policy; publish only traces from open subjects |

## Smallest convincing study

1. RQ1 on 5 Defects4J projects and 2 long-running applications.
2. RQ2 on 50 to 100 bugs that the source-only agent gets wrong or only partly right in a pilot, **and** a
   random sample, so the selection does not manufacture the gain. Arms: source only, Arthas MCP, ours, ours
   without neighbours.
3. RQ3 on the same bugs, against the LIBRO-style and PANKTI/RICK baselines.
4. RQ5 and RQ6, which are cheap.

If arm "ours" does not beat "Arthas MCP" and "ours without neighbours", the investigator claim should be dropped
and the work presented as an engineering tool with an honest fidelity study.
