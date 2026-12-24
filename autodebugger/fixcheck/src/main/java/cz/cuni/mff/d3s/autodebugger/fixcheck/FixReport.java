package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;

/**
 * One row per selected record, in trace order. Counts never include missing calls as successes.
 *
 * @param added fields that nobody compared, since only the new version has them
 */
public record FixReport(
    Totals totals,
    Optional<Explanation> explanation,
    List<String> problems,
    List<Row> calls,
    List<AddedUse> added) {
  public FixReport {
    problems = List.copyOf(problems);
    calls = List.copyOf(calls);
    added = List.copyOf(added);
  }

  public enum Status {
    UNCHANGED,
    CHANGED,
    UNKNOWN,
    UNFAITHFUL
  }

  public enum Answer {
    HOLDS,
    DOES_NOT_HOLD,
    NO_ANSWER,
    NOT_REQUESTED
  }

  /**
   * A field that the new version added to a recorded class.
   *
   * @param calls compared calls with an object that has it in the outcome or the state after
   */
  public record AddedUse(String declaringClass, String field, int calls) {}

  public record Change(String path, String before, String after) {}

  public record Row(
      long id,
      MethodRef method,
      Status status,
      Optional<Change> difference,
      String reason,
      int untouchedGaps,
      Answer condition,
      String conditionFailure) {
    public boolean unexplained() {
      return status == Status.CHANGED && condition != Answer.HOLDS;
    }
  }

  public record Totals(
      int unchanged, int changed, int unknown, int unfaithful, long dropped, int unexplained) {}

  public record Explanation(
      JavaProperty predicate,
      int changedHolds,
      int changedDoesNotHold,
      int unchangedHolds,
      int unchangedDoesNotHold,
      int noAnswer) {}

  static FixReport of(
      List<Row> rows,
      long dropped,
      List<String> problems,
      Optional<JavaProperty> condition,
      List<AddedUse> added) {
    int changed = 0, unchanged = 0, unknown = 0, unfaithful = 0, unexplained = 0;
    int yesChanged = 0, noChanged = 0, yesSame = 0, noSame = 0, missing = 0;
    for (Row row : rows) {
      switch (row.status()) {
        case CHANGED -> {
          changed++;
          if (row.unexplained()) unexplained++;
          if (row.condition() == Answer.HOLDS) yesChanged++;
          if (row.condition() == Answer.DOES_NOT_HOLD) noChanged++;
        }
        case UNCHANGED -> {
          unchanged++;
          if (row.condition() == Answer.HOLDS) yesSame++;
          if (row.condition() == Answer.DOES_NOT_HOLD) noSame++;
        }
        case UNKNOWN -> unknown++;
        case UNFAITHFUL -> unfaithful++;
      }
      if (row.condition() == Answer.NO_ANSWER) missing++;
    }
    var counts = new Totals(unchanged, changed, unknown, unfaithful, dropped, unexplained);
    Optional<Explanation> why =
        condition.isEmpty()
            ? Optional.empty()
            : Optional.of(
                new Explanation(condition.get(), yesChanged, noChanged, yesSame, noSame, missing));
    return new FixReport(counts, why, problems, rows, added);
  }

  public int exitCode() {
    if (calls.isEmpty()
        || !problems.isEmpty()
        || totals.dropped() > 0
        || totals.unknown() > 0
        || totals.unfaithful() > 0
        || explanation.filter(e -> e.noAnswer() > 0).isPresent()) return 4;
    return totals.unexplained() > 0 ? 3 : 0;
  }
}
