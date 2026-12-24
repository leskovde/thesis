package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Optional;

/** What happened, without any claim that it reproduced the recording. */
public sealed interface Observation {
  CrossingPolicy policy();

  /**
   * An answer.
   *
   * @param writes what the call wrote. No recording has this, so only two replays can be compared
   */
  record Observed(
      Outcome outcome,
      Snapshot after,
      CrossingPolicy policy,
      Untouched gaps,
      UnreadLambdas unread,
      Unsaved unsaved,
      Writes writes)
      implements Observation {
    public Observed(Outcome outcome, Snapshot after, CrossingPolicy policy) {
      this(outcome, after, policy, Untouched.NONE, UnreadLambdas.NONE, Unsaved.NONE, Writes.NONE);
    }

    /**
     * The same, but each unsaved object says which recorded one it is. Good for a comparison with
     * another replay of the record, not with the record itself.
     */
    public Observed named() {
      Outcome named = outcome;
      if (outcome instanceof Outcome.Returned r)
        named = new Outcome.Returned(Unsaved.named(r.result(), unsaved.outcome()));
      if (outcome instanceof Outcome.Threw t)
        named = new Outcome.Threw(t.type(), Unsaved.named(t.throwable(), unsaved.outcome()));
      return new Observed(
          named, Unsaved.named(after, unsaved.after()), policy, gaps, unread, unsaved, writes);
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
