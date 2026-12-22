package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Optional;

/** Runs a recorded call again. The checker trusts what it returns. */
@FunctionalInterface
public interface Rerun {
  /** Only explicitly trusted, independently supplied properties can produce a verdict. */
  default Verdict property(
      Rule.Property property, CallRecord call, Snapshot before, Trial.Observed actual) {
    return Verdict.NOT_COMPARABLE;
  }

  /**
   * The value of a condition on this state. Only a condition that the reader supplied and that
   * equals this one may be run. Empty if there is none, or if it has no value here.
   */
  default Optional<Boolean> condition(Claim.Condition condition, CallRecord call, Snapshot before) {
    return Optional.empty();
  }

  /**
   * Replay the call from this state on the named version, in isolation, with this policy. If the
   * program reads something that the state marks as not recorded, the answer must be {@link
   * Trial.NotComparable}. The checker cannot tell when this goes wrong.
   */
  Trial.Result run(String version, CallRecord call, Snapshot state, Trial.Policy policy);
}
