package cz.cuni.mff.d3s.autodebugger.gate;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IterationTest {
  static class Prices {
    static int first() {
      int item = Set.of(1, 3, 5).iterator().next();
      int key = Map.of(1, 0, 3, 0, 5, 0).keySet().iterator().next();
      return item * 10 + key;
    }

    static boolean agrees(Object[] before, Object result, Throwable error, Object[] after) {
      return error == null && (int) result == first();
    }
  }

  private static final MethodRef FIRST = new MethodRef(Prices.class.getName(), "first", "()I");

  private static Calls session(Path file, Optional<TraceEvent.ImmutableOrder> order, int expected) {
    var state = new Snapshot(List.of(), List.of(new Value.Null()));
    var outcome =
        new Outcome.Returned(
            new Snapshot(List.of(), List.of(new Value.Primitive(PrimitiveType.INT, expected))));
    var call =
        new CallRecord(
            1,
            OptionalLong.empty(),
            FIRST,
            1,
            "test",
            0,
            0,
            new CallSite("Test", "test", "", 0),
            new Ambient("en", "UTC", Map.of()),
            state,
            List.of(),
            outcome,
            state,
            List.of());
    try (var sink = TraceFile.create(file)) {
      sink.accept(new TraceEvent.SessionStarted(TraceFile.VERSION, "test", 1, false, order));
      sink.accept(new TraceEvent.CallRecorded(call));
      sink.accept(new TraceEvent.SessionEnded(1, 0));
    }
    return Calls.recorded(file, FIRST::equals);
  }

  @Test
  void startupOrderAppliesToBothVersionsPredicatesAndGeneration(@TempDir Path dir)
      throws Exception {
    var cp = List.of(Path.of(System.getProperty("checks")));
    var gate = new Gate(cp, cp, List.of(), Duration.ofSeconds(30));
    var rule = new Contracts.Contract(FIRST, Condition.pin(cp, Prices.class.getName() + "#agrees"));
    var rules = new Contracts(List.of(rule), List.of(rule), List.of());
    // On JDK 17 and 21 these three keys occupy buckets 1, 3 and 5 out of six.
    // Start just before bucket 3 and advance, or start at zero and walk backwards.
    var forward =
        session(
            dir.resolve("forward"),
            Optional.of(new TraceEvent.ImmutableOrder(0x40000000L, true)),
            33);
    var backward = session(dir.resolve("backward"), Optional.empty(), 55);
    var first = gate.check(forward, rules).report();
    assertEquals(
        Policy.Vote.ACCEPT,
        first.verdict().decision(),
        () -> first.example().toString() + " " + forward.read().immutableOrder());
    var second = gate.check(backward, rules).report();
    assertEquals(
        Policy.Vote.ACCEPT, second.verdict().decision(), () -> second.example().toString());
    assertNotEquals(first.facts().rows().get(0).key(), second.facts().rows().get(0).key());
    var source = forward.read();
    var batch = CallGenerator.generate(source, cp, gate.timeout(), 1, 1);
    assertEquals(source.immutableOrder(), batch.read().immutableOrder());
    assertEquals(source.calls().get(0).outcome(), batch.read().calls().get(0).outcome());
  }
}
