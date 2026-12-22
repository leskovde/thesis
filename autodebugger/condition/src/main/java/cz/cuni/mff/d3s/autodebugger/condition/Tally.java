package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import java.util.Optional;

/**
 * How often a call went right or wrong while the condition was true or false.
 *
 * @param rightNoValue calls that went right, and on which the condition threw an exception or
 *     needed something that was not recorded
 * @param notComparable calls that could not be replayed or judged
 */
public record Tally(
    int wrongTrue,
    int wrongFalse,
    int rightTrue,
    int rightFalse,
    int wrongNoValue,
    int rightNoValue,
    int notComparable) {
  public static final Tally EMPTY = new Tally(0, 0, 0, 0, 0, 0, 0);

  /** Of the calls that the condition calls wrong, the part that is. Empty if there are none. */
  public Optional<Double> precision() {
    return ratio(wrongTrue, wrongTrue + rightTrue);
  }

  /** Of the calls that are wrong, the part that the condition finds. No value finds nothing. */
  public Optional<Double> recall() {
    return ratio(wrongTrue, wrongTrue + wrongFalse + wrongNoValue);
  }

  boolean hasValues() {
    return wrongTrue + wrongFalse + rightTrue + rightFalse > 0;
  }

  /** Both outcomes and both values were seen. Otherwise agreement means nothing. */
  static boolean discriminates(Tally a, Tally b) {
    return wrong(a) + wrong(b) > 0
        && right(a) + right(b) > 0
        && a.wrongTrue + a.rightTrue + b.wrongTrue + b.rightTrue > 0
        && a.wrongFalse + a.rightFalse + b.wrongFalse + b.rightFalse > 0;
  }

  private static int wrong(Tally t) {
    return t.wrongTrue + t.wrongFalse;
  }

  private static int right(Tally t) {
    return t.rightTrue + t.rightFalse;
  }

  Tally with(Verdict verdict, Optional<Boolean> holds) {
    if (verdict == Verdict.NOT_COMPARABLE) return plus(0, 0, 0, 0, 0, 0, 1);
    boolean wrong = verdict == Verdict.MISS;
    if (holds.isEmpty()) return wrong ? plus(0, 0, 0, 0, 1, 0, 0) : plus(0, 0, 0, 0, 0, 1, 0);
    if (wrong) return holds.get() ? plus(1, 0, 0, 0, 0, 0, 0) : plus(0, 1, 0, 0, 0, 0, 0);
    return holds.get() ? plus(0, 0, 1, 0, 0, 0, 0) : plus(0, 0, 0, 1, 0, 0, 0);
  }

  private Tally plus(int a, int b, int c, int d, int e, int f, int g) {
    return new Tally(
        wrongTrue + a,
        wrongFalse + b,
        rightTrue + c,
        rightFalse + d,
        wrongNoValue + e,
        rightNoValue + f,
        notComparable + g);
  }

  private static Optional<Double> ratio(int part, int whole) {
    return whole == 0 ? Optional.empty() : Optional.of((double) part / whole);
  }
}
