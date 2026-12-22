package cz.cuni.mff.d3s.autodebugger.contrast;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

class DifferenceProperties {
  @Property
  void fullAndPartialPlans(@ForAll long seed) {
    Random random = new Random(seed);
    Snapshot a = graph(random);
    Snapshot b = graph(random);
    Difference plan = Difference.between(a, b);
    assertEquals(CanonicalForm.of(b), plan.apply(plan.indices()));
    assertEquals(CanonicalForm.of(a), plan.apply(List.of()));
    assertEquals(List.of(), Difference.between(a, CanonicalForm.of(a)).edits());
    assertEquals(plan.edits(), Difference.between(CanonicalForm.of(a), b).edits());
    List<Integer> subset = new ArrayList<>(plan.indices());
    subset.removeIf(i -> random.nextBoolean());
    Snapshot partial = plan.apply(subset);
    Collections.shuffle(subset, random);
    assertEquals(CanonicalForm.of(partial), plan.apply(subset));
  }

  @Example
  void importsShareACycleWithAnExistingNode() {
    Value.Ref old = new Value.Ref(0);
    Value.Ref fresh = new Value.Ref(1);
    Value absent = new Value.Null();
    Snapshot a =
        new Snapshot(List.of(new HeapNode.Array("A", List.of(old))), List.of(old, absent, absent));
    Snapshot b =
        new Snapshot(
            List.of(
                new HeapNode.Array("A", List.of(fresh)),
                new HeapNode.Array("B", List.of(old, fresh))),
            List.of(old, fresh, fresh));
    Difference plan = Difference.between(a, b);
    assertEquals(3, plan.edits().size());
    assertEquals(b, plan.apply(plan.indices()));
    assertEquals(new Snapshot(a.nodes(), List.of(old, absent, absent)), plan.apply(List.of()));
    assertEquals(
        new Snapshot(List.of(a.nodes().get(0), b.nodes().get(1)), b.roots()),
        plan.apply(List.of(0, 1)));
  }

  static Snapshot graph(Random random) {
    int n = 1 + random.nextInt(10);
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      List<Value> slots = values(random, n);
      nodes.add(
          switch (random.nextInt(7)) {
            case 0 -> new HeapNode.Text("name" + random.nextInt(4));
            case 1 -> new HeapNode.EnumConstant("E", "X" + random.nextInt(3));
            case 2 ->
                new HeapNode.Instance(
                    "C",
                    List.of(new HeapNode.Field("C", "next", new Value.Ref(random.nextInt(n)))));
            case 3 ->
                new HeapNode.Hashed(
                    "M",
                    slots.stream()
                        .map(v -> new HeapNode.Entry(v, new Value.Ref(random.nextInt(n))))
                        .toList());
            default -> new HeapNode.Array("A", slots);
          });
    }
    List<Snapshot.StaticField> fields = new ArrayList<>();
    for (Value value : values(random, n)) {
      fields.add(new Snapshot.StaticField("C" + random.nextInt(2), "f" + fields.size(), value));
    }
    return new Snapshot(nodes, values(random, n), fields);
  }

  private static List<Value> values(Random random, int n) {
    List<Value> values = new ArrayList<>();
    for (int i = random.nextInt(7); i > 0; i--) {
      values.add(
          switch (random.nextInt(5)) {
            case 0 -> new Value.Null();
            case 1 -> new Value.Primitive(PrimitiveType.INT, random.nextInt(4));
            default -> new Value.Ref(random.nextInt(n));
          });
    }
    return values;
  }

  @Example
  void deepCycleNeedsOnlyOnePath() {
    int n = 10000;
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < n; i++)
      nodes.add(new HeapNode.Array("A", List.of(new Value.Ref((i + 1) % n))));
    List<Value> roots = List.of(new Value.Null(), new Value.Ref(0));
    Snapshot cycle = new Snapshot(nodes, roots);
    nodes.set(n - 1, new HeapNode.Array("A", List.of(new Value.Null())));
    Snapshot chain = new Snapshot(nodes, roots);
    Difference plan = Difference.between(cycle, chain);
    assertEquals(1, plan.edits().size());
    assertEquals("arg[0]" + "[0]".repeat(n), plan.edits().get(0).path());
    assertEquals(chain, plan.apply(List.of(0)));
  }

  @Example
  void mapEntriesStayAtomicAcrossPositionalChanges() {
    HeapNode.Entry a = new HeapNode.Entry(Calls.number(1), Calls.number(5));
    HeapNode.Entry b = new HeapNode.Entry(Calls.number(2), Calls.number(6));
    HeapNode.Entry c = new HeapNode.Entry(Calls.number(3), Calls.number(7));
    HeapNode.Entry updated = new HeapNode.Entry(Calls.number(4), Calls.number(8));
    List<Value> roots = List.of(new Value.Null(), new Value.Ref(0));
    Snapshot before = new Snapshot(List.of(new HeapNode.Hashed("M", List.of(a, b))), roots);
    Snapshot after = new Snapshot(List.of(new HeapNode.Hashed("M", List.of(updated, c, b))), roots);
    Difference plan = Difference.between(before, after);
    assertEquals(List.of("arg[0][0]", "arg[0][1]"), plan.edits().stream().map(Edit::path).toList());
    Snapshot inserted = new Snapshot(List.of(new HeapNode.Hashed("M", List.of(a, c, b))), roots);
    assertEquals(inserted, plan.apply(List.of(1)));
    assertEquals(after, plan.apply(List.of(1, 0)));
    assertEquals(before, Difference.between(inserted, before).apply(List.of(0)));
  }
}
