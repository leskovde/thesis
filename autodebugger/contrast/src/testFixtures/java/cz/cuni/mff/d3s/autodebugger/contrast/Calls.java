package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.Interaction;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

final class Calls {
  private Calls() {}

  static Value.Primitive number(int n) {
    return new Value.Primitive(PrimitiveType.INT, n);
  }

  static Outcome result(int n) {
    return new Outcome.Returned(new Snapshot(List.of(), List.of(number(n))));
  }

  static CallRecord call(long id, Snapshot before, Outcome outcome) {
    return call(
        id, new MethodRef("Test", "run", "([Ljava/lang/Object;)I"), before, outcome, List.of());
  }

  static CallRecord call(
      long id, MethodRef method, Snapshot before, Outcome outcome, List<Interaction> interactions) {
    return call(id, method, before, outcome, interactions, before);
  }

  static CallRecord call(
      long id,
      MethodRef method,
      Snapshot before,
      Outcome outcome,
      List<Interaction> interactions,
      Snapshot after) {
    return new CallRecord(
        id,
        OptionalLong.empty(),
        method,
        1,
        "main",
        0,
        1,
        new CallSite("Test", "main", "Test.java", 1),
        new Ambient("en", "UTC", Map.of()),
        before,
        interactions,
        outcome,
        after,
        List.of());
  }
}
