# Why the frozen pilot stopped changes

Arm D stopped **24 of the 29 right changes** and the one wrong change. The same technical
classifier reproduced **30 of 30 decisions in each of C, C-throws, D and D-strict**. A change
stopped if its frozen verdict contained `UNEXERCISED` or `INCOMPARABLE`. Otherwise it was
accepted. Contracts, permissions and the other objections never changed a binary decision
beyond those two flags in this pilot.

| Arm | Exact matches | Right changes stopped |
| --- | ---: | ---: |
| C | 30/30 | 21/29 |
| C-throws | 30/30 | 21/29 |
| D | 30/30 | 24/29 |
| D-strict | 30/30 | 26/29 |

The ground truth is the pilot's hidden-check label. The sole wrong change, `15/T11`, stopped
on missing coverage and an incomparable call. It supplies no behavioral detection by D and
cannot support an estimate of defect recall.

## Stop taxonomy

**Upper Wall.** Eight of the 12 surveyed methods produced no comparable calls and were excluded
from the default recording list. These were four file-backed billing entry points, two
database-backed lending entry points, the shop server's address method, and the warehouse
dispatcher. The saved reasons include touched recording gaps, an unrecorded JDBC crossing,
an HTTP server object that could not be reconstructed, and an incomplete call that the
independent checker could not establish. The per-change table produced by the script marks
direct matches between a survey exclusion and an unexercised changed method. The matches occur
in `16/T12`, `19/T15`, `26/T22` and `29/T25`. Other `UNEXERCISED` objections lack this
direct link. Change `27/T23` had no calls in its final recording.

**Lower Wall.** Among the calls retained for Arm D, cross-version replay still encountered
field-count and field-layout changes, reads of added fields absent from old call records, and
a method signature that could no longer be resolved. These incompatibilities affected 12
changes. Another six changes hit a policy-sensitive objection for an unused recorded
`File#exists()` crossing, with one vetoed call in each change.

| Incomparable cause in D | Changes | Calls |
| --- | ---: | ---: |
| Changed field count | 7 | 7,709 |
| Changed field layout | 1 | 3,068 |
| Read of an added field | 3 | 2,642 |
| Unresolved method signature | 1 | 995 |
| Unused recorded `File#exists()` crossing | 6 | 6 |

Across all 30 changes, D reported `UNEXERCISED` on 20, `INCOMPARABLE` on 18,
`UNJUDGED` and `TOOTHLESS` on five each, and `UNEXPLAINED` on two. The objections overlap.

## Corrections to the session handover

1. **The 5 incomparable calls out of 50,392 apply to same-version replay.** This denominator
   counts the final recording once per task, across 26 tasks. Arm D had **14,420 incomparable
   calls out of 55,793** cross-version comparisons across 30 submitted changes. Changes for
   the same task reuse its recording and each contributes its own comparisons to the D total.
2. **`17/T13` shows an outward return-value difference.** The saved C witness for
   `BranchFineCalculator#assess` changes `outcome/return.returnedOn.day` from 7 to 8. D
   reports 61 `UNEXPLAINED` calls for the change and its displayed witness is incomparable.
   The C witness establishes that a returned value differs. Whether the task allows that
   date to change needs adjudication. The saved D witness for `10/T06`, which had 997
   `UNEXPLAINED` calls, shows an after-state difference in the `unitPrices` cache.

These corrections supersede the corresponding claims in
[HANDOVER-2026-12-25.md](HANDOVER-2026-12-25.md).

## Counterfactual policies

Each binary ablation removes objections from the saved D verdict and preserves every other
objection. Ignoring the unused `File#exists()` crossing removes an incomparable objection
only when the entire recorded failure is attributed to that crossing.

| Binary policy | Right accepted | Right stopped | Wrong stopped | Newly accepted changes |
| --- | ---: | ---: | ---: | --- |
| Frozen D | 5 | 24 | 1 | — |
| Ignore unused `File#exists()` crossing | 8 | 21 | 1 | 05, 06, 28 |
| Drop `UNEXERCISED` | 10 | 19 | 1 | 13, 19, 24, 26, 29 |
| Drop `INCOMPARABLE` | 10 | 19 | 1 | 01, 02, 05, 06, 28 |

The three-valued reading of the fourth comparison retains incomparable calls as a source of
uncertainty. A definite policy objection (`BROKEN`, `UNEXPLAINED` or `WEAKER`) yields
`VIOLATION`. Other objections yield `INSUFFICIENT EVIDENCE`, and an empty objection list
yields `ACCEPT`. Of the 29 right changes, five are `ACCEPT`, 22 are `INSUFFICIENT EVIDENCE`,
and two are `VIOLATION` because of their unpermitted differences. The wrong change is
`INSUFFICIENT EVIDENCE`. Here `VIOLATION` is a reading of the frozen policy and its permissions.

## Evidence volume and decision availability

For a change with *M* saved calls and *K* distinct calls carrying an incomparable veto,
the probability that a uniform sample without replacement avoids all vetoes is
`C(M − K, n) / C(M, n)`, where `C(a, b)` is a binomial coefficient and `n = min(N, M)`.
For `full`, `n = M`.
The script evaluates the ratio with exact integer arithmetic, averages over the 29 right
changes with equal weight, and rounds the displayed percentages. Each change uses its
task's final recording for the same-version curve. The veto-only curves accept an empty
population because it cannot contain a per-call veto. The third curve holds every other
Arm D veto fixed at its full-recording value, including `NO_CALLS`.

| Calls sampled | Same-version veto only | D incomparable veto only | D other vetoes fixed |
| --- | --- | --- | --- |
| 1 | 99.9580% | 72.3638% | 32.2147% |
| 5 | 99.7902% | 60.8807% | 28.3974% |
| 10 | 99.5803% | 58.5445% | 27.4099% |
| 25 | 98.9508% | 57.5724% | 26.8114% |
| 50 | 97.9015% | 56.5222% | 26.0360% |
| 100 | 95.8031% | 54.4238% | 24.4858% |
| 250 | 89.5077% | 48.1284% | 19.8353% |
| 500 | 85.6928% | 44.3135% | 17.2414% |
| 1000 | 85.1788% | 43.7995% | 17.2414% |
| full | 82.7586% | 41.3793% | 17.2414% |

With the other D vetoes fixed, expected acceptance falls from **32.2147% at one sampled
call** to **17.2414% at full volume**, which recovers the observed five accepted right
changes. The curves describe subsampling of the saved call populations under frozen
objections. In a rerun, changing the sample could alter which methods or contracts are
exercised.

## Reproduction

From the repository root, run the following command to regenerate the classifier results,
comparison denominators, survey exclusions, all 30 taxonomy rows, policy outcomes and
evidence-volume curves.

```sh
python3 autodebugger/pilot/ablations.py --pilot-dir /Users/leskovde/.t3/worktrees/pilot-study
```

Append `--json` for the per-change call counts and machine-readable tables. The command
reads the frozen artifacts and writes its output to standard output. The freeze manifest
SHA-256 is `b97a12cc592db7644ade02c0a80d45f9838d2de4bba34d9bb6694e14a3e97c87`.
