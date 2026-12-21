package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;

/** Defines the target class in either search direction. Only complete outcomes are classified. */
@FunctionalInterface
public interface OutcomeClass {
  boolean same(Outcome a, Outcome b);

  default Judgement like(Outcome target) {
    return Judgement.outcome(candidate -> same(target, candidate));
  }

  static OutcomeClass exact() {
    return (a, b) -> {
      if (a instanceof Outcome.Threw x && b instanceof Outcome.Threw y)
        return x.type().equals(y.type());
      return a instanceof Outcome.Returned x
          && b instanceof Outcome.Returned y
          && CanonicalForm.equivalent(x.result(), y.result());
    };
  }
}
