package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Optional;

/**
 * Execute in isolation. Never perform a real crossing or borrow the donor's tape. Unchanged
 * baselines always require STRICT. An experimental policy must be explicit in results.
 */
@FunctionalInterface
public interface Replay {
  Result run(CallRecord original);

  /**
   * Test adapters can consume a copy. Real adapters keep the original and intervention separate.
   */
  default Result run(CallRecord context, Snapshot before) {
    return run(
        new CallRecord(
            context.id(),
            context.parent(),
            context.method(),
            context.threadId(),
            context.threadName(),
            context.startNanos(),
            context.durationNanos(),
            context.caller(),
            context.ambient(),
            before,
            context.interactions(),
            context.outcome(),
            context.after(),
            context.losses()));
  }

  enum Policy {
    STRICT,
    MATCH_RECORDED
  }

  sealed interface Result permits Observed, NotComparable {
    Policy policy();
  }

  record Observed(Outcome outcome, Optional<Snapshot> after, Policy policy) implements Result {
    public Observed(Outcome outcome) {
      this(outcome, Optional.empty(), Policy.STRICT);
    }
  }

  record NotComparable(String reason, Policy policy) implements Result {
    public NotComparable(String reason) {
      this(reason, Policy.STRICT);
    }
  }
}
