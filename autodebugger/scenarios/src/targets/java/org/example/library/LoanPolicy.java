package org.example.library;

/** How long a member may keep a copy and what being late costs. */
public abstract class LoanPolicy {
  private final int days;

  protected LoanPolicy(int days) {
    this.days = days;
  }

  public final int days() {
    return days;
  }

  public abstract long fineCents(long daysLate);

  public static LoanPolicy of(Membership membership) {
    return membership == Membership.CHILD ? new Child() : new Adult();
  }

  private static final class Adult extends LoanPolicy {
    private Adult() {
      super(7);
    }

    @Override
    public long fineCents(long daysLate) {
      return daysLate * 50;
    }
  }

  /** Longer loans, and fines that stop growing. */
  private static final class Child extends LoanPolicy {
    private static final long CAP = 200;

    private Child() {
      super(10);
    }

    @Override
    public long fineCents(long daysLate) {
      return Math.min(CAP, daysLate * 20);
    }
  }
}
