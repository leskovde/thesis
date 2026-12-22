package org.example.library.sim;

import java.time.Instant;
import org.example.library.Assessment;
import org.example.library.FineCalculator;
import org.example.library.LendingException;
import org.example.library.LendingService;
import org.example.library.Loan;
import org.example.library.Membership;
import org.example.support.Journal;

/** Writes the ground truth for lending and fines. */
final class LoggedLending {
  private LoggedLending() {}

  static LendingService service(LendingService delegate, Journal journal) {
    Class<?> type = delegate.getClass();
    Journal.Target lend =
        Journal.Target.of(type, "lend", String.class, String.class, Membership.class, String.class);
    Journal.Target giveBack = Journal.Target.of(type, "giveBack", String.class);
    return new LendingService() {
      @Override
      public Loan lend(String copyId, String memberId, Membership membership, String branch)
          throws LendingException {
        return journal.call(
            lend,
            () -> delegate.lend(copyId, memberId, membership, branch),
            copyId,
            memberId,
            membership,
            branch);
      }

      @Override
      public Assessment giveBack(String copyId) throws LendingException {
        return journal.call(giveBack, () -> delegate.giveBack(copyId), copyId);
      }
    };
  }

  static FineCalculator fines(FineCalculator delegate, Journal journal) {
    Journal.Target assess =
        Journal.Target.of(delegate.getClass(), "assess", Loan.class, Instant.class);
    return (loan, returnedAt) ->
        journal.call(assess, () -> delegate.assess(loan, returnedAt), loan, returnedAt);
  }
}
