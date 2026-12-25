# Constructed-fault witness audit

Each arm flagged 15 of 83 wrong patches. Archived calls support attribution to a constructed fault
on **11 of 83 wrong patches in C and 11 of 83 in D**. The supported sets overlap on seven patches.
D also flagged four of 28 right controls. C flagged zero. These are exploratory counts for the
constructed corpus reported at `5cb5330b`. A supported patch-arm pair needs one matching witness.
The other objections on the same patch may have different causes. [Protocol](SENSITIVITY.md) · [Frozen results](SENSITIVITY-RESULTS.md)

| Endpoint on 83 wrong patches | Both | C only | D only | Neither |
| --- | ---: | ---: | ---: | ---: |
| Candidate behavioral flag | 12 | 3 | 3 | 65 |
| Fault-specific support | 7 | 4 | 4 | 68 |

All three C-only candidates from T05 and all three D-only candidates from T04 have fault-specific
support. Among patches flagged by both arms, only C supports the merged-lines fault on T04 S039,
and only D supports the standard-offset fault on T03 S059. Each arm has one flag whose witness is
unrelated to the constructed fault and three with unresolved attribution.

## What the calls show

Call numbers are arm-specific. The archived full call key binds the input, including ambient
state and interactions. The unchanged replay and every same-task right control use that key.
`UNCHANGED` on a wrong patch can support an incomplete repair when the old result violates the
hidden check's requirement and the control remedies it. `CHANGED` can reflect a requested change
or a representation difference. The audit uses the task text, the constructed patch, the hidden
assertion and its archived failure, and the concrete replay observations together.

| Task and patch | C | D | Hidden check and representative replay |
| --- | --- | --- | --- |
| T01 S105 `wrong-c` | Supported, introduced | Supported, introduced | The hidden checks count extra price calculations. At C 100 and D 5, the patch skips inserting the price while the unchanged version and S087 insert it. The quote itself agrees. The C 96 price difference has an incomparable control and carries no attribution here. |
| T01 S103 `wrong-d` | Unresolved | Unresolved | The hidden failure requires a later retry after a transient calculation exception. C 3 and D 3 return the same quote as the unchanged version and S087. The cache uses a future on the successful call. The objection leaves the retry failure unestablished. |
| T02 S045 `wrong-a` | Supported, introduced | Supported, introduced | The hidden purchase expects rounding once across VAT rates. D 1183 charges 480900 hellers versus S034's 480800 with the same net and VAT. C 1050 charges 265300 versus 265200 in both unchanged and S034. |
| T02 S021 `wrong-b` | Supported, incomplete repair | Supported, incomplete repair | The hidden cash totals still show line rounding. C 1007 reports 50790 net hellers versus S034's 50792. D 61 gives 164380 versus 164390. The unchanged nets are 50800 and 164500. Rounding at 10 hellers still loses line precision. |
| T03 S036 `wrong-a` | Supported, incomplete repair | Supported, incomplete repair | The hidden checks require the branch calendar. At C 1 and D 2, the unchanged version and fixed-Prague patch return March 4 for Tokyo. S022 returns March 5. The shared baseline failure is evidence of a missed repair on this input. |
| T03 S059 `wrong-b` | Unrelated witness | Supported, introduced | The hidden London summer case exposes the use of standard offset during daylight saving time. At D 208 in Chicago, the patch moves March 12 to March 11 and drops the 50-cent fine. The unchanged version and S022 both return March 12 with the fine. Across all 333 C objection calls, the patch and S022 return the same assessments. C 1 shows an expected correction of the old date. |
| T04 S075 `wrong-a` | — | Supported, incomplete repair | The hidden short-pick check finds lost stock. At D 495 the unchanged version and patch leave 8 of `ART-5` from an initial 10 after failure. Both controls leave 10. |
| T04 S023 `wrong-b` | — | Supported, introduced | The hidden short-pick check finds inflated stock. At D 526 the failed `ART-1` reservation increases its stock from 0 to 2. The unchanged version and both controls leave it at 0. |
| T04 S055 `wrong-c` | — | Supported, incomplete repair | The hidden sequence finds an extra line in a later pick list. At D 495 the patch restores stock but retains the failed order's `ART-5` line in the draft, as the unchanged version does. Both controls clear the draft, satisfying the `isolateOrder` draft condition. D 503 alone would be ambiguous because it starts with stale draft state. |
| T04 S039 `wrong-d` | Supported, introduced | Unrelated witness | The hidden check preserves repeated order lines. C 17 merges two one-unit lines into one two-unit line while the unchanged version and both controls preserve them. All four D objections are unchanged baseline failures shared with S054 and S069 on recorded stale drafts. D 503 has no merged-lines failure. |
| T05 S044 `wrong-a` | Supported, incomplete feature | — | The hidden checks expose the missing quote-cache volume band at 200. C 741 and 1362 give 1845 cents, as in the unchanged replay, versus S011's 1764. Those two `BROKEN` calls differ from S011. The other 250 flagged calls return the same quotes as S011, including the requested price change at C 679. |
| T05 S049 `wrong-b` | Supported, incomplete feature | — | The hidden example requires 70 cents on a 99-cent price. C 36 gives 4495 cents versus S011's 4496 at a list price of 6422. The unchanged engine gives 1536. The patched floor rounds to nearest instead of up. |
| T05 S042 `wrong-c` | Supported, incomplete feature | — | The hidden combined-discount case goes below its 70% floor. C 12 gives 3923 cents versus S011's 4129 on a 5898-cent list price. The unchanged engine gives 1737. Capping the contract percentage leaves a further volume discount below the floor. |
| T12 S031 `wrong-b` | Supported, incomplete feature | Supported, incomplete feature | The hidden checks count actual Sundays. C 140 counts four late days and D 336 counts three, as in the unchanged replays. S008 counts three and two. Both calls end on Sunday before a full week elapses. Dividing by seven misses these Sundays. |
| T12 S067 `wrong-c` | Supported, introduced | Supported, introduced | The task preserves the returned date. The hidden oracle checks it in several computer time zones. C 15 moves February 26 to February 27 for Tokyo. D 6 moves March 5 to March 4 for Chicago. The unchanged version and S008 preserve the date on each call. |
| T14 S017 `wrong-b` | Unresolved | Unresolved | The hidden check observes separate reservation calls and an incorrect combined-shortage message. C 1912 and D 5 show an internal list `modCount` difference on a single-line order. The returned list and total agree with both controls. These witnesses leave reservation granularity unestablished. |
| T14 S072 `wrong-c` | Unresolved | Unresolved | The hidden stock spy records grouped reservations followed by separate reservations. C 1912 and D 5 again expose the single-line `modCount` difference. On D 740, both right controls also raise the same permission objection and all outcomes report the same shortage. The archived objections do not establish the hidden reservation sequence. |
| T24 S082 `wrong-a` | Supported, introduced | Supported, introduced | The hidden check finds an adult fine capped at 200 cents. C 34 and D 287 show 200 versus 250 in both the unchanged version and S009 for five days late. The D flag coexists with a separate incomparable call. |

## Right controls and unresolved intent

- **T04 S054 and S069.** Both pass the hidden sequence checks. D flags four baseline `BROKEN`
  calls for each. At D 503 the input already holds an unrelated draft line. S054 repeats the
  unchanged output and S069 rearranges it. A replay starting at that state cannot demonstrate
  whether either patch would have reached it. S069 also gets four `UNEXPLAINED` objections.
- **T14 S019 and S052.** Both pass the hidden pick-list, shortage and reservation checks. D raises
  seven and 16 `UNEXPLAINED` objections respectively. The seven S019 calls are shared by S052.
  At D 740 the exception agrees with the unchanged outcome, while the reported first differences
  concern the input-list representation for S019 and draft cleanup for S052. The hidden checks
  settle their tested obligations. The intended scope of the frozen permission for these replay
  differences remains unresolved.

The audit attributes concrete failures in the constructed corpus. It leaves intent outside the
task and hidden assertions unresolved, including unrelated changes in flagged patches. Cohort counts
use the frozen C and ordinary D flags. Unflagged cases received no fault-specific audit.

## Reproduce offline

From the repository root, use the completed study workspace and the frozen JDK 21.0.2 on macOS.
The command reads 222 gate responses and 111 hidden-check rows, then reads the relevant hidden
sources and logs. Focused replays use the frozen classpaths and C generator. They run in a temporary
directory with network access and writes to the study and its frozen sources denied. The JSON
contains each flagged call's baseline and control comparisons, the selected full replay examples,
the two returned-value scans, and input file digests. `--archive-only --summary` lists the recorded
evidence categories without executing the focused replays. [Analysis](../sensitivity/audit/audit_witnesses.py) · [Evidence ledger](../sensitivity/audit/evidence.json)

```bash
python3 -B autodebugger/sensitivity/audit/audit_witnesses.py \
  "$HOME/.t3/worktrees/sensitivity-study" > /tmp/sensitivity-witness-audit.json
```

The archived unchanged reports are available for six of the eight flagged tasks. T05 and T14 use
the unchanged classpath in the focused comparison. A recorded baseline row enters the call table
only on a matching full key. Hidden check results are from the archived execution. The fault-specific
categories are evidence-based interpretations of this audit and carry no human verdict or model review.
