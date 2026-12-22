package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Objects;

/**
 * The trusted side of an experiment: the program under investigation and the judgement of its
 * outcomes. HIT means that a call went right, MISS that it went wrong. The condition has no part in
 * either.
 */
public record Program(String version, Rule rule, IsolatedRerun runtime) {
  public Program {
    if (!runtime.workers().containsKey(version))
      throw new IllegalArgumentException("no worker for version " + version);
    if (rule instanceof Rule.Agrees agrees && agrees.reference().equals(version))
      throw new IllegalArgumentException("a version cannot judge itself");
  }

  Replayer worker() {
    return Objects.requireNonNull(runtime.workers().get(version));
  }

  Trial.Result run(CallRecord call, Snapshot before) {
    return runtime.run(version, call, before, Trial.Policy.STRICT);
  }

  Verdict judge(CallRecord call, Snapshot before, Trial.Observed seen) {
    return rule instanceof Rule.External external
        ? external.evaluate(runtime, call, before, seen)
        : rule.judge(before, seen.outcome());
  }

  /** What the program did when it was recorded. */
  Verdict recorded(CallRecord call) {
    return judge(call, call.before(), new Trial.Observed(call.outcome(), call.after()));
  }
}
