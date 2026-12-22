package cz.cuni.mff.d3s.autodebugger.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

/** Laws of state equivalence, on random graphs with sharing, cycles and garbage. */
class CanonicalFormProperties {
  @Property
  void normalisingTwiceChangesNothing(@ForAll long seed, @ForAll @IntRange(max = 12) int size) {
    Snapshot once = CanonicalForm.of(randomGraph(new Random(seed), size));
    assertEquals(once, CanonicalForm.of(once));
  }

  @Property
  void renumberingNodesNeverMatters(@ForAll long seed, @ForAll @IntRange(max = 12) int size) {
    Random random = new Random(seed);
    Snapshot graph = randomGraph(random, size);
    assertTrue(CanonicalForm.equivalent(graph, shuffled(graph, random)));
  }

  @Example
  void sharedAndCopiedObjectsAreDifferentStates() {
    HeapNode empty = new HeapNode.Array("[I", List.of());
    Snapshot shared = new Snapshot(List.of(empty), List.of(new Value.Ref(0), new Value.Ref(0)));
    Snapshot copied =
        new Snapshot(List.of(empty, empty), List.of(new Value.Ref(0), new Value.Ref(1)));
    assertFalse(CanonicalForm.equivalent(shared, copied));
  }

  @Example
  void staticStateIsPartOfTheState() {
    HeapNode empty = new HeapNode.Array("[I", List.of());
    List<HeapNode> nodes = List.of(empty, empty);
    List<Value> roots = List.of(new Value.Ref(0));
    Snapshot aliased =
        new Snapshot(
            nodes, roots, List.of(new Snapshot.StaticField("C", "cache", new Value.Ref(0))));
    Snapshot separate =
        new Snapshot(
            nodes, roots, List.of(new Snapshot.StaticField("C", "cache", new Value.Ref(1))));
    assertFalse(CanonicalForm.equivalent(aliased, separate));
    assertFalse(CanonicalForm.equivalent(aliased, new Snapshot(nodes, roots)));
  }

  private static Snapshot randomGraph(Random random, int size) {
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < size; i++) {
      List<Value> values = randomValues(random, size);
      nodes.add(
          random.nextInt(4) == 0
              ? lambda(values)
              : new HeapNode.Array("[Ljava.lang.Object;", values));
    }
    List<Value> held = randomValues(random, size);
    List<Snapshot.StaticField> statics = new ArrayList<>();
    for (int i = 0; i < held.size(); i++) {
      statics.add(new Snapshot.StaticField("C", "field" + i, held.get(i)));
    }
    return new Snapshot(nodes, randomValues(random, size), statics);
  }

  private static HeapNode lambda(List<Value> captured) {
    return new HeapNode.Lambda("C", List.of("I"), new MethodRef("C", "lambda$0", "()V"), captured);
  }

  private static List<Value> randomValues(Random random, int size) {
    List<Value> values = new ArrayList<>();
    for (int i = random.nextInt(4); i > 0; i--) {
      values.add(
          size == 0 || random.nextInt(4) == 0
              ? new Value.Null()
              : new Value.Ref(random.nextInt(size)));
    }
    return values;
  }

  private static Snapshot shuffled(Snapshot graph, Random random) {
    List<Integer> position = new ArrayList<>();
    for (int i = 0; i < graph.nodes().size(); i++) {
      position.add(i);
    }
    Collections.shuffle(position, random);
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    for (int i = 0; i < position.size(); i++) {
      HeapNode old = graph.nodes().get(i);
      List<Value> moved = move(Snapshot.references(old), position);
      nodes.set(
          position.get(i),
          old instanceof HeapNode.Lambda ? lambda(moved) : new HeapNode.Array(old.type(), moved));
    }
    List<Snapshot.StaticField> statics = new ArrayList<>();
    for (Snapshot.StaticField field : graph.statics()) {
      Value moved = move(List.of(field.value()), position).get(0);
      statics.add(new Snapshot.StaticField(field.declaringClass(), field.name(), moved));
    }
    Collections.shuffle(statics, random);
    return new Snapshot(nodes, move(graph.roots(), position), statics);
  }

  private static List<Value> move(List<Value> values, List<Integer> position) {
    return values.stream()
        .map(v -> v instanceof Value.Ref ref ? new Value.Ref(position.get(ref.node())) : v)
        .toList();
  }
}
