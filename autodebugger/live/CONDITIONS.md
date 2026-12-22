# Can experiments refute a wrong explanation?

## Protocol, committed before running seeds 4 and 5

Seed 1 is development data. Seeds 2 and 3 were used by the [contrast study](BILLING.md). This study is
run once per seed on 4 and 5, and nothing is changed after seeing them.

For each seed start a buggy billing JVM, warm up with 64 orders, attach to the totals method, record
1,200 orders (development), detach, attach again, record 2,400 orders (held out), detach. The refuter
gets every call of the first recording. The held-out recording is scored after all verdicts are fixed.

Judge by the fixed version (all four amounts and the state after must agree) and, separately, by
`BillingProperty` (only the amount to pay). The conditions are the files in [conditions](conditions),
written in advance. They run with the class path of the buggy program only. Limits: 400 replays of
created inputs, 40 per source, seed 71, 64 lending calls. No condition is dropped from the results.

| Condition | Says | Expected, by version | Expected, by property |
|---|---|---|---|
| Cash | paid in cash | refuted, too wide; few recorded calls can, so maybe by a created input | refuted, too wide, by a recorded call |
| CashFraction | and a line that is no whole crowns | wrong, if roundings cancel; may survive | refuted, too wide |
| NotCashFraction | the reverse | refuted | refuted |
| Always | constant | refuted, too wide | refuted, too wide |
| ExactTotals | both ways of rounding give other totals | **survives** | refuted, too wide |
| ExactPayable | both ways give another amount to pay | refuted, too narrow | **survives** |
| CashPriceFraction | and a piece that is no whole crowns | wrong for 5 x 0.20; may survive | refuted, too wide |
| CashNetShifts | rounding moves the net amount | wrong if two rates cancel but VAT differs; may survive | refuted |
| ExactSixLines | exact, up to 6 lines | wrong for more, which the workload never has; may survive | refuted |
| ExactCheap | exact, up to 500.99 a piece | wrong for more, which the workload never has; may survive | refuted |

Under each judgement one condition is exact, so every other one that survives is a **miss** of the
refuter. Only the exact one being refuted would be a **false alarm**.

On seed 1 all of this happened. By version, only 1 of 61 recorded cash orders was right, and
CashNetShifts, ExactSixLines and ExactCheap survived 400 replays although they are wrong. The refuter
was left as it is.

Report for each seed, judgement and condition: verdict, kind and input of the counterexample, how many
tries the first one took, the counts, precision and recall on held-out calls, and whether the checker
confirmed the refutation in fresh child JVMs. List every wrong
condition that survives. Say for each created counterexample whether the workload could make such an
order (1 to 6 lines, 1 to 5 pieces, 1.00 to 500.99 a piece, 12 or 21 % VAT).

Run from the Auto-Debugger root with JDK 21; the rows go to `live/build/conditions`.

```sh
./gradlew :live:test -PconditionSeeds=4,5 --tests '*ConditionStudyTest' --max-workers=2 --console=plain
```

## Results

Run once on 2026-12-22 from commit `6a34ec67`. Nothing was changed after seeing the rows, which are in
[conditions.tsv](results/conditions.tsv). The four counts in it are wrong/true, right/true, wrong/false,
right/false, then calls without a value of the condition and calls that were not comparable.
The checker confirmed all 29 refutations in fresh child JVMs.

| | By version | By property |
|---|---:|---:|
| Wrong conditions (9 on each of 2 seeds) | 18 | 18 |
| refuted by a recorded call | 6 | 18 |
| refuted by a created input | 5 | 0 |
| **survived: missed** | **7** | 0 |
| Exact condition refuted: false alarm | 0 of 2 | 0 of 2 |

By version. "First" is the number of tries until the first disagreement; about 1,195 recorded calls come
before the first created input. Precision and recall are on 2,390 and 2,392 held-out calls.

| Condition | Seed 4 | First | Precision, recall | Seed 5 | First | Precision, recall |
|---|---|---:|---|---|---:|---|
| Cash | too wide, created | 1,224 | 0.991, 1 | too wide, created | 1,462 | 0.977, 1 |
| CashFraction | too wide, created | 1,281 | 0.991, 1 | **survived** | | **0.977**, 1 |
| CashPriceFraction | too wide, created | 1,224 | 0.991, 1 | too wide, created | 1,462 | 0.977, 1 |
| NotCashFraction | too wide, recorded | 1 | 0, 0 | too wide, recorded | 1 | 0, 0 |
| Always | too wide, recorded | 1 | 0.049, 1 | too wide, recorded | 1 | 0.054, 1 |
| ExactPayable | too narrow, recorded | 29 | 1, 0.500 | too narrow, recorded | 152 | 1, 0.484 |
| CashNetShifts | **survived** | | 1, 1 | **survived** | | 1, 1 |
| ExactSixLines | **survived** | | 1, 1 | **survived** | | 1, 1 |
| ExactCheap | **survived** | | 1, 1 | **survived** | | 1, 1 |
| ExactTotals (exact) | survived | | 1, 1 | survived | | 1, 1 |

By property, a recorded call refuted every wrong condition as too wide, at try 1 (NotCashFraction, Always)
or at try 29 and 152 (the others). ExactPayable, the exact one, survived on both seeds.

All created counterexamples change one quantity, 4 to 3 in INV-728 and 3 to 5 in INV-1041. The workload
could make both orders.

What this shows, and what it does not:

- **Recorded calls alone would have missed 12 of the 18 by version.** Cash agreed with all 1,193 and
  1,198 recorded calls. Created inputs refuted 5 of these 12.
- **Created inputs did not beat more recorded calls.** The held-out recording, twice as long, contains
  a counterexample to all 11 that were refuted, and also to CashFraction on seed 5, which survived 400
  replays. Whether a replay budget is worth more than a longer recording is open.
- **Survival depends on luck near the boundary.** CashFraction has the same mistake on both seeds, and
  was refuted on one. Precision 0.977 is only a hint: the reader sees it only with a second recording.
- **Six misses are invisible to both methods.** CashNetShifts, ExactSixLines and ExactCheap are wrong
  only on orders that neither the recordings nor the created inputs contained. Two of them need an order
  outside the workload; whether they are wrong *for this program as it is used* is a matter of taste.
- One small program, one fault, and conditions written by the author of the refuter, who knew the fault.
  The numbers say nothing about conditions from other people or AI agents.
