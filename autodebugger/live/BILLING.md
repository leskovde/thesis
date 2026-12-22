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

## Separate contrasts, protocol committed before evaluating seeds 2 and 3

Seed 1 is development data. For each fresh seed start a separate buggy JVM.
Repeat the warm-up (64), recording (2,400), complaint filter and numeric invoice
ordering above. Use the first 20 distinct complete wrong invoices per seed.
Require both judgements to miss on each source. Do not select by line amounts,
number of rates, edit paths or search results. Run both judgements on the same
sample, independently, with the original BillingScore categories and no fixed
classes on the property worker's path.

Keep the first 24 other complete calls as the pool, ranked by the existing
distance then recorded call ID among each judgement's passing donors. Allow
all 24, unrestricted distance, seed 71, 48 primary trials per invoice and
judgement, including the unchanged call and any control or inverse. Count
incomparable trials. Exclude source screening, donor classification, judgement
workers and checker reruns. Trial two, the nearest passing donor's full
difference applied in the source context, is also the plain baseline. Report
its verdict, number of edits and score without shrinking. This comparison
costs two trials on its own including source reproduction.

After each measured flip block its edited places, branching on one place at
a time for multi-edit flips. Try the remaining full plans in donor order,
minimise a hit by delta debugging and also try subsets when the full plans
fail. Reuse measured subsets within a plan. The unit is a set of source edit
places, not all possible replacement values. Use recorded donors when available.
Treat the stop reason as search testimony only. Do not infer the absence of
other contrasts from misses or a budget stop.

For each invoice and judgement report the trial count, stop reason, separate
flip count, number one-minimal and number independently accepted on fresh
execution. Score the set of checked one-minimal contrasts. Payment is present
if at least one member scores PAYMENT or BOTH. Amount is present for AMOUNT
or BOTH. Count their intersection even when separate members supply the two.
Flag any OTHER member independently, including fractional-to-fractional changes,
irrelevant edits and malformed orders. List every misleading change in full
with its invoice, source, replacement, outcomes and edits, including the plain
baseline. Keep unconfirmed or nonminimal hits separate. A success on both
components still does not establish a faulty line of code.

## Separate contrasts, results

Run once on 2026-12-22 from commit 37625345, after a one-invoice check on seed 1. The coordinating
agent ran it unchanged because the author's session had ended. Raw rows:
[invoices](results/invoices.tsv), [contrasts](results/contrasts.tsv).

The search has changed since: it keeps objects of the JDK whole, and a crash of both versions on a
created input is no longer agreement. The numbers below are of the older search and were not repeated.

| Seed | Judgement | Invoices | Payment | Amount | Both | With a misleading member | Minimal contrasts | Search trials |
|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 2 | Fixed overlay | 20 | 20 | 1 | 1 | 5 | 26 | 960 |
| 3 | Fixed overlay | 20 | 20 | 0 | 0 | 2 | 22 | 960 |
| 2 | Java property | 20 | 20 | 1 | 1 | 18 | 99 | 960 |
| 3 | Java property | 20 | 20 | 3 | 3 | 20 | 86 | 960 |

The checker accepted every contrast after its own rerun (264 flips, 233 of them minimal). Every search
used all 48 trials, so none looked at everything its donors offered. The plain baseline, the nearest
passing donor with 14 (seed 2) or 16 (seed 3) edits in the median, flipped the outcome for every invoice
and always scored as misleading.

**Listing more contrasts did not find the rounding error either.** Payment and amount were both named
for 1 of 40 invoices against the fixed version and for 4 of 40 with the property. The price was noise:
with the property, 38 of 40 invoices had at least one accepted contrast that misleads.

Why the misleading ones are accepted:

- *Coincidence* (172 with the property, 2 against the fixed version). Another price, quantity or VAT
  rate changes the total, and the wrong rounding happens to give the right crowns. Such an edit is as
  true and as minimal as a real cause. Only more than one input can tell them apart.
- *Impossible states* (5 against the fixed version). An edit changed `size` or an element of an
  `ArrayList` but not both. Both versions then threw a `NullPointerException`, which counted as
  agreement. This is a defect of the search: edits must keep JDK containers valid, and an outcome that
  both versions reach by crashing on an invented input should not count as right.

The second is worth fixing. The first is a limit of the method: single flips of one call cannot
separate a cause from a lucky value.
