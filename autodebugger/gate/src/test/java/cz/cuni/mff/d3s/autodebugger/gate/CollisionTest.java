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

    static int digits(Map<String, String> labels) {
      return Integer.parseInt(String.join("", labels.values()));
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
    assertAccepted("first", 1, input, new TraceEvent.ImmutableOrder(1, false));
  }

  @Test
  void iterationMayStartInTheMiddleOfAClusterOfCollidingKeys() throws Exception {
    // Three keys of one hash, inserted in this order, are next to each other in a table of six.
    List<String> keys = List.of("AaAa", "BBBB", "AaBB");
    int home = Math.floorMod("AaAa".hashCode(), 6);
    long startsAtFirst = ((((long) home) << 32) + 5) / 6;
    long startsAtLast = ((((long) (home + 2) % 6) << 32) + 5) / 6;
    // A walk steps before it reads, so these start behind the first key and before the last one.
    assertAccepted(
        "digits", 231, map(keys, 1, 2, 0), new TraceEvent.ImmutableOrder(startsAtFirst, true));
    assertAccepted(
        "digits", 213, map(keys, 1, 0, 2), new TraceEvent.ImmutableOrder(startsAtLast, false));
  }

  /** An immutable map from these keys to 1, 2, 3, as a walk in this order recorded it. */
  private static Snapshot map(List<String> keys, int... walked) {
    List<HeapNode.Entry> entries = new ArrayList<>();
    List<HeapNode> nodes = new ArrayList<>();
    for (int i : walked) {
      nodes.add(new HeapNode.Text(keys.get(i)));
      nodes.add(new HeapNode.Text(Integer.toString(i + 1)));
      entries.add(new HeapNode.Entry(new Value.Ref(nodes.size() - 1), new Value.Ref(nodes.size())));
    }
    nodes.add(0, new HeapNode.Hashed("java.util.ImmutableCollections$MapN", entries));
    return new Snapshot(nodes, List.of(new Value.Null(), new Value.Ref(0)));
  }

  private static void assertAccepted(
      String method, int result, Snapshot input, TraceEvent.ImmutableOrder order) throws Exception {
    var outcome =
        new Outcome.Returned(
            new Snapshot(List.of(), List.of(new Value.Primitive(PrimitiveType.INT, result))));
    var call =
        new CallRecord(
            1,
            OptionalLong.empty(),
            new MethodRef(Prices.class.getName(), method, "(Ljava/util/Map;)I"),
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
    Calls calls = () -> new Recording(List.of(call), Set.of(), 0, List.of(), Optional.of(order));
    var cp = List.of(Path.of(System.getProperty("checks")));
    var gate = new Gate(cp, cp, List.of(), Duration.ofSeconds(30));
    var verdict =
        gate.check(calls, new Contracts(List.of(), List.of(), List.of())).report().verdict();
    assertEquals(Policy.Vote.ACCEPT, verdict.decision(), verdict::toString);
  }
}
