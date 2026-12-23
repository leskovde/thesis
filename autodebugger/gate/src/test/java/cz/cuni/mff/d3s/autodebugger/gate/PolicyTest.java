package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;
import org.junit.jupiter.api.Test;

class PolicyTest {
  @Test
  void lossesAndCoverageComeBeforeTheModelAndDoNotHideItsObjections() {
    var target = new MethodRef("Shop", "unit", "()I");
    var row = new Row(1, "key", FixReport.Status.UNFAITHFUL, "stale", Optional.empty(), List.of());
    var facts =
        new Facts(
            List.of(row),
            1,
            List.of("probe"),
            List.of(),
            List.of(),
            List.of(target),
            List.of(),
            List.of());
    var binding = new Binding("old", "new", "rules", "pre", "post", "allow", "trace", "v1", "v2");
    var history = new Gate.History("v0", List.of("missing"));
    var stopped = decide(facts, binding, history);
    assertEquals(Vote.STOP, stopped.decision());
    assertEquals(
        List.of(
            "DROPPED", "RECORDING", "UNEXERCISED", "NOT_ON_HEAD", "MISSING_CALL", "INCOMPARABLE"),
        stopped.objections().stream().map(Objection::reason).toList());
    var empty =
        new Facts(List.of(), 0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    assertEquals(Vote.STOP, decide(empty, binding, new Gate.History("v1", List.of())).decision());
  }
}
