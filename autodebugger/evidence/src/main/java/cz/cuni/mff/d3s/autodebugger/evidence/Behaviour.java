package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.List;

/**
 * What an execution showed, in canonical form, so that equal means the same. The crossings are not
 * listed: a strict replay ends only after exactly the recorded ones.
 */
record Behaviour(Outcome outcome, Snapshot after) {
  static Behaviour of(Outcome outcome, Snapshot after) {
    return new Behaviour(canonical(outcome), CanonicalForm.of(after));
  }

  static Behaviour recorded(CallRecord call) {
    return of(call.outcome(), call.after());
  }

  /** Finished, saved without loss, and naming the exception that it holds. */
  static boolean isComplete(Outcome outcome) {
    return namesWhatItHolds(outcome) && held(outcome).isComplete();
  }

  /** Finished, and an exception has the type that is said. */
  static boolean namesWhatItHolds(Outcome outcome) {
    return outcome instanceof Outcome.Returned
        || (outcome instanceof Outcome.Threw threw
            && threw.throwable().roots().get(0) instanceof Value.Ref ref
            && threw.throwable().nodes().get(ref.node()).type().equals(threw.type()));
  }

  /** The result or the exception. */
  static Snapshot held(Outcome outcome) {
    if (outcome instanceof Outcome.Returned returned) return returned.result();
    return outcome instanceof Outcome.Threw threw
        ? threw.throwable()
        : new Snapshot(List.of(), List.of());
  }

  static Outcome canonical(Outcome outcome) {
    if (outcome instanceof Outcome.Returned returned)
      return new Outcome.Returned(CanonicalForm.of(returned.result()));
    if (outcome instanceof Outcome.Threw threw)
      return new Outcome.Threw(threw.type(), CanonicalForm.of(threw.throwable()));
    return outcome;
  }

  /** Both returned, or both threw an object of the same type. */
  static boolean alike(Outcome a, Outcome b) {
    if (a instanceof Outcome.Threw x && b instanceof Outcome.Threw y)
      return State.header(thrown(x)).equals(State.header(thrown(y)));
    return a instanceof Outcome.Returned && b instanceof Outcome.Returned;
  }

  private static HeapNode thrown(Outcome.Threw threw) {
    Value.Ref ref = (Value.Ref) threw.throwable().roots().get(0);
    return threw.throwable().nodes().get(ref.node());
  }
}
