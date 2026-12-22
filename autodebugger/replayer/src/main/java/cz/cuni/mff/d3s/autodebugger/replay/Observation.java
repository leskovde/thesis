package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;

/** What happened, without any claim that it reproduced the recording. */
public sealed interface Observation {
  CrossingPolicy policy();

  record Observed(Outcome outcome, Snapshot after, CrossingPolicy policy) implements Observation {
    public Observed {
      if (!after.isComplete() || !Compare.state(outcome).isComplete())
        throw new IllegalArgumentException("Opaque observed state");
    }
  }

  record NotComparable(String reason, CrossingPolicy policy) implements Observation {}
}
