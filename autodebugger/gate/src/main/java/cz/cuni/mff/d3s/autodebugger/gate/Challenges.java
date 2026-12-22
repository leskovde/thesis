package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/** A mutation only earns a rejection if evaluation returned false. */
final class Challenges {
  private final MethodRef target;
  private final JavaProperty predicate;
  private final Replayer worker;
  private final Optional<Scope> scope;
  private final boolean added;
  private OptionalLong example = OptionalLong.empty();
  private int observed, rejected, mutations, rejectedMutations, outside, escaped, unanswered;

  Challenges(
      MethodRef target,
      JavaProperty predicate,
      Optional<Scope> scope,
      boolean added,
      Replayer worker) {
    this.target = target;
    this.predicate = predicate;
    this.scope = scope;
    this.added = added;
    this.worker = worker;
  }

  Reading test(CallRecord original, CallRecord next) {
    if (example.isEmpty()) example = OptionalLong.of(original.id());
    var result = evaluate(original, next);
    observed++;
    if (added) {
      var baseline = original.equals(next) ? result : evaluate(original, original);
      if (baseline.answer() == DOES_NOT_HOLD) rejected++;
      if (baseline.answer() == NO_ANSWER) unanswered++;
      if (observed <= 3)
        Mutations.behaviours(next)
            .forEach(
                c -> {
                  var changed = evaluate(original, c);
                  if (scope.isPresent()
                      && !scope
                          .get()
                          .sameElsewhere(next.outcome(), next.after(), c.outcome(), c.after())) {
                    outside++;
                    if (changed.answer() == HOLDS) escaped++;
                  } else {
                    mutations++;
                    if (changed.answer() == DOES_NOT_HOLD) rejectedMutations++;
                    if (changed.answer() == NO_ANSWER) unanswered++;
                  }
                });
    }
    return new Reading(predicate, result);
  }

  private Condition.Result evaluate(CallRecord original, CallRecord next) {
    if (scope.isEmpty()) return Condition.judge(next, predicate, worker);
    if (!scope
        .get()
        .sameElsewhere(original.outcome(), original.after(), next.outcome(), next.after()))
      return new Condition.Result(DOES_NOT_HOLD, "Changed outside " + scope.get().paths());
    var proposed = new Observation.Observed(next.outcome(), next.after(), CrossingPolicy.STRICT);
    return Condition.answer(worker.relation(original, proposed, predicate));
  }

  Tests summary() {
    return new Tests(
        target,
        scope.isPresent() ? Role.PERMISSION : Role.CONTRACT,
        predicate,
        example,
        observed,
        rejected,
        mutations,
        rejectedMutations,
        outside,
        escaped,
        unanswered,
        added);
  }
}
