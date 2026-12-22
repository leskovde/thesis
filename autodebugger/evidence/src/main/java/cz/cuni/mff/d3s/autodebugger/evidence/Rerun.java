package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;

/** Runs a recorded call again. The checker trusts what it returns. */
@FunctionalInterface
public interface Rerun {
  /** Only explicitly trusted, independently supplied properties can produce a verdict. */
  default Verdict property(
      Rule.Property property, CallRecord call, Snapshot before, Trial.Observed actual) {
    return Verdict.NOT_COMPARABLE;
  }

  /**
   * Replay the call from this state on the named version, in isolation, with this policy. If the
   * program reads something that the state marks as not recorded, the answer must be {@link
   * Trial.NotComparable}. The checker cannot tell when this goes wrong.
   */
  Trial.Result run(String version, CallRecord call, Snapshot state, Trial.Policy policy);
}
