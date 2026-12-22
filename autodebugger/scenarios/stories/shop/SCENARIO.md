# Shop: one customer's price served to another

**Story.** A wholesaler quotes unit prices over HTTP. Most customers pay the list price, gold
customers get 10 % off, and a few have a negotiated contract discount (17 % or 23 %) that replaces
the tier discount. Volume discounts (5 % from 10 pieces, 8 % from 50) come on top. Unit prices are
cached until the next price list arrives (`POST /reload`).

**Symptom a user reports.** "Sometimes the price on my quote is wrong. Asking again the next day
gives the right one." Some customers are overcharged, others get discounts that are not theirs. No
error is logged.

**Root cause.** The cache key names the product and the volume band but nothing about the customer,
although the price depends on the customer's tier and contract.

**Method and condition.** `org.example.shop.PriceKey.of(Customer, Product, int)`; the wrong result
surfaces in `org.example.shop.CachingQuoteService.quote`. It happens when two customers whose tier or
contract discount differ ask for the same product in the same volume band between two reloads; the
second one gets the first one's price.

**Correct fix** (`src/fixed`). Key on everything the price depends on: product, volume band, tier and
contract percentage.

**Plausible wrong fix** (`src/wrongfix`). Add only the tier to the key. Gold and standard customers
are now separated, which removes most complaints, but contract customers still share entries with
ordinary customers of their tier.

**Workload.** 300 customers, 150 products with skewed popularity, batches of 8 concurrent requests
for distinct products, a price-list reload every 25 batches, and a few requests for discontinued
products (`QuoteException`, HTTP 404).

**Ground truth.** `CachingQuoteService.quote` and `RuleBasedPriceEngine.unitCents` (called only on a
cache miss).

**Complaint kinds.** `TIER_PRICE_MIXED_UP`: a gold or standard price went to the wrong customer.
`CONTRACT_PRICE_MIXED_UP`: a contract price went to someone else, or a contract customer got a
public price.
