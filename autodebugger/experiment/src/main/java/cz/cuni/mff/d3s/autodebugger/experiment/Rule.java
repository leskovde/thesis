package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Verdict;
import cz.cuni.mff.d3s.autodebugger.contrast.Judgement;
import cz.cuni.mff.d3s.autodebugger.contrast.OutcomeClass;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.List;
import java.util.OptionalInt;

/** Data-only judgements with portable semantics. No code from an evidence file is executed. */
public sealed interface Rule extends Judgement {
  record Returns() implements Rule {
    @Override
    public Verdict judge(Snapshot before, Outcome outcome) {
      return outcome instanceof Outcome.Returned ? Verdict.HIT : Verdict.MISS;
    }
  }

  record Same(Outcome expected) implements Rule {
    public Same {
      if (expected instanceof Outcome.Unfinished
          || (expected instanceof Outcome.Returned r && !r.result().isComplete())
          || (expected instanceof Outcome.Threw t && !t.throwable().isComplete()))
        throw new IllegalArgumentException("Expected outcome must be complete");
    }

    @Override
    public Verdict judge(Snapshot before, Outcome outcome) {
      return OutcomeClass.exact().same(expected, outcome) ? Verdict.HIT : Verdict.MISS;
    }
  }

  record IntResult(IntExpression expected) implements Rule {
    @Override
    public Verdict judge(Snapshot before, Outcome outcome) {
      OptionalInt value = expected.evaluate(before);
      if (value.isEmpty()) return Verdict.NOT_COMPARABLE;
      Outcome target =
          new Outcome.Returned(
              new Snapshot(
                  List.of(), List.of(new Value.Primitive(PrimitiveType.INT, value.getAsInt()))));
      return OutcomeClass.exact().same(target, outcome) ? Verdict.HIT : Verdict.MISS;
    }
  }
}
