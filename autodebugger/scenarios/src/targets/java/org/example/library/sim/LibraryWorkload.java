package org.example.library.sim;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.example.library.Assessment;
import org.example.library.BranchFineCalculator;
import org.example.library.Branches;
import org.example.library.Branches.Branch;
import org.example.library.DatabaseLendingService;
import org.example.library.LendingException;
import org.example.library.LendingService;
import org.example.library.LoanRepository;
import org.example.library.Membership;
import org.example.support.Journal;
import org.example.support.Lanes;
import org.example.support.Workload;

/**
 * Members borrowing and returning at three branches around the world. Each librarian knows the
 * local calendar and checks the fine that the system asks for.
 */
public final class LibraryWorkload implements Workload {
  private static final Map<String, Branch> OPEN =
      Map.of(
          "PRAGUE", new Branch(ZoneId.of("Europe/Prague"), 0),
          "CHICAGO", new Branch(ZoneId.of("America/Chicago"), 0),
          "TOKYO", new Branch(ZoneId.of("Asia/Tokyo"), 1));
  private static final String[] BRANCHES = {"PRAGUE", "CHICAGO", "TOKYO"};
  private static final int COPIES = 600;
  private static final int BATCH = 8;

  /** What the librarian remembers about a copy that is out. */
  private record Out(String branch, Membership membership, LocalDate dueOn, int plannedDays) {}

  private final SplittableRandom random;
  private final Journal journal;
  private final SimulatedClock clock = new SimulatedClock(Instant.parse("2026-03-02T08:00:00Z"));
  private final LoanRepository repository;
  private final LendingService lending;
  private final Map<String, Out> out = new HashMap<>();
  private final Map<String, Instant> lentAt = new HashMap<>();
  private final ExecutorService desks = Executors.newFixedThreadPool(4);

  public LibraryWorkload(long seed, Journal journal) throws SQLException {
    this.random = new SplittableRandom(seed);
    this.journal = journal;
    this.repository = new LoanRepository("jdbc:h2:mem:library");
    Branches branches = new Branches(OPEN);
    this.lending =
        LoggedLending.service(
            new DatabaseLendingService(
                repository,
                branches,
                LoggedLending.fines(new BranchFineCalculator(branches), journal),
                clock),
            journal);
  }

  @Override
  public int nextBatch() throws Exception {
    clock.advance(Duration.ofMinutes(20 + random.nextInt(160)));
    Instant now = clock.instant();
    List<String> copies = new ArrayList<>();
    while (copies.size() < BATCH) {
      String copy = "COPY-" + random.nextInt(COPIES);
      if (!copies.contains(copy)) {
        copies.add(copy);
      }
    }
    List<Callable<Boolean>> visits = new ArrayList<>();
    for (String copy : copies) {
      Out loan = out.get(copy);
      if (loan == null) {
        visits.add(lend(copy, now));
      } else if (Duration.between(lentAtOf(copy), now).toDays() >= loan.plannedDays()) {
        visits.add(giveBack(copy, loan, now));
      } else if (random.nextInt(100) == 0) {
        visits.add(lendAgain(copy, loan));
      }
    }
    Lanes.all(desks, visits);
    return visits.size();
  }

  @Override
  public void close() {
    desks.shutdown();
    try {
      repository.close();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    }
  }

  private Instant lentAtOf(String copy) {
    Instant at = lentAt.get(copy);
    if (at == null) {
      throw new IllegalStateException("not lent: " + copy);
    }
    return at;
  }

  private Callable<Boolean> lend(String copy, Instant now) {
    String branch = BRANCHES[random.nextInt(BRANCHES.length)];
    Membership membership = random.nextInt(4) == 0 ? Membership.CHILD : Membership.ADULT;
    String member = "M" + random.nextInt(1000);
    int days = membership == Membership.CHILD ? 10 : 7;
    LocalDate dueOn = LocalDate.ofInstant(now, branch(branch).zone()).plusDays(days);
    // most members bring the copy back early; some on the last days or late
    int planned = random.nextInt(8) == 0 ? days - 1 + random.nextInt(3) : 1 + random.nextInt(5);
    out.put(copy, new Out(branch, membership, dueOn, planned));
    lentAt.put(copy, now);
    return () -> {
      lending.lend(copy, member, membership, branch);
      return true;
    };
  }

  private Callable<Boolean> giveBack(String copy, Out loan, Instant now) {
    out.remove(copy);
    lentAt.remove(copy);
    return () -> {
      Assessment asked = lending.giveBack(copy);
      LocalDate today = LocalDate.ofInstant(now, branch(loan.branch()).zone());
      long daysLate =
          Math.max(
              0, ChronoUnit.DAYS.between(loan.dueOn(), today) - branch(loan.branch()).graceDays());
      long fine =
          loan.membership() == Membership.CHILD ? Math.min(200, daysLate * 20) : daysLate * 50;
      if (asked.fineCents() != fine) {
        journal.complain(
            "WRONG_FINE_" + loan.branch(),
            copy + " asked " + asked.fineCents() + ", should be " + fine);
      }
      return true;
    };
  }

  /** A copy that is already out cannot be lent; the desk gets an error. */
  private Callable<Boolean> lendAgain(String copy, Out loan) {
    return () -> {
      try {
        lending.lend(copy, "M0", Membership.ADULT, loan.branch());
        journal.complain("LENT_TWICE", copy);
      } catch (LendingException expected) {
        // the copy is not on the shelf
      }
      return true;
    };
  }

  private static Branch branch(String code) {
    Branch branch = OPEN.get(code);
    if (branch == null) {
      throw new IllegalArgumentException(code);
    }
    return branch;
  }
}
