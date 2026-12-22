# Warehouse: a failed order leaves its lines behind

**Story.** A warehouse has eight zones with one picker each. For every order the zone's pick station
reserves stock line by line and adds the line to a draft pick list, which it then prints.

**Symptom a user reports.** "Some parcels contain articles nobody ordered." And, independently:
"orders are rejected as out of stock although the shelf is full."

**Root cause.** When one line cannot be reserved, the station throws without clearing its draft or
releasing what it had reserved. The next order of that zone ships the leftovers; the reservations
are lost until the next stock-take.

**Method and condition.** `org.example.warehouse.DraftingPickStation.prepare(PickOrder)`, when a line
after the first one cannot be reserved. The wrong result appears in a *later* call for the same
zone, which succeeds and looks normal; the failing call itself correctly reports "out of stock".

**Correct fix** (`src/fixed`). On failure release the reserved lines and clear the draft.

**Plausible wrong fix** (`src/wrongfix`). Clear the draft at the start of `prepare`. Parcels are
right again, but the reservations of failed orders still leak.

**Workload.** Batches with one order per zone (1 to 3 lines; now and then an article no shelf holds,
which fails with `OrderFailedException` wrapping `ReservationException` wrapping
`OutOfStockException`), a delivery round every 10 batches and a stock-take every 250. The floor
manager keeps a paper count and checks every parcel.

**Ground truth.** `DraftingPickStation.prepare` and `ShelfStock.reserve`, on threads `picker-Z<n>`.

**Complaint kinds.** `WRONG_PARCEL`, `PHANTOM_SHORTAGE`.
