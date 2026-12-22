# Billing contrast study

## Protocol fixed before running the search

Use seed 1 and warm up with 64 orders. Attach only to the buggy totals method,
record 2,400 more orders and detach. Use the first 20 distinct recorded invoice
numbers in numeric order with a complaint about the amount charged. Verify each
disagrees with the fixed overlay under strict replay and fails the property.
Use the same cohort for both runs. The property checks only the final charge.
Agreement with the other version also covers intermediate amounts and state
afterwards. The property worker has no fixed classes.

Use the first 24 complete calls by invoice number other than the source as the
donor pool. Each judgement identifies its own passing donors. Use the nearest
one, unrestricted distance, seed 71 and at most 32 search trials per invoice.
Count every search trial including baseline, controls and inverse attempts.
Donor classification, cohort checks, external judgements and checker reruns
are separate from this count. Count acceptance only for a reported flip and
only if every claim in its file passes independent rerun.

Score with BillingScore before aggregating. Require a cash source with at least
one line whose quantity times unit price is not divisible by 100. Count a
contrast as pointing to the condition if all its edits name these components
and at least one is present.

* Payment must change from cash to card.
* A quantity or unit price change must take a fractional line net to a whole
  number of crowns. Every changed line must do so, with the line count unchanged.

Report the two components and their intersection separately. A payment-only
contrast identifies the branch but does not explain the rounding error. A
change between two fractional amounts might cure the symptom by cancellation.
Score it as other, even if the flip is accepted. Report all such cases.

## Results

Run from the Auto-Debugger root with JDK 21. The regular check exercises one
invoice. This command runs the complete study.

```sh
./gradlew :live:test -PbillingStudy=true --tests '*BillingStudyTest' --max-workers=2 --console=plain
```

The measured run recorded 2,388 complete calls. Both judgements found exactly
the same one-edit contrasts and chose the same donor for each invoice. Every
contrast replaced `arg[0].payment` from CASH to CARD.

| Judgement | Wrong invoices | One-minimal | Accepted on rerun | Payment only | Amount only | Both | Other | Search trials |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Fixed overlay | 20 | 20 | 20 | 20 | 0 | 0 | 0 | 106 |
| Java property | 20 | 20 | 20 | 20 | 0 | 0 | 0 | 106 |

Each row averaged 5.3 trials per invoice, median 5. Counts include the unchanged
call and exclude rechecking. Every evidence file was read back from disk and
checked in both modes. None was accepted without a rerun.

| Trials in each run | Invoice numbers (INV-) |
|---:|---|
| 4 | 643 |
| 5 | 86, 231, 278, 309, 346, 532, 599, 719, 772, 903, 991, 1078 |
| 6 | 128, 338, 646, 935, 1002, 1082, 1098 |

The method was `cz.cuni.mff.d3s.autodebugger.live.BillingProperty#holds(Order, Totals)`,
class SHA-256 `b7fc082b12c9aed46dfb5aff9304cb48fe4d4d45da4c631394f1f55ae4855a36`.
The property calculates exact line nets and VAT per rate and rounds the final
cash amount. Its worker used only the buggy application and test class paths.

**The search found a way to avoid the faulty branch in every case. It never
identified the fractional line amounts or premature rounding.** No contrast
fell outside the declared components, so there are no other cases to list.
For someone who already knows the symptom concerns cash payments, the
explanations add little. One-minimality only says no edit can be dropped
from that contrast. It makes no claim about finding every cause, or about
how often this would work on another workload. Call IDs break distance ties
and can vary with thread scheduling.

## Shop cross-check

In the regular live check, the first 20 recorded calls of
`RuleBasedPriceEngine.unitCents` all agreed with the fixed overlay in separate
strict workers. There was no disagreeing call to explain in this sample.
This method runs on cache misses. The story's wrong quote comes from a cache
hit that bypasses it. The recorded quote calls in this run were incomplete.
