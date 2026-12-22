package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.gate.Contracts.Contract;
import cz.cuni.mff.d3s.autodebugger.gate.Decision.Answer;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.io.IOException;
import java.util.*;

/** Only retaining the old conjuncts establishes implication. Examples can disprove it. */
final class Comparison {
  private Comparison() {}

  static Ratchet search(
      Contract old,
      List<Contract> next,
      List<CallRecord> samples,
      Replayer previous,
      Replayer worker,
      StableCode code,
      List<Gate.Witness> witnesses)
      throws IOException {
    if (next.contains(old) && code.unchanged(old.predicate().method()))
      return new Ratchet(
          old.target(),
          old.predicate(),
          Answer.YES,
          OptionalLong.empty(),
          "Same predicate and reachable code");
    var applicable = next.stream().filter(c -> c.target().equals(old.target())).toList();
    var calls = samples.stream().filter(c -> c.method().equals(old.target())).toList();
    for (var call : calls) {
      if (weaker(old, applicable, previous, worker, call))
        return found(old, call, false, witnesses);
    }
    for (var call : calls.stream().limit(3).toList()) {
      var candidate =
          Mutations.behaviours(call)
              .filter(c -> weaker(old, applicable, previous, worker, c))
              .findFirst();
      if (candidate.isPresent()) return found(old, candidate.get(), true, witnesses);
    }
    return new Ratchet(
        old.target(),
        old.predicate(),
        Answer.UNKNOWN,
        calls.stream().mapToLong(CallRecord::id).findFirst(),
        next.contains(old)
            ? "Could not establish that reachable code stayed the same"
            : "Removed or replaced without proof");
  }

  private static boolean weaker(
      Contract old, List<Contract> next, Replayer previous, Replayer worker, CallRecord call) {
    if (Condition.judge(call, old.predicate(), previous).answer() != DOES_NOT_HOLD) return false;
    return next.stream()
        .allMatch(n -> Condition.judge(call, n.predicate(), worker).answer() == HOLDS);
  }

  private static Ratchet found(
      Contract old, CallRecord c, boolean mutated, List<Gate.Witness> witnesses) {
    witnesses.add(new Gate.Witness(old, c.id(), mutated, c.outcome(), c.after()));
    return new Ratchet(
        old.target(),
        old.predicate(),
        Answer.NO,
        OptionalLong.of(c.id()),
        mutated ? "Mutated witness" : "Recorded witness");
  }
}
