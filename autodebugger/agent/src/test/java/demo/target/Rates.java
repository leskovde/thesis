package demo.target;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Methods whose results depend on static fields that only other classes read. */
public final class Rates {
  private Rates() {}

  static final class Tax {
    static int percent = 10;
    static Tally tally = new Tally();

    static int of(int amount) {
      tally.calls++;
      return amount * percent / 100;
    }
  }

  static final class Tally {
    int calls;
  }

  /** Not initialised until its first use. */
  static final class Late {
    static int uses = 100;

    static int use() {
      return ++uses;
    }
  }

  static int price(int amount) {
    return amount + Tax.of(amount);
  }

  static int late() {
    return Late.use();
  }

  public static void main(String[] args) throws Exception {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    Tax.percent = 21;
    System.out.println("ready");
    for (String line = input.readLine(); line != null; line = input.readLine()) {
      System.out.println(line.equals("late") ? late() : price(100));
    }
  }
}
