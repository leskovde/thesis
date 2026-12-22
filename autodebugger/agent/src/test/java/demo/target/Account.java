package demo.target;

/** Private and inherited state, a constructor that can throw, and an argument it writes to. */
class Account {
  private int balance;
  private final String owner;

  Account(int seq, String owner, int balance) {
    if (balance < 0) {
      throw new IllegalArgumentException("negative " + seq);
    }
    this.owner = owner;
    this.balance = balance;
  }

  int withdraw(int seq, int amount, int[] tags) {
    if (amount > balance) {
      throw new IllegalStateException("insufficient " + balance + " for " + seq);
    }
    balance -= amount;
    tags[0] = -seq;
    return balance;
  }

  int balance() {
    return balance;
  }

  String owner() {
    return owner;
  }

  /** Hides a field of its superclass and delegates between constructors. */
  static class Savings extends Account {
    private final long balance;

    Savings(int seq, long bonus) {
      super(seq, "saver", bonus % 3 == 0 ? -1 : check(seq, bonus) ? 7 : 8);
      if (bonus % 5 == 0) {
        throw new IllegalStateException("after super " + seq);
      }
      this.balance = bonus;
    }

    Savings(int seq) {
      this(seq, 1L + seq * 10L);
    }

    private static boolean check(int seq, long bonus) {
      if (bonus % 7 == 0) {
        throw new IllegalArgumentException("before super " + seq);
      }
      return bonus % 2 == 0;
    }

    long bonus() {
      return balance;
    }
  }
}
