package cz.cuni.mff.d3s.autodebugger.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which places count as gaps, by example and against a slow definition by recursion. */
class GapsTest {
  private static final HeapNode SOCKET = new HeapNode.Opaque("java.net.Socket", "a socket");

  private static HeapNode app(int... held) {
    return object("shop.Order", "shop.Order", held);
  }

  private static HeapNode list(int elements) {
    return object("java.util.ArrayList", "java.util.ArrayList", elements);
  }

  private static HeapNode object(String type, String declaring, int... held) {
    List<HeapNode.Field> fields = new ArrayList<>();
    for (int node : held)
      fields.add(new HeapNode.Field(declaring, "f" + fields.size(), new Value.Ref(node)));
    return new HeapNode.Instance(type, fields);
  }

  private static HeapNode array(int... held) {
    List<Value> values = new ArrayList<>();
    for (int node : held) values.add(new Value.Ref(node));
    return new HeapNode.Array("[Ljava.lang.Object;", values);
  }

  /** The number of gaps that are reached from node 0. */
  private static int gaps(HeapNode... nodes) {
    return Gaps.count(new Snapshot(List.of(nodes), List.of(new Value.Ref(0))));
  }

  @Test
  void everyPlaceThatLeadsToAnOpaqueObjectIsAGap() {
    assertEquals(0, gaps(app(1), app()));
    assertEquals(1, gaps(app(1), SOCKET));
    assertEquals(2, gaps(app(1, 1), SOCKET), "one object, two places");
    assertEquals(1, gaps(SOCKET), "an argument");
    assertEquals(0, gaps(app(), app(2), SOCKET), "nothing leads there");
    assertEquals(1, gaps(app(1), app(0, 2), SOCKET), "a cycle");
    assertEquals(2, gaps(array(1, 1), SOCKET), "elements that the application reads");
    Value.Ref socket = new Value.Ref(0);
    var field = new Snapshot.StaticField("shop.Log", "file", socket);
    assertEquals(
        1, Gaps.count(new Snapshot(List.of(SOCKET), List.of(new Value.Null()), List.of(field))));
  }

  @Test
  void aJdkObjectThatReachesAGapThroughJdkCodeIsOne() {
    assertEquals(1, gaps(app(1), list(2), array(3, 3), SOCKET), "the place of the list");
    assertEquals(1, gaps(app(1), list(2), array(3), list(4), array(5), SOCKET), "a list of lists");
    assertEquals(1, gaps(app(1), list(2), array(1, 3), SOCKET), "a list that holds itself");
    assertEquals(1, gaps(app(1), list(2), array(3), app(4), SOCKET), "read by application code");
    assertEquals(2, gaps(app(1, 2), list(2), array(3), SOCKET), "also held by the application");
    assertEquals(1, gaps(app(1), object("shop.Orders", "java.util.ArrayList", 2), SOCKET));
    var entry = new HeapNode.Entry(new Value.Ref(2), new Value.Null());
    HeapNode set = new HeapNode.Hashed("java.util.HashSet", List.of(entry, entry));
    assertEquals(1, gaps(app(1), set, SOCKET), "a set");
  }

  private static HeapNode lambda(String behind, int... held) {
    return new HeapNode.Lambda(
        "shop.Order",
        List.of("java.util.function.Supplier"),
        new MethodRef(behind, "get", "()V"),
        Snapshot.references(array(held)));
  }

  @Test
  void twoLambdasWithTheSameCodeAreTheSamePlace() {
    HeapNode header = State.header(lambda("shop.Order", 1));
    assertEquals(header, State.header(lambda("shop.Order", 2)));
    assertNotEquals(header, State.header(lambda("shop.Shelf", 1)));
  }

  @Test
  void aLambdaGivesWhatItCapturedToTheMethodBehindIt() {
    assertEquals(0, gaps(app(1), lambda("shop.Order", 2), app()));
    assertEquals(2, gaps(app(1), lambda("shop.Order", 2, 2), SOCKET), "read by application code");
    assertEquals(1, gaps(app(1), lambda("java.util.Map", 2, 2), SOCKET), "read by JDK code");
  }

  @Test
  void agreesWithTheDefinition() {
    Random random = new Random(71);
    int with = 0;
    for (int i = 0; i < 20_000; i++) {
      Snapshot state = random(random);
      Set<List<Integer>> places = new HashSet<>();
      for (int root = 0; root < state.roots().size(); root++)
        places(state, List.of(-1, root), state.roots().get(root), places, new HashSet<>());
      assertEquals(places.size(), Gaps.count(state), state::toString);
      if (!places.isEmpty()) with++;
    }
    System.out.println("20000 states, " + with + " with gaps");
    assertTrue(with > 5_000 && with < 15_000, "" + with);
  }

  /** Follows every reference that is no gap. */
  private static void places(
      Snapshot state,
      List<Integer> place,
      Value value,
      Set<List<Integer>> gaps,
      Set<Integer> seen) {
    if (!(value instanceof Value.Ref ref)) return;
    HeapNode node = state.nodes().get(ref.node());
    if (!(node instanceof HeapNode.Array) && lost(state, ref.node(), new HashSet<>())) {
      gaps.add(place);
      return;
    }
    if (!seen.add(ref.node())) return;
    List<Value> values = Snapshot.references(node);
    for (int i = 0; i < values.size(); i++)
      places(state, List.of(ref.node(), i), values.get(i), gaps, seen);
  }

  /** Can JDK code that has this object come to an opaque one? */
  private static boolean lost(Snapshot state, int at, Set<Integer> tried) {
    HeapNode node = state.nodes().get(at);
    if (node instanceof HeapNode.Opaque) return true;
    if (!tried.add(at)) return false;
    if (node instanceof HeapNode.Instance && !node.type().startsWith("java.")) return false;
    return Snapshot.references(node).stream()
        .anyMatch(v -> v instanceof Value.Ref ref && lost(state, ref.node(), tried));
  }

  private static Snapshot random(Random random) {
    int size = 1 + random.nextInt(10);
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < size; i++) {
      int[] held = random.ints(random.nextInt(4), 0, size).toArray();
      nodes.add(
          switch (random.nextInt(8)) {
            case 0 -> SOCKET;
            case 1, 2 -> array(held);
            case 3, 4 -> object("java.util.ArrayList", "java.util.ArrayList", held);
            default -> app(held);
          });
    }
    return new Snapshot(nodes, List.of(new Value.Ref(0), new Value.Ref(random.nextInt(size))));
  }
}
