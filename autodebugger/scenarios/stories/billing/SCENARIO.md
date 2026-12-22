# Billing: cash rounding applied before VAT

**Story.** Tills drop order files into an inbox; a pool of four workers turns each into an invoice.
VAT (12 % and 21 %) is computed once per rate on the exact net amount. Cash has no coins below one
crown, so the total of a cash invoice is rounded to whole crowns; card invoices are exact.

**Symptom a user reports.** "Some cash customers are charged a crown or two more or less than the
items add up to. Card payments are always right." The invoices look plausible: the total is a whole
number of crowns.

**Root cause.** The rounding rule is applied in the wrong order: besides the final total, each line's
net amount is rounded to whole crowns before VAT is computed.

**Method and condition.** `org.example.billing.VatTotalsCalculator.totals(Order)`, for orders paid in
cash whose line amounts are not whole crowns, when the accumulated error changes the rounded total.

**Correct fix** (`src/fixed`). Sum the exact line nets per rate; round only the final total.

**Plausible wrong fix** (`src/wrongfix`). Stop rounding lines, but round the gross of each VAT group
instead of the invoice total. Correct for invoices with one rate, up to a crown off for some invoices
with two.

**Workload.** Batches of 8 orders of 1 to 6 lines, one in 20 paid in cash, and now and then a garbled
file, which is rejected with `BillingException` wrapping `OrderFormatException` wrapping
`NumberFormatException`.

**Ground truth.** `TextOrderParser.parse` and `VatTotalsCalculator.totals`.

**Complaint kinds.** `CASH_SINGLE_RATE_WRONG`, `CASH_MIXED_RATES_WRONG`, `CARD_AMOUNT_WRONG` (never
expected).
