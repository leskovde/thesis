package org.example.library;

import java.time.Clock;
import java.time.LocalDate;

public final class DatabaseLendingService implements LendingService {
  private final LoanRepository loans;
  private final Branches branches;
  private final FineCalculator fines;
  private final Clock clock;

  public DatabaseLendingService(
      LoanRepository loans, Branches branches, FineCalculator fines, Clock clock) {
    this.loans = loans;
    this.branches = branches;
    this.fines = fines;
    this.clock = clock;
  }

  @Override
  public Loan lend(String copyId, String memberId, Membership membership, String branch)
      throws LendingException {
    LocalDate today = LocalDate.ofInstant(clock.instant(), branches.of(branch).zone());
    Loan loan =
        new Loan(
            copyId, memberId, branch, membership, today.plusDays(LoanPolicy.of(membership).days()));
    try {
      loans.add(loan);
    } catch (RepositoryException e) {
      throw new LendingException("cannot lend " + copyId, e);
    }
    return loan;
  }

  @Override
  public Assessment giveBack(String copyId) throws LendingException {
    try {
      Loan loan = loans.find(copyId);
      Assessment assessment = fines.assess(loan, clock.instant());
      loans.close(loan, assessment.fineCents());
      return assessment;
    } catch (RepositoryException e) {
      throw new LendingException("cannot return " + copyId, e);
    }
  }
}
