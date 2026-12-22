package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Optional;

/** What happened, without any claim that it reproduced the recording. */
public sealed interface Observation {
  CrossingPolicy policy();

  record Observed(
      Outcome outcome, Snapshot after, CrossingPolicy policy, Untouched gaps, UnreadLambdas unread)
      implements Observation {
    public Observed(Outcome outcome, Snapshot after, CrossingPolicy policy) {
      this(outcome, after, policy, Untouched.NONE, UnreadLambdas.NONE);
    }
  }

  /**
   * No answer.
   *
   * @param gap the place that must be recorded to get an answer, if that is what was missing
   */
  record NotComparable(String reason, CrossingPolicy policy, Optional<Gap> gap)
      implements Observation {
    public NotComparable(String reason, CrossingPolicy policy) {
      this(reason, policy, Optional.empty());
    }
  }
}
