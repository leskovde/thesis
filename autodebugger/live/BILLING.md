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
