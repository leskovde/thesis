package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.gate.Contracts.Contract;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.util.*;

/** Only retaining the old conjuncts establishes implication. Examples can disprove it. */
final class Comparison {
  private Comparison() {}

  static Ratchet search(
      Contract old,
      List<Contract> next,
      List<CallRecord> samples,
      Replayer worker,
      List<Gate.Witness> witnesses) {
    if (next.contains(old))
      return new Ratchet(old.target(), old.predicate(), Strength.RETAINED, OptionalLong.empty());
    var applicable = next.stream().filter(c -> c.target().equals(old.target())).toList();
    var calls = samples.stream().filter(c -> c.method().equals(old.target())).toList();
    for (var call : calls) {
      if (weaker(old, applicable, worker, call)) return found(old, call, false, witnesses);
    }
    for (var call : calls.stream().limit(3).toList()) {
      var candidate =
          Mutations.behaviours(call).filter(c -> weaker(old, applicable, worker, c)).findFirst();
      if (candidate.isPresent()) return found(old, candidate.get(), true, witnesses);
    }
    return new Ratchet(
        old.target(),
        old.predicate(),
        Strength.UNKNOWN,
        calls.stream().mapToLong(CallRecord::id).findFirst());
  }

  private static boolean weaker(
      Contract old, List<Contract> next, Replayer worker, CallRecord call) {
    if (Condition.judge(call, old.predicate(), worker).answer() != DOES_NOT_HOLD) return false;
    return next.stream()
        .allMatch(n -> Condition.judge(call, n.predicate(), worker).answer() == HOLDS);
  }

  private static Ratchet found(
      Contract old, CallRecord c, boolean mutated, List<Gate.Witness> witnesses) {
    witnesses.add(new Gate.Witness(old, c.id(), mutated, c.outcome(), c.after()));
    return new Ratchet(old.target(), old.predicate(), Strength.WEAKER, OptionalLong.of(c.id()));
  }
}
