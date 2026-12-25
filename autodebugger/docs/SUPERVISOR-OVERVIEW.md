# Project Overview: Where Auto-Debugger Is Headed and Why

*Prepared for thesis supervision — 2026-12-25.*

---

## 1. Why We Pivoted Away from the Earlier Paper Draft

Our earlier draft (*Infrastructure for Debugging*) centered on attaching to a running Java application, recording method calls and object graphs, replaying them differentially against a fix, and generating standalone unit tests from live failures.

Before building a full evaluation around those claims, we conducted a systematic literature and tooling audit ([RELATED_WORK.md](RELATED_WORK.md)). It showed that those core claims are already covered by published research and shipping tools:

- **Live JVM attach & agent-driven probing:** **Arthas** (`tt` + MCP server), **BTrace 3** (+ MCP server), and **Lightrun** already let humans and AI agents attach to a running JVM, place/move probes without restart, and inspect or re-invoke methods.
- **Production capture → mocked replay → regression tests:** **PANKTI** (Tiwari et al., 2022), **RICK** (Tiwari et al., 2024), **Elbaum et al.** (differential unit tests, 2006/2009), **ReCrash** (2008), **TestGen at Meta** (2024), **Unlogged**, and **AREX** already record live Java calls, mock collaborators, and generate or replay regression checks.
- **LLM debugging on small programs:** Recent work (Daxerer et al., 2026) shows frontier LLMs already localize 96.7–99.9% of seeded faults in small programs from source alone, making toy debugging benchmarks unconvincing.

Continuing to pitch "live attach + record/replay + test generation" as our contribution would have been rejected on novelty.

---

## 2. What We Built Instead

We narrowed our engineering and research focus to the technical pieces that *did* appear under-explored and practically important for AI-assisted software maintenance:

1. **Dependency-sensitive isolated replay ("gaps matter only when touched"):** A JVM bytecode agent attaches without restart and captures deep heap snapshots, static state, and I/O crossings. Incomplete/opaque objects (open files, sockets, threads, unexpanded subgraphs) are represented as explicit *gaps*; replay stops as `NOT_COMPARABLE` **only if** the replayed execution actually reads a gap.
2. **Handling real-world replay obstacles:** Concurrent-disturbance re-basing (replaying twice on the old version to distinguish nondeterministic concurrency noise from real regressions), immutable JDK collection iteration-order reconstruction, added-field tracking (stopping only when a newly added field is read before being written on a recorded object), compiler-generated record bytecode recognition, and in-memory output-sink stand-ins for log writers.
3. **Independently checkable evidence:** Replay conclusions ship with a self-contained evidence artifact verified by a small independent checker whose core rules are modeled and proven in Bend (`proofs/`), tied to the Java implementation by conformance tests.

We then tested this engine in its most ambitious practical framing: a **sound, fail-closed behavioral merge gate** for AI-authored changes to running Java services. An independent LLM reads the maintenance task and old code (never the patch) and writes Java **contracts** (invariants) and **permissions** (narrowly scoped allowed differences). The gate accepts a patch only if every changed method is exercised, every recorded call is soundly comparable, and every behavioral difference is permitted.

---

## 3. What Our Pre-Registered Pilot & Open-Source Probe Showed

To avoid confirmation bias, we wrote a prospective protocol with explicit falsification ("drop the gate") criteria before any tasks or patches existed ([PILOT.md](PILOT.md)), blinded the task/hidden-check writer from gate development, audited the hidden checks with two additional models (against 28 right and 83 wrong reference solutions), froze the tool cryptographically, and ran a four-arm comparison over **30 maintenance changes** (bug fixes, features, and refactorings across 4 stateful Java applications, authored in rotation by GPT-6.3 Astra, Claude Sonnet 5.6, and Claude Haiku 5.5):

- **Arm A:** Visible tests and lint
- **Arm B:** Independent AI code reviewer (can read the repo, write/run tests, and start the service)
- **Arm C / C-throws:** Independent contracts + generated calls (mutating ≤ 5 recorded seeds)
- **Arm D / D-strict:** Independent contracts + live recorded calls (with and without disturbed-call re-basing)

### Headline empirical findings (30 changes: 29 right, 1 wrong)

| Arm | Wrong accepted | Right stopped | Shown calls that decided | Wall time |
|---|---:|---:|---:|---:|
| **A** (visible tests & lint) | 1 / 1 | 0 / 29 | — | 7.8 min |
| **B** (AI reviewer) | **0 / 1** (behavioral catch) | **6 / 29** | — | 20.2 min |
| **C / C-throws** (generated) | 0 / 1 (technical stop) | **21 / 29** | 0 / 14 | 130–134 min |
| **D** (recorded, re-based) | 0 / 1 (technical stop) | **24 / 29 (82.8%)** | **0 / 19** | 119.8 min |

1. **The engineering held up, but the fail-closed gate failed decisively:** Across 150 primary runs there were **0 tool crashes** and **0 dropped calls**, yet Arm D tripped our pre-registered drop rule (>50% false stops on right changes) by stopping **24 of 29 right changes** (and 23 of 26 completed right changes).
2. **Technical vetoes completely masked the behavioral oracle:** A 2-line classifier — `if UNEXERCISED or INCOMPARABLE: STOP else: ACCEPT` — reproduces **all 30 binary decisions** of Arm D. Contracts, permissions, and behavioral diffs contributed **zero incremental decisions**. Of D's 24 false stops, **22 (91.7%) were purely technical** (0 contract violations).
3. **The "Two-Wall Pincer" at service boundaries:**
   - *Upper Wall:* Probing high at service entry points hits I/O, JDBC, HTTP internals, `Cleaner`, and runtime-generated bytecode — yielding **0% comparable calls** on 8 of 12 pilot service methods.
   - *Lower Wall:* Dropping down to pure inner methods recovers 100% same-version comparability, but triggers `UNEXERCISED` on outer-layer changes (`20 / 30` changes), heap-layout/schema-evolution stops whenever a patch adds/removes/renames fields (`12 / 19` shown calls), and false diffs on private cache state.
4. **Scaling paradox (*"When More Evidence Prevents Merging"*):** Across 50,392 final recorded calls, only **5** were incomparable — yet under a zero-tolerance universal veto (`P(stop) = 1 - (1 - p)^n`), a single incomparable call (`1 / 333`) vetoed entire changes. Adding more recorded evidence actively *reduced* decision availability.
5. **Corroboration on a real open-source Java service (GraphHopper 11.1):** Attaching our frozen recorder to a live GraphHopper HTTP routing server (80 Monaco routes, 240 calls, 0 dropped) reproduced the exact same boundary split: **`PathDetailsBuilderFactory#createPathDetailsBuilders` achieved 80/80 strict `ACCEPT`**, whereas `GraphHopper#route` and `DefaultWeightingFactory#createWeighting` had `0/80` comparable calls due to an interface method-handle crossing (`RoutingCHGraph.close()`) and runtime-generated Janino classes.
6. **Direct AI review outperformed the standalone gate:** Arm B took ~6× less wall time (20 min vs. 120 min), stopped far fewer right changes (6/29 vs. 24/29), and caught the 1 real bug (a midnight concurrency race) on behavior — a bug class single-call isolated replay cannot structurally observe.

---

## 4. Where the Project Is Headed Next (Path to a Publishable Paper & Strong Thesis)

We independently solicited PC-reviewer-style critiques of these findings. The consensus is clear: **as-is, the work is already a strong foundation for an MSc thesis, but not yet ready for a top-tier main-track venue** because (a) with only 1 wrong change out of 30, defect-detection power (sensitivity) is unmeasured, (b) policy brittleness is not yet separated from fundamental replay walls, and (c) external open-source evaluation is so far same-version only.

To close those gaps and arrive at a genuinely publishable paper, we are executing a focused three-stage plan:

### Stage 1 — Diagnostic Closure & Sensitivity Measurement (Immediate, frozen gate)
1. **Segregated sensitivity study on our 83 wrong + 28 right reference solutions:** Evaluate A, B, C, and D on the audited wrong implementations already created during task validation (explicitly labeled as constructed faults, separate from the natural pilot) to measure true behavioral bug-detection power.
2. **Engineering-vs.-intrinsic stop taxonomy & evidence-volume curves:** Quantify how much of the 82.8% false-stop rate comes from fixable policy strictness (e.g., 1/333 incomparable vetoing an entire change) versus fundamental architectural walls (I/O boundaries, schema evolution), and measure decision availability vs. defect detection as recording size grows from 1 to 1,000 calls.
3. **Blind human adjudication & related-work completion:** Adjudicate Arm B's 6 stops and D's 2 `UNEXPLAINED` diffs blind to arm, and expand `RELATED_WORK.md` to cover *change contracts* (Yi et al.), dynamic software updating state transfer, regression verification, and safe regression test selection.

### Stage 2 — Cross-Version Open-Source Validation
- Evaluate our tool on actual historical parent-vs-child commits (plus controlled faulty variants) in **GraphHopper 11.1** (`84fa528`, `735de7a`) and survey 3–5 additional open-source Java repositories using their integration tests as workloads to establish external validity for the Two-Wall Pincer.

### Stage 3 — Target Publication Framing
Depending on what Stage 1's sensitivity study shows about the behavioral oracle underneath the technical stops, we have two clean publication targets:

1. **Empirical / Negative-Results Paper (short / NIER / empirical track):**
   *"When More Evidence Prevents Merging: The Limits of Fail-Closed Behavioral Replay for AI-Authored Java Changes"* — presenting the prospective pilot, the Two-Wall Pincer, the evidence-volume scaling paradox, the 83-fault sensitivity analysis, and multi-repo open-source evidence.
2. **Technical / Systems Paper (main-track target):**
   Reframing `autodebugger` from a binary fail-closed merge gate into a **3-valued selective evidence provider** (`VIOLATION` / `NO VIOLATION OBSERVED` / `INSUFFICIENT EVIDENCE`) that supplies deep-state replay witnesses **to an AI reviewer** (`B + replay` vs. `B` alone), backed by **dependency-sensitive replay from partial snapshots**, **relevance filtering** (safe test selection), **diff-directed probing**, and **cross-version state mapping**.

Either path rests on the exact same disciplined empirical foundation we have now built — and once Stage 1 and Stage 2 are complete, we will have concrete numbers to decide which paper framing to submit and to finalize the thesis narrative.
