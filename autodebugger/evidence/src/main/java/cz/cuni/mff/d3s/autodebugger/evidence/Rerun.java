package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;

/** Runs a recorded call again. The checker trusts what it returns. */
@FunctionalInterface
public interface Rerun {
  /** Replay the call from this state on the named version, in isolation, with this policy. */
  Trial.Result run(String version, CallRecord call, Snapshot state, Trial.Policy policy);
}
