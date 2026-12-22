package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Verdict;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Classify the execution on its actual input. Must be deterministic and invariant under canonical
 * renumbering. Return NOT_COMPARABLE outside the oracle's domain.
 */
@FunctionalInterface
public interface Judgement {
  Verdict judge(Snapshot before, Outcome outcome);

  default Verdict execution(
      CallRecord context, Snapshot before, Outcome outcome, Optional<Snapshot> after) {
    return judge(before, outcome);
  }

  default Verdict recorded(CallRecord call) {
    return execution(call, call.before(), call.outcome(), Optional.of(call.after()));
  }

  static Judgement invariant(BiPredicate<Snapshot, Outcome> condition) {
    return (before, outcome) -> condition.test(before, outcome) ? Verdict.HIT : Verdict.MISS;
  }

  /** For input-independent questions such as whether a specific exception was thrown. */
  static Judgement outcome(Predicate<Outcome> condition) {
    return invariant((before, outcome) -> condition.test(outcome));
  }

  /** Agreement with a trusted, pure reference on this input. An unfinished reference abstains. */
  static Judgement agreesWith(Function<Snapshot, Outcome> reference) {
    return (before, outcome) -> {
      Outcome expected = reference.apply(before);
      if (!Donors.complete(expected)) return Verdict.NOT_COMPARABLE;
      return OutcomeClass.exact().same(expected, outcome) ? Verdict.HIT : Verdict.MISS;
    };
  }
}
