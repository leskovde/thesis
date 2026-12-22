package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.Neighbour;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Optional;

/**
 * The caller owns the worker and closes it after the search. Only interventions may relax
 * crossings.
 */
public record IsolatedReplay(Replayer worker, CrossingPolicy policy) implements Replay {
  @Override
  public Result run(CallRecord original) {
    return convert(worker.observe(original));
  }

  @Override
  public Result run(CallRecord original, Snapshot before) {
    return convert(worker.observe(new Neighbour(original, before), policy));
  }

  private static Result convert(Observation observation) {
    Policy used =
        switch (observation.policy()) {
          case STRICT -> Policy.STRICT;
          case MATCH_RECORDED -> Policy.MATCH_RECORDED;
        };
    // Evidence has no way yet to say that its state had gaps, so it must not rest on such a state.
    if (observation instanceof Observation.Observed actual && actual.gaps().count() > 0)
      return new NotComparable(
          "The state has gaps that evidence cannot declare: " + actual.gaps().places(), used);
    if (observation instanceof Observation.Observed actual)
      return new Observed(actual.outcome(), Optional.of(actual.after()), used);
    return new NotComparable(((Observation.NotComparable) observation).reason(), used);
  }
}
