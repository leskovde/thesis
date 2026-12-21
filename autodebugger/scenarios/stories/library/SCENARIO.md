# Library: fines computed in the server's time zone

**Story.** A library has branches in Prague, Chicago and Tokyo. A loan is due on a date in the
lending branch's calendar (adults 7 days, children 10). Late returns cost 50 cents a day (children
20, capped at 200); the Tokyo branch grants one day of grace. The server runs in UTC.

**Symptom a user reports.** "I returned the book on Friday evening and was fined for Saturday."
Elsewhere, books returned shortly after midnight escape a day of fines. Most returns are correct.

**Root cause.** Lending uses the branch's time zone, but the return date is derived from the return
instant in the server's default time zone.

**Method and condition.** `org.example.library.BranchFineCalculator.assess(Loan, Instant)`, when the
calendar date in the branch differs from the date in UTC at the moment of return (Chicago: evenings;
Prague and Tokyo: shortly after midnight) and the loan is at or past its due date.

**Correct fix** (`src/fixed`). Convert the instant in the branch's zone.

**Plausible wrong fix** (`src/wrongfix`). Hard-code `Europe/Prague`, the head office's zone. The
complaints from Prague stop; Chicago and Tokyo are still wrong.

**Workload.** Batches of 8 desk visits for distinct copies, on a simulated clock injected into the
application (`java.time.Clock`) that advances 20 to 180 minutes between batches. Sometimes a copy
that is already out is lent again, which fails with `LendingException` wrapping
`RepositoryException` wrapping the database's constraint violation. Loans are in an in-memory H2
database; returns are also stamped with the real `Instant.now()`, which no result depends on.

**Ground truth.** `DatabaseLendingService.lend`, `DatabaseLendingService.giveBack` and
`BranchFineCalculator.assess`. H2's messages quote an internal row key that depends on the order of
concurrent inserts; comparisons between runs remove it.

**Complaint kinds.** `WRONG_FINE_<branch>`, `LENT_TWICE` (never expected).
