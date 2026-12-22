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
