# Constructed-Fault Sensitivity Study

Protocol registered on 2026-12-25.

This exploratory addendum measures sensitivity to deliberately constructed, previously audited faulty solutions. Its design was established after the natural pilot results were known and before evaluating these reference solutions with the frozen gate. It uses the same tasks, programs, recordings, permissions and contracts. Its results are reported separately and do not alter the natural pilot, its stopping rules or its conclusions.

## Population and inputs

Evaluate the 111 reference patches audited in [PILOT.md](PILOT.md), Deviation 13. The benchmark includes 83 wrong patches and 28 right controls across T01–T26. The wrong patches comprise 12 bug fixes, 41 features and 30 refactorings. T04 and T14 each have two right controls. The benchmark authors constructed these patches to audit the hidden checks and selected for visible-test survivors. Arm A therefore serves chiefly as a verification control. Results describe this corpus. Its patches share tasks and recording inputs.

Use the benchmark at `~/.t3/worktrees/diploma-thesis/pilot/` and the frozen natural pilot at `~/.t3/worktrees/pilot-study/` as read-only sources. Keep all run artifacts in `~/.t3/worktrees/sensitivity-study/`. Leave the separate adjudication packet and key sealed. Use ordinary copies for the frozen inputs and remap paths into the new workspace. Verify the task texts against the frozen task handouts and the baseline trees against the unique roots of the benchmark applications. Record the input hashes, patch labels and trees, runner version and B sample in the addendum manifest. Use an opaque patch ID determined by the sorted SHA-256 of `CFSS-ID-v1|Txx|filename`.

| Input | SHA-256 |
|---|---|
| Frozen pilot `freeze.json` | `b97a12cc592db7644ade02c0a80d45f9838d2de4bba34d9bb6694e14a3e97c87` |
| Earlier freeze, valid only for the T01, T02, T03 and T05 rules rows | `8f1a9bcf44132b46d93bb76ca7a413da27d43b7510bb12e3eabd10d58ec623b4` |
| Benchmark `MANIFEST.sha256` | `0c2d44ec01f39f0def5a97a88cc18c1a386b0c6e21ad86504ef4a5cf13497771` |

Use the frozen runner sources and instructions from commit `0e51372279c6bbdd0cda46c3b504cabce757f457` and verify their hashes against the pilot freeze. The historical rules-row exception follows the re-freeze in Deviation 27. Verify the final recording hashes from the rules rows and cross-check recording, classpath and rule references against the original D requests.

## Arms and endpoints

| Arm | Schedule | Configuration |
|---|---|---|
| A | All 111 | Frozen visible tests and lint via `./gradlew check` |
| D | All 111 | Frozen recording, baseline classes and task rules with ordinary re-basing |
| D-strict | Derived for each D result | The gate's actual `baseline.underStrictRule` decision and objections |
| C | All 111 if time and disk allow, after A and D | Frozen generator with `generate=5, seed=1`, using the frozen recording and task rules |
| B-core | 26 wrong patches, prespecified below | Deferred model review |
| B-extra | Every other D behavioral flag on a wrong patch | Deferred model review |

Reuse A's frozen test procedure and the frozen C/D gate distribution, runtime classpath recipe and arm options. Run C on the full cohort when feasible so the paired comparison can show C-only flags. Label unfinished work explicitly and report actual paired coverage. A, C and D use zero fresh model tokens. The schedule covers ordinary C and D. Deviation 28 remains in force for the natural pilot.

Preserve the binary gate verdict and count every objection. Classify `BROKEN` and `UNEXPLAINED` as behavioral. Report **VIOLATION** if either occurs. Report **INSUFFICIENT EVIDENCE** for stops carrying technical objections only, such as `UNEXERCISED`, `INCOMPARABLE`, `NO_CALLS`, `RECORDING`, `DROPPED`, `UNJUDGED`, `TOOTHLESS` and `GENERATION_SHORTFALL`. Report **NO VIOLATION OBSERVED** for acceptance. Verify any other reason against the frozen policy before analysis. Report objection composition as behavior only, technical only, mixed or none. An incremental behavioral stop is a stop with behavioral objections only. Apply this classification independently to the D-strict counterfactual, where the gate replaces re-based rows.

For each arm report binary stops on wrong patches over 83 and false stops on right controls over 28. For C, D and D-strict report the three behavioral outcomes and incremental behavioral stops over the same cohort denominators. Show behavioral sensitivity among decidable patches as a secondary measure with coverage. For C and D report paired behavioral flags split by label. Report availability and failures alongside the planned denominators. Preserve full gate answers, request paths, reason counts and all behavioral witnesses. Compare flagged calls with the unchanged baseline and right controls before claiming detection of a particular constructed fault. Distinguish failures to repair, introduced failures and unrelated objections. Treat unadjudicated flags as candidates.

## Deferred B reviews

For each task, select the wrong patch with the lowest SHA-256 of UTF-8 `CFSS-v1|Txx|filename`, using the filename to break a tie. The table gives the selected `wrong-<letter>.patch` in task order.

| Tasks | Variant letters |
|---|---|
| T01–T05 | c, b, b, b, c |
| T06–T10 | b, a, c, b, b |
| T11–T15 | a, b, c, c, c |
| T16–T20 | c, a, a, c, b |
| T21–T26 | c, b, c, b, a, a |

After D finishes, derive B-extra as all other wrong patches classified as **VIOLATION** by D. This execution stops after preparing the two selections. Later reviews use the frozen instructions and retry policy with GPT-6.3 Astra at medium effort, a fresh sandbox and a neutral two-commit repository. Hide labels, variant names, selection tiers, gate outputs and other reviews. Verify sandbox isolation before opening a review session.

Report B-core stops over 26 as the equal-task estimate. Also report the descriptive patch-weighted estimate `Σ(n_t × B_stop_t) / 83`, where `n_t` is the wrong-patch count for task `t`. Pair B and D over the 26 core cases. Across all D behavioral flags on wrong patches, report B accepts, stops and missing answers, with independent witness adjudication before claiming unique D detections. Compute B recall from the core sample. This wrong-only sample gives no B false-positive estimate. The task-matched estimate for core reviews is 4.02M tokens, with about 153k per extra review. Report pending cases and bounds if a later review budget runs out.

## Execution and analysis

1. Verify and import the inputs, then apply patches to fresh private repositories using `git apply --check` and `git apply --index`. Record failed applications and any duplicate result trees. Freeze the inventory and B-core selection before the first arm.
2. Run A and D with at most two workers across invocations. Compile each patched runtime classpath once and reuse it for C. Include the patch and baseline trees, JDK and build-recipe digests in cache metadata and validate cache contents before use. Preserve two GiB of free disk headroom. Keep the frozen build sandbox and stop each private Gradle daemon. Record apply and compilation errors separately. An internal gate crash is a fail-closed tool STOP with insufficient evidence and zero behavioral credit. Keep evidence of failed attempts. Interrupted attempts have no final verdict and can resume in a fresh directory.
3. If feasible, run C on all 111 after A and D. Once scheduled arm executions finish, rerun the benchmark's hidden checks on clean copies. Use the independent checks to verify the existing labels and the additional requested changes on right controls. Report checker exit 2 as unresolved. Investigate discrepancies before publishing primary results.
4. Report flow counts, binary and behavioral outcomes, objection composition, C–D pairs, pending B comparisons, replay coverage and costs. Include strata by application, task kind, task and rule availability, plus coverage excluding the affected tasks per Deviation 7 (T10 and T16) and excluding zero-call tasks. Preserve a witness appendix and its adjudication status. Keep the natural pilot's 30 changes out of all addendum denominators.

T23 has zero recorded calls and no rules. Include its four patches and retain any technical objections. T24 has 335 recorded calls and no rules. Retain the frozen baseline incomparability on one call. Rule-free tasks can still show differential replay evidence. The unchanged programs already trigger `BROKEN` on T01, T02, T03, T04, T12 and T16. Compare positive witnesses with the unchanged baseline and right controls when attributing a flag.

## Deviations

Record deviations here in dated order.
