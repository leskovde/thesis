package cz.cuni.mff.d3s.autodebugger.gate;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class CollisionTest {
  static class Prices {
    static int first(Map<String, String> labels) {
      var key = labels.keySet().iterator().next();
      return key.equals("BB") && "second".equals(labels.get(key)) ? 1 : 0;
    }
  }

  @Test
  void backwardsIterationReversesAClusterOfCollidingKeys() throws Exception {
    // "Aa" and "BB" have the same hash. Inserting Aa first puts it in bucket 0
    // and BB in bucket 1. Walking backwards from bucket 0 visits BB first.
    var input =
        new Snapshot(
            List.of(
                new HeapNode.Hashed(
                    "java.util.ImmutableCollections$MapN",
                    List.of(
                        new HeapNode.Entry(new Value.Ref(1), new Value.Ref(2)),
                        new HeapNode.Entry(new Value.Ref(3), new Value.Ref(4)))),
                new HeapNode.Text("BB"),
                new HeapNode.Text("second"),
                new HeapNode.Text("Aa"),
                new HeapNode.Text("first")),
            List.of(new Value.Null(), new Value.Ref(0)));
    var outcome =
        new Outcome.Returned(
            new Snapshot(List.of(), List.of(new Value.Primitive(PrimitiveType.INT, 1))));
    var call =
        new CallRecord(
            1,
            OptionalLong.empty(),
            new MethodRef(Prices.class.getName(), "first", "(Ljava/util/Map;)I"),
            1,
            "test",
            0,
            0,
            new CallSite("Test", "test", "", 0),
            new Ambient("en", "UTC", Map.of()),
            input,
            List.of(),
            outcome,
            input,
            List.of());
    Calls calls =
        () ->
            new Recording(
                List.of(call),
                Set.of(),
                0,
                List.of(),
                Optional.of(new TraceEvent.ImmutableOrder(1, false)));
    var cp = List.of(Path.of(System.getProperty("checks")));
    var gate = new Gate(cp, cp, List.of(), Duration.ofSeconds(30));
    var verdict =
        gate.check(calls, new Contracts(List.of(), List.of(), List.of())).report().verdict();
    assertEquals(Policy.Vote.ACCEPT, verdict.decision(), verdict::toString);
  }
}
