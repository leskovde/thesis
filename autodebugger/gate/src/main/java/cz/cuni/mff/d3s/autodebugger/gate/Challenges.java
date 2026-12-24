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
  private final List<CallRecord> samples = new ArrayList<>();
  private int unchanged;
  private long mutationNanos;
  private OptionalLong example = OptionalLong.empty();
  private Optional<String> silence = Optional.empty();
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

  void unchanged(CallRecord call) {
    unchanged++;
    if (samples.size() < 3) samples.add(call);
  }

  // With no differences, challenge the relation on equal calls. Its answer cannot
  // require a change. Only a contract on the proposed result can do that.
  void challengeUnchanged() {
    if (observed == 0) for (var call : samples) test(call, call);
  }

  Gate.PermissionUse usage(boolean covered) {
    return new Gate.PermissionUse(
        target, unchanged, samples.stream().mapToLong(CallRecord::id).findFirst(), covered);
  }

  long mutationNanos() {
    return mutationNanos;
  }

  Reading test(CallRecord original, CallRecord next) {
    if (example.isEmpty()) example = OptionalLong.of(original.id());
    var result = evaluate(original, next);
    observed++;
    if (added) {
      // Predicates see the input, outcome and exit state, not the interaction log.
      var baseline =
          original.outcome().equals(next.outcome()) && original.after().equals(next.after())
              ? result
              : evaluate(original, original);
      if (baseline.answer() == DOES_NOT_HOLD) rejected++;
      if (baseline.answer() == NO_ANSWER) silent(baseline);
      if (observed <= 3) {
        long start = System.nanoTime();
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
                    if (changed.answer() == NO_ANSWER) silent(changed);
                  }
                });
        mutationNanos += System.nanoTime() - start;
      }
    }
    return new Reading(predicate, result);
  }

  /** The relation gets no outputs, so it judges the rest, and the scope alone what was written. */
  Reading test(CallRecord original, CallRecord next, Writes old, Writes written) {
    Reading reading = test(original, next);
    return scope.isEmpty() || scope.get().sameWritesElsewhere(old, written)
        ? reading
        : new Reading(
            predicate, new Condition.Result(DOES_NOT_HOLD, "Wrote outside " + scope.get().paths()));
  }

  private void silent(Condition.Result result) {
    unanswered++;
    if (silence.isEmpty()) silence = Optional.of(result.reason());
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
        silence,
        added);
  }
}
