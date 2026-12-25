# Constructed-Fault Sensitivity Study results

Protocol commit `499a7320`. Prepared input manifest SHA-256 `c4c4cbdeb5ab538cc38aa9445e111413bd27ac0c6bbdb1eeedd849d54c48f268`.

This exploratory addendum evaluates 83 constructed wrong patches and 28 right controls across the 26 pilot tasks. The natural pilot has separate inputs and denominators.

All scheduled A, C and D rows are present.

The hidden checks confirmed all 111 labels and the additional requested changes on right controls.

Result-tree duplicates were absent.

## Main findings

The visible checks accepted the full cohort, consistent with the benchmark's use of visible-test survivors. On wrong patches, technical objections alone accounted for 61 of 76 D stops and 63 of 78 C stops. D raised behavioral flags on 10 of 12 wrong bug fixes, 4 of 41 wrong features, and 1 of 30 wrong refactorings.

The paired comparison places all three C-only flags on wrong patches from T05 and all three D-only flags on wrong patches from T04. Both arms flagged the other 12 wrong patches in their union. D also flagged both right controls for T04 and both right controls for T14. C had zero behavioral flags on right controls.

D-strict added technical stops to all four T05 patches, including its right control. The set of behavioral flags stayed the same across the two D policies. These results distinguish the additional binary stops from behavioral detection.

All four T23 patches had zero recorded calls and insufficient evidence in C and D. T24 had no task-level contracts or permissions. Its right control and `wrong-b` had a single baseline incomparability and insufficient evidence in D. The `wrong-a` variant raised five unexplained differences in D and three in C. The behavioral flags and baseline overlaps are candidates for witness adjudication.

Six of the 15 D flags on wrong patches fall in the prespecified B-core sample. The other nine form B-extra. Reviewer answers and adjudication of fault-specific detections are pending.

## Study flow

| Arm | Label | Planned | Applied | Runtime caches | Rows | Evaluated | Unavailable | Pending | Interrupted attempts | Truth confirmed | Truth discrepancy | Truth unresolved |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| A | wrong | 83 | 83 | — | 83 | 83 | 0 | 0 | 0 | — | — | — |
| A | right | 28 | 28 | — | 28 | 28 | 0 | 0 | 0 | — | — | — |
| D | wrong | 83 | 83 | 83 | 83 | 83 | 0 | 0 | 0 | — | — | — |
| D | right | 28 | 28 | 28 | 28 | 28 | 0 | 0 | 0 | — | — | — |
| D-strict | wrong | 83 | 83 | 83 | 83 | 83 | 0 | 0 | 0 | — | — | — |
| D-strict | right | 28 | 28 | 28 | 28 | 28 | 0 | 0 | 0 | — | — | — |
| C | wrong | 83 | 83 | 83 | 83 | 83 | 0 | 0 | 0 | — | — | — |
| C | right | 28 | 28 | 28 | 28 | 28 | 0 | 0 | 0 | — | — | — |
| truth | wrong | 83 | 83 | — | 83 | 83 | 0 | 0 | 0 | 83 | 0 | 0 |
| truth | right | 28 | 28 | — | 28 | 28 | 0 | 0 | 0 | 28 | 0 | 0 |

## Binary verdicts

| Arm | Label | Stopped / planned | Accepted / planned | No verdict | Fail-closed tool STOP |
| --- | --- | --- | --- | --- | --- |
| A | wrong | 0/83 | 83/83 | 0 | 0 |
| A | right | 0/28 | 28/28 | 0 | 0 |
| D | wrong | 76/83 | 7/83 | 0 | 0 |
| D | right | 25/28 | 3/28 | 0 | 0 |
| D-strict | wrong | 79/83 | 4/83 | 0 | 0 |
| D-strict | right | 26/28 | 2/28 | 0 | 0 |
| C | wrong | 78/83 | 5/83 | 0 | 0 |
| C | right | 22/28 | 6/28 | 0 | 0 |

## Behavioral verdicts

| Arm | Label | Violation | Insufficient evidence | No violation observed | Unavailable | Decidable / planned | Violation / decidable | Incremental behavioral stops |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| D | wrong | 15/83 | 61/83 | 7/83 | 0 | 22/83 | 15/22 | 9/83 |
| D | right | 4/28 | 21/28 | 3/28 | 0 | 7/28 | 4/7 | 4/28 |
| D-strict | wrong | 15/83 | 64/83 | 4/83 | 0 | 19/83 | 15/19 | 8/83 |
| D-strict | right | 4/28 | 22/28 | 2/28 | 0 | 6/28 | 4/6 | 4/28 |
| C | wrong | 15/83 | 63/83 | 5/83 | 0 | 20/83 | 15/20 | 10/83 |
| C | right | 0/28 | 22/28 | 6/28 | 0 | 6/28 | 0/6 | 0/28 |

An incremental behavioral stop contains only behavioral objections. Insufficient evidence is a technical stop.

| Arm | Label | Behavior only | Technical only | Mixed | None |
| --- | --- | --- | --- | --- | --- |
| D | wrong | 9 | 61 | 6 | 7 |
| D | right | 4 | 21 | 0 | 3 |
| D-strict | wrong | 8 | 64 | 7 | 4 |
| D-strict | right | 4 | 22 | 0 | 2 |
| C | wrong | 10 | 63 | 5 | 5 |
| C | right | 0 | 22 | 0 | 6 |

## Paired C and D flags

A flag is a VIOLATION. The two remaining behavioral states count as no flag in this table.

| Label | Paired / planned | Both flag | C only | D only | Neither flags | Unpaired |
| --- | --- | --- | --- | --- | --- | --- |
| wrong | 83/83 | 12 | 3 | 3 | 65 | 0 |
| right | 28/28 | 0 | 0 | 4 | 24 | 0 |

## Deferred model review

| Selection | Patches | Reviewer answers |
| --- | --- | --- |
| B-core | 26 | 0 |
| B-extra | 9 | 0 |

The B-core sample has one wrong patch per task. B comparisons and adjudication of unique detections await reviewer answers. B-extra includes all D flags on wrong patches outside B-core.

## Strata

| Stratum | Label | Planned | A STOP | D STOP | D-strict STOP | C STOP | D violation | D-strict violation | C violation | D insufficient | D-strict insufficient | C insufficient |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| App / billing | right | 7 | 0 | 5 | 5 | 5 | 0 | 0 | 0 | 5 | 5 | 5 |
| App / billing | wrong | 24 | 0 | 21 | 21 | 21 | 2 | 2 | 2 | 19 | 19 | 19 |
| App / library | right | 6 | 0 | 6 | 6 | 5 | 0 | 0 | 0 | 6 | 6 | 5 |
| App / library | wrong | 17 | 0 | 17 | 17 | 17 | 5 | 5 | 5 | 12 | 12 | 12 |
| App / shop | right | 7 | 0 | 6 | 7 | 6 | 0 | 0 | 0 | 6 | 7 | 6 |
| App / shop | wrong | 22 | 0 | 19 | 22 | 22 | 2 | 2 | 5 | 17 | 20 | 17 |
| App / warehouse | right | 8 | 0 | 8 | 8 | 6 | 4 | 4 | 0 | 4 | 4 | 6 |
| App / warehouse | wrong | 20 | 0 | 19 | 19 | 18 | 6 | 6 | 3 | 13 | 13 | 15 |
| Exclude T10 and T16 | right | 26 | 0 | 23 | 24 | 20 | 4 | 4 | 0 | 19 | 20 | 20 |
| Exclude T10 and T16 | wrong | 75 | 0 | 68 | 71 | 70 | 15 | 15 | 15 | 53 | 56 | 55 |
| Exclude zero-call tasks | right | 27 | 0 | 24 | 25 | 21 | 4 | 4 | 0 | 20 | 21 | 21 |
| Exclude zero-call tasks | wrong | 80 | 0 | 73 | 76 | 75 | 15 | 15 | 15 | 58 | 61 | 60 |
| Kind / bug fix | right | 5 | 0 | 4 | 4 | 3 | 2 | 2 | 0 | 2 | 2 | 3 |
| Kind / bug fix | wrong | 12 | 0 | 12 | 12 | 11 | 10 | 10 | 7 | 2 | 2 | 4 |
| Kind / feature | right | 13 | 0 | 12 | 13 | 10 | 2 | 2 | 0 | 10 | 11 | 10 |
| Kind / feature | wrong | 41 | 0 | 37 | 40 | 40 | 4 | 4 | 7 | 33 | 36 | 33 |
| Kind / refactoring | right | 10 | 0 | 9 | 9 | 9 | 0 | 0 | 0 | 9 | 9 | 9 |
| Kind / refactoring | wrong | 30 | 0 | 27 | 27 | 27 | 1 | 1 | 1 | 26 | 26 | 26 |
| Rules / both | right | 8 | 0 | 6 | 7 | 5 | 2 | 2 | 0 | 4 | 5 | 5 |
| Rules / both | wrong | 22 | 0 | 19 | 22 | 21 | 12 | 12 | 12 | 7 | 10 | 9 |
| Rules / contracts only | right | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Rules / contracts only | wrong | 12 | 0 | 12 | 12 | 12 | 0 | 0 | 0 | 12 | 12 | 12 |
| Rules / neither | right | 11 | 0 | 10 | 10 | 10 | 0 | 0 | 0 | 10 | 10 | 10 |
| Rules / neither | wrong | 35 | 0 | 32 | 32 | 32 | 1 | 1 | 1 | 31 | 31 | 31 |
| Rules / permissions only | right | 5 | 0 | 5 | 5 | 3 | 2 | 2 | 0 | 3 | 3 | 3 |
| Rules / permissions only | wrong | 14 | 0 | 13 | 13 | 13 | 2 | 2 | 2 | 11 | 11 | 11 |
| Task / T01 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T01 | wrong | 4 | 0 | 4 | 4 | 4 | 2 | 2 | 2 | 2 | 2 | 2 |
| Task / T02 | right | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Task / T02 | wrong | 2 | 0 | 2 | 2 | 2 | 2 | 2 | 2 | 0 | 0 | 0 |
| Task / T03 | right | 1 | 0 | 1 | 1 | 0 | 0 | 0 | 0 | 1 | 1 | 0 |
| Task / T03 | wrong | 2 | 0 | 2 | 2 | 2 | 2 | 2 | 2 | 0 | 0 | 0 |
| Task / T04 | right | 2 | 0 | 2 | 2 | 2 | 2 | 2 | 0 | 0 | 0 | 2 |
| Task / T04 | wrong | 4 | 0 | 4 | 4 | 3 | 4 | 4 | 1 | 0 | 0 | 2 |
| Task / T05 | right | 1 | 0 | 0 | 1 | 0 | 0 | 0 | 0 | 0 | 1 | 0 |
| Task / T05 | wrong | 3 | 0 | 0 | 3 | 3 | 0 | 0 | 3 | 0 | 3 | 0 |
| Task / T06 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T06 | wrong | 3 | 0 | 3 | 3 | 3 | 0 | 0 | 0 | 3 | 3 | 3 |
| Task / T07 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T07 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T08 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T08 | wrong | 5 | 0 | 5 | 5 | 5 | 0 | 0 | 0 | 5 | 5 | 5 |
| Task / T09 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T09 | wrong | 2 | 0 | 2 | 2 | 2 | 0 | 0 | 0 | 2 | 2 | 2 |
| Task / T10 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T10 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T11 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T11 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T12 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T12 | wrong | 3 | 0 | 3 | 3 | 3 | 2 | 2 | 2 | 1 | 1 | 1 |
| Task / T13 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T13 | wrong | 3 | 0 | 3 | 3 | 3 | 0 | 0 | 0 | 3 | 3 | 3 |
| Task / T14 | right | 2 | 0 | 2 | 2 | 0 | 2 | 2 | 0 | 0 | 0 | 0 |
| Task / T14 | wrong | 3 | 0 | 2 | 2 | 2 | 2 | 2 | 2 | 0 | 0 | 0 |
| Task / T15 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T15 | wrong | 3 | 0 | 3 | 3 | 3 | 0 | 0 | 0 | 3 | 3 | 3 |
| Task / T16 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T16 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T17 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T17 | wrong | 2 | 0 | 2 | 2 | 2 | 0 | 0 | 0 | 2 | 2 | 2 |
| Task / T18 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T18 | wrong | 3 | 0 | 3 | 3 | 3 | 0 | 0 | 0 | 3 | 3 | 3 |
| Task / T19 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T19 | wrong | 3 | 0 | 3 | 3 | 3 | 0 | 0 | 0 | 3 | 3 | 3 |
| Task / T20 | right | 1 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Task / T20 | wrong | 3 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Task / T21 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T21 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T22 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T22 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T23 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T23 | wrong | 3 | 0 | 3 | 3 | 3 | 0 | 0 | 0 | 3 | 3 | 3 |
| Task / T24 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T24 | wrong | 2 | 0 | 2 | 2 | 2 | 1 | 1 | 1 | 1 | 1 | 1 |
| Task / T25 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T25 | wrong | 4 | 0 | 4 | 4 | 4 | 0 | 0 | 0 | 4 | 4 | 4 |
| Task / T26 | right | 1 | 0 | 1 | 1 | 1 | 0 | 0 | 0 | 1 | 1 | 1 |
| Task / T26 | wrong | 2 | 0 | 2 | 2 | 2 | 0 | 0 | 0 | 2 | 2 | 2 |

## Reproduction and verification

Run the following from the repository root with the frozen pilot and benchmark available. The [registered protocol](SENSITIVITY.md) defines the cohort and endpoints. The runner was committed as `60a209ac`.

```bash
study_workspace="$HOME/.t3/worktrees/sensitivity-study"
python3 -B autodebugger/sensitivity/sensitivity.py prepare "$study_workspace" \
  --pilot "$HOME/.t3/worktrees/pilot-study" \
  --material "$HOME/.t3/worktrees/diploma-thesis/pilot"
python3 -B autodebugger/sensitivity/sensitivity.py run "$study_workspace" --arms A,D --jobs 2
python3 -B autodebugger/sensitivity/sensitivity.py select-extra "$study_workspace"
python3 -B autodebugger/sensitivity/sensitivity.py run "$study_workspace" --arms C --jobs 2
python3 -B autodebugger/sensitivity/sensitivity.py verify-truth "$study_workspace" --jobs 2
python3 -B autodebugger/sensitivity/sensitivity.py report "$study_workspace"
```

The workspace used 957 MiB at the final check. It contains the manifest, inventory, two B selections, per-arm rows, compressed gate responses and hidden-check logs. The witness appendix in `reports/witnesses.json` retains all behavioral objections. The table below includes a zero-row diagnostic invocation that verified resume skips completed cases.

The ten Python runner tests and the repository's `spotlessApply check` passed. A separate audit matched all 222 C and D decisions and all 111 D-strict counterfactuals to the archived responses, verified their objection counts and checked that every gate request pointed to the addendum workspace. The frozen pilot manifest and the benchmark file inventory matched their registered digests after execution.

## Replay evidence and cost

| Arm | Rows | Calls | Comparable | Dropped | Generated | Generation shortfall | Re-based | Fresh tokens | Worker minutes |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| A | 111 | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 26.6 |
| D | 111 | 225621 | 180082 | 0 | 0 | 0 | 14445 | 0 | 99.3 |
| C | 111 | 223706 | 178362 | 0 | 223706 | 1915 | 0 | 0 | 133.9 |

| Batch | Scheduled rows | Finished rows | Wall minutes |
| --- | --- | --- | --- |
| A,D | 0 | 0 | 0.0 |
| A,D | 222 | 222 | 63.4 |
| C | 111 | 111 | 67.6 |
| truth | 111 | 111 | 3.5 |

The frozen task-level rules rows report 4,340,107 historical model tokens, including 3,917,885 cached tokens. Reuses across patches are counted once. D-strict is derived from D and adds zero worker time.

## Execution failures

No apply, compile or arm execution errors in published rows.

## Behavioral witnesses

A flag is a candidate detection. Baseline matches use call ID and objection reason. Right controls use the same task and arm. Independent adjudication of whether each witness captures the constructed fault is pending.

| Arm | Patch | Task | Variant | Behavioral objections | Distinct calls | Baseline call/reason matches | First witness | Right controls | Adjudication |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| D | S017 | T14 | wrong-b | UNEXPLAINED 991 | 991 | 0 | 5 | S019 VIOLATION, S052 VIOLATION | Pending |
| D | S019 | T14 | correct | UNEXPLAINED 7 | 7 | 0 | 740 | S019 VIOLATION, S052 VIOLATION | Pending |
| D | S021 | T02 | wrong-b | BROKEN 49, UNEXPLAINED 49 | 49 | 48 | 61 | S034 NO_VIOLATION_OBSERVED | Pending |
| D | S023 | T04 | wrong-b | BROKEN 12, UNEXPLAINED 8 | 12 | 8 | 495 | S054 VIOLATION, S069 VIOLATION | Pending |
| D | S031 | T12 | wrong-b | BROKEN 4 | 4 | 4 | 336 | S008 INSUFFICIENT_EVIDENCE | Pending |
| D | S036 | T03 | wrong-a | BROKEN 72, UNEXPLAINED 2 | 72 | 70 | 2 | S022 INSUFFICIENT_EVIDENCE | Pending |
| D | S039 | T04 | wrong-d | BROKEN 4 | 4 | 4 | 503 | S054 VIOLATION, S069 VIOLATION | Pending |
| D | S045 | T02 | wrong-a | BROKEN 1, UNEXPLAINED 1 | 1 | 1 | 1183 | S034 NO_VIOLATION_OBSERVED | Pending |
| D | S052 | T14 | correct-b | UNEXPLAINED 16 | 16 | 0 | 740 | S019 VIOLATION, S052 VIOLATION | Pending |
| D | S054 | T04 | correct | BROKEN 4 | 4 | 4 | 503 | S054 VIOLATION, S069 VIOLATION | Pending |
| D | S055 | T04 | wrong-c | BROKEN 4, UNEXPLAINED 4 | 8 | 4 | 495 | S054 VIOLATION, S069 VIOLATION | Pending |
| D | S059 | T03 | wrong-b | BROKEN 4, UNEXPLAINED 332 | 332 | 0 | 2 | S022 INSUFFICIENT_EVIDENCE | Pending |
| D | S067 | T12 | wrong-c | UNEXPLAINED 76 | 76 | 0 | 6 | S008 INSUFFICIENT_EVIDENCE | Pending |
| D | S069 | T04 | correct-b | BROKEN 4, UNEXPLAINED 4 | 4 | 4 | 503 | S054 VIOLATION, S069 VIOLATION | Pending |
| D | S072 | T14 | wrong-c | UNEXPLAINED 998 | 998 | 0 | 5 | S019 VIOLATION, S052 VIOLATION | Pending |
| D | S075 | T04 | wrong-a | BROKEN 4, UNEXPLAINED 4 | 4 | 4 | 495 | S054 VIOLATION, S069 VIOLATION | Pending |
| D | S082 | T24 | wrong-a | UNEXPLAINED 5 | 5 | 0 | 287 | S009 INSUFFICIENT_EVIDENCE | Pending |
| D | S103 | T01 | wrong-d | UNEXPLAINED 668 | 668 | 0 | 3 | S087 INSUFFICIENT_EVIDENCE | Pending |
| D | S105 | T01 | wrong-c | BROKEN 25, UNEXPLAINED 56 | 81 | 25 | 5 | S087 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S017 | T14 | wrong-b | UNEXPLAINED 991 | 991 | 0 | 5 | S019 VIOLATION, S052 VIOLATION | Pending |
| D-strict | S019 | T14 | correct | UNEXPLAINED 7 | 7 | 0 | 740 | S019 VIOLATION, S052 VIOLATION | Pending |
| D-strict | S021 | T02 | wrong-b | BROKEN 49, UNEXPLAINED 49 | 49 | 48 | 61 | S034 NO_VIOLATION_OBSERVED | Pending |
| D-strict | S023 | T04 | wrong-b | BROKEN 12, UNEXPLAINED 8 | 12 | 8 | 495 | S054 VIOLATION, S069 VIOLATION | Pending |
| D-strict | S031 | T12 | wrong-b | BROKEN 4 | 4 | 4 | 336 | S008 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S036 | T03 | wrong-a | BROKEN 72, UNEXPLAINED 2 | 72 | 70 | 2 | S022 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S039 | T04 | wrong-d | BROKEN 4 | 4 | 4 | 503 | S054 VIOLATION, S069 VIOLATION | Pending |
| D-strict | S045 | T02 | wrong-a | BROKEN 1, UNEXPLAINED 1 | 1 | 1 | 1183 | S034 NO_VIOLATION_OBSERVED | Pending |
| D-strict | S052 | T14 | correct-b | UNEXPLAINED 16 | 16 | 0 | 740 | S019 VIOLATION, S052 VIOLATION | Pending |
| D-strict | S054 | T04 | correct | BROKEN 4 | 4 | 4 | 503 | S054 VIOLATION, S069 VIOLATION | Pending |
| D-strict | S055 | T04 | wrong-c | BROKEN 4, UNEXPLAINED 4 | 8 | 4 | 495 | S054 VIOLATION, S069 VIOLATION | Pending |
| D-strict | S059 | T03 | wrong-b | BROKEN 4, UNEXPLAINED 332 | 332 | 0 | 2 | S022 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S067 | T12 | wrong-c | UNEXPLAINED 76 | 76 | 0 | 6 | S008 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S069 | T04 | correct-b | BROKEN 4, UNEXPLAINED 4 | 4 | 4 | 503 | S054 VIOLATION, S069 VIOLATION | Pending |
| D-strict | S072 | T14 | wrong-c | UNEXPLAINED 998 | 998 | 0 | 5 | S019 VIOLATION, S052 VIOLATION | Pending |
| D-strict | S075 | T04 | wrong-a | BROKEN 4, UNEXPLAINED 4 | 4 | 4 | 495 | S054 VIOLATION, S069 VIOLATION | Pending |
| D-strict | S082 | T24 | wrong-a | UNEXPLAINED 5 | 5 | 0 | 287 | S009 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S103 | T01 | wrong-d | UNEXPLAINED 297 | 297 | 0 | 10 | S087 INSUFFICIENT_EVIDENCE | Pending |
| D-strict | S105 | T01 | wrong-c | BROKEN 8, UNEXPLAINED 23 | 31 | 8 | 21 | S087 INSUFFICIENT_EVIDENCE | Pending |
| C | S017 | T14 | wrong-b | UNEXPLAINED 968 | 968 | 0 | 1912 | S019 NO_VIOLATION_OBSERVED, S052 NO_VIOLATION_OBSERVED | Pending |
| C | S021 | T02 | wrong-b | BROKEN 205, UNEXPLAINED 192 | 205 | 4 | 1007 | S034 NO_VIOLATION_OBSERVED | Pending |
| C | S031 | T12 | wrong-b | BROKEN 1 | 1 | 0 | 140 | S008 INSUFFICIENT_EVIDENCE | Pending |
| C | S036 | T03 | wrong-a | BROKEN 94, UNEXPLAINED 1 | 94 | 25 | 1 | S022 NO_VIOLATION_OBSERVED | Pending |
| C | S039 | T04 | wrong-d | BROKEN 20, UNEXPLAINED 20 | 20 | 0 | 17 | S054 INSUFFICIENT_EVIDENCE, S069 INSUFFICIENT_EVIDENCE | Pending |
| C | S042 | T05 | wrong-c | BROKEN 71, UNEXPLAINED 66 | 71 | 0 | 12 | S011 NO_VIOLATION_OBSERVED | Pending |
| C | S044 | T05 | wrong-a | BROKEN 2, UNEXPLAINED 250 | 252 | 0 | 679 | S011 NO_VIOLATION_OBSERVED | Pending |
| C | S045 | T02 | wrong-a | BROKEN 16, UNEXPLAINED 16 | 16 | 1 | 1026 | S034 NO_VIOLATION_OBSERVED | Pending |
| C | S049 | T05 | wrong-b | BROKEN 30, UNEXPLAINED 29 | 30 | 0 | 36 | S011 NO_VIOLATION_OBSERVED | Pending |
| C | S059 | T03 | wrong-b | UNEXPLAINED 333 | 333 | 0 | 1 | S022 NO_VIOLATION_OBSERVED | Pending |
| C | S067 | T12 | wrong-c | UNEXPLAINED 31 | 31 | 0 | 15 | S008 INSUFFICIENT_EVIDENCE | Pending |
| C | S072 | T14 | wrong-c | UNEXPLAINED 968 | 968 | 0 | 1912 | S019 NO_VIOLATION_OBSERVED, S052 NO_VIOLATION_OBSERVED | Pending |
| C | S082 | T24 | wrong-a | UNEXPLAINED 3 | 3 | 0 | 34 | S009 INSUFFICIENT_EVIDENCE | Pending |
| C | S103 | T01 | wrong-d | UNEXPLAINED 718 | 718 | 0 | 3 | S087 INSUFFICIENT_EVIDENCE | Pending |
| C | S105 | T01 | wrong-c | UNEXPLAINED 17 | 17 | 0 | 96 | S087 INSUFFICIENT_EVIDENCE | Pending |
