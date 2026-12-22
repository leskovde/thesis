package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/** False counts as a rejection. An exception, a gap read or a failed restoration never does. */
final class Challenges {
  private final MethodRef target;
  private final JavaProperty predicate;
  private final Role role;
  private final Replayer worker;
  private OptionalLong example = OptionalLong.empty();
  private int observed, rejected, mutations, rejectedMutations, unanswered;

  Challenges(MethodRef target, JavaProperty predicate, Role role, Replayer worker) {
    this.target = target;
    this.predicate = predicate;
    this.role = role;
    this.worker = worker;
  }

  Reading test(CallRecord original, CallRecord next) {
    if (example.isEmpty()) example = OptionalLong.of(original.id());
    boolean input = role == Role.MAY_CHANGE;
    var result =
        input
            ? Condition.evaluate(original, predicate, worker)
            : Condition.judge(next, predicate, worker);
    var baseline =
        input || original.equals(next) ? result : Condition.judge(original, predicate, worker);
    observed++;
    count(baseline.answer(), false);
    if (observed <= 3) {
      var changes = input ? Mutations.inputs(original) : Mutations.behaviours(next);
      changes.forEach(
          c -> {
            var changed =
                input
                    ? Condition.evaluate(c, predicate, worker)
                    : Condition.judge(c, predicate, worker);
            mutations++;
            count(changed.answer(), true);
          });
    }
    return new Reading(predicate, result);
  }

  private void count(Answer answer, boolean mutation) {
    if (answer == DOES_NOT_HOLD) {
      if (mutation) rejectedMutations++;
      else rejected++;
    } else if (answer == NO_ANSWER) unanswered++;
  }

  Tests summary() {
    return new Tests(
        target,
        role,
        predicate,
        example,
        observed,
        rejected,
        mutations,
        rejectedMutations,
        unanswered);
  }
}
