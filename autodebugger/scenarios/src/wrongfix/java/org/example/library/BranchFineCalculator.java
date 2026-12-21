package org.example.library;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

public final class BranchFineCalculator implements FineCalculator {
  private final Branches branches;

  public BranchFineCalculator(Branches branches) {
    this.branches = branches;
  }

  @Override
  public Assessment assess(Loan loan, Instant returnedAt) {
    LocalDate returnedOn = LocalDate.ofInstant(returnedAt, ZoneId.of("Europe/Prague"));
    int grace = branches.of(loan.branch()).graceDays();
    long daysLate = Math.max(0, ChronoUnit.DAYS.between(loan.dueOn(), returnedOn) - grace);
    long fine = LoanPolicy.of(loan.membership()).fineCents(daysLate);
    return new Assessment(returnedOn, daysLate, fine);
  }
}
