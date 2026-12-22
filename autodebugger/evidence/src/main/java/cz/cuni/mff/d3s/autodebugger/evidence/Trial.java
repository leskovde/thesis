package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;

/**
 * Testimony: this version, replaying this call from this state, was seen to do this.
 *
 * @param stated the producer's verdict; the checker computes its own
 * @param note where the state came from, for readers; the checker ignores it
 */
public record Trial(
    int version,
    long call,
    Snapshot state,
    Policy policy,
    Result result,
    Verdict stated,
    String note) {
  /** How the replay answered questions to the outside world. */
  public enum Policy {
    /** Exactly the recorded crossings, in their order. */
    STRICT,
    /** Recorded crossings may stay unused or change their order. */
    MATCH_RECORDED
  }

  public sealed interface Result {}

  public record Observed(Outcome outcome, Snapshot after) implements Result {}

  public record NotComparable(String reason) implements Result {}
}
