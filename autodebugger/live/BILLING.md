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

## Seed 1 results

The single-contrast study used the implementation at `9dda01ed`. The current
regular check exercises one development invoice. The command below now selects
the separate-contrast study described later, using seeds 2 and 3.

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

The held-out run used commit `37625345` once on 2026-12-22. The
[invoice rows](results/invoices.tsv) pair the same 40 invoices across the two
judgements. The [contrast rows](results/contrasts.tsv) give every baseline
and flip, including the complete misleading cases. Match on seed, judgement
and invoice number. Trial numbers start at 1.

The search has changed since: it keeps objects of the JDK whole, and a crash of both versions on a
created input is no longer agreement. The numbers below are of the older search and were not repeated.

Only accepted one-minimal changes count towards the four invoice categories.
An invoice can have both a useful member and a misleading one. The final two
columns count changes, not invoices.

| Seed | Judgement | Invoices | Payment | Amount | Both | Any OTHER | Accepted flips | Of which one-minimal |
|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 2 | Fixed overlay | 20 | 20 | 1 | 1 | 5 | 26 | 26 |
| 3 | Fixed overlay | 20 | 20 | 0 | 0 | 2 | 22 | 22 |
| 2 | Java property | 20 | 20 | 1 | 1 | 18 | 113 | 99 |
| 3 | Java property | 20 | 20 | 3 | 3 | 20 | 103 | 86 |

All 80 searches reached the 48-trial limit (960 trials per row, 3,840 total).
The search gave no completeness certificate. The checker accepted all 264
flip claims on rerun. Of these, 233 established one-minimality. The other
31 were property flips scored OTHER, with minimality unconfirmed. Including
them would raise the property count with any OTHER from 38 to 40 invoices.

The two-trial baseline used the unchanged call and the nearest passing
donor's full difference. It flipped all 80 times but always scored OTHER.
Its median size was 13.5 edits for seed 2 (range 4–20) and 16 for seed 3
(range 4–26) under either judgement.

**The search isolated payment reliably but rarely identified a fractional
line amount.** Both components appeared for 1 of 40 invoices against the
fixed version and 4 of 40 with the property. Neither result identifies where
the program rounds too early. These counts describe the selected donors and
budget. The baseline and the search used different numbers of trials.

### Why the checker accepted misleading changes

The following breakdown uses only the 148 accepted one-minimal OTHER rows.
The counts come from the saved edit paths, outcomes and invoice arithmetic.

* **Fixed overlay, two cancellations.** The line rounding errors sum to zero
  on the changed orders. For instance, on seed 3, INV-376, the two errors
  were −28 and +28 hellers. All four totals matched despite the fractional
  amounts. Seed 2, INV-75, also matched in full.
* **Fixed overlay, five matching crashes.** Three edits increased the list
  size and two replaced the second element with null. Each left a null
  within the visible lines. Java permits null in an ArrayList, but the
  billing parser does not produce such orders. Both versions threw a
  NullPointerException. Agreement in that version of the study counted this
  as a hit even though neither version produced a bill.
* **Java property, 131 numerical changes and ten shorter lists.** The
  numerical changes edited prices, quantities or VAT rates. The other ten
  changed only the list size, hiding trailing lines. Recomputing the exact
  per-rate totals from the saved changed orders shows that 138 of these
  141 changes got the charge right while at least one other total was wrong.
  Three matched in full. One of those (seed 2, INV-395, trial 12) removed
  the fractional line from view altogether. It still scored OTHER under the
  protocol because no quantity or unit price was corrected.

A measured flip establishes what happened on that changed input. It cannot
distinguish a cause from a coincidental match on its own.
