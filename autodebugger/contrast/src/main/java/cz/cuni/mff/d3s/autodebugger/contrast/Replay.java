package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;

/**
 * Execute in isolation. Only before changes. The original outcome and after are historical, never
 * an oracle for comparability. Consume the source interactions in order, requiring the same method
 * and canonically equivalent arguments, supplying recorded effects and outcomes. Missing, extra,
 * changed or incompletely captured crossings, invalid reconstruction and replay failures must
 * return NotComparable. Never perform a real crossing or borrow the donor's tape.
 */
@FunctionalInterface
public interface Replay {
  Result run(CallRecord changed);

  sealed interface Result permits Observed, NotComparable {}

  record Observed(Outcome outcome) implements Result {}

  record NotComparable(String reason) implements Result {}
}
