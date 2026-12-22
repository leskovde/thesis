package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.Field;
import java.util.*;

/**
 * {@code List.of(x)} and {@code Set.of(x)} fill their second slot with an object that only its
 * identity tells from an element. Some recordings show it as a plain {@code Object}, so a list
 * restored with any other object there would have two elements.
 */
final class EmptySlot {
  private static final Set<String> PAIRS =
      Set.of("java.util.ImmutableCollections$List12", "java.util.ImmutableCollections$Set12");

  private EmptySlot() {}

  /** The node of that object, or -1. */
  static int find(Snapshot graph) {
    List<HeapNode> nodes = graph.nodes();
    Set<Integer> second = new TreeSet<>();
    Set<Value> elsewhere = new HashSet<>(graph.roots());
    graph.statics().forEach(field -> elsewhere.add(field.value()));
    for (HeapNode node : nodes) {
      if (!(node instanceof HeapNode.Instance pair) || !PAIRS.contains(node.type())) {
        elsewhere.addAll(Snapshot.references(node));
        continue;
      }
      for (HeapNode.Field field : pair.fields())
        if (field.name().equals("e1")
            && field.value() instanceof Value.Ref ref
            && nodes.get(ref.node()) instanceof HeapNode.Instance held
            && held.type().equals("java.lang.Object")) second.add(ref.node());
        else elsewhere.add(field.value());
    }
    // An object that the program uses elsewhere is its own.
    second.removeIf(node -> elsewhere.contains(new Value.Ref(node)));
    if (second.size() > 1)
      throw new IllegalArgumentException("Cannot tell which plain Object marks an empty slot");
    return second.isEmpty() ? -1 : second.iterator().next();
  }

  static boolean isNamed(HeapNode node) {
    return node instanceof HeapNode.StaticConstant constant
        && constant.declaringClass().equals("java.util.ImmutableCollections")
        && constant.field().equals("EMPTY");
  }

  static Object value() throws ReflectiveOperationException {
    Field field = Class.forName("java.util.ImmutableCollections").getDeclaredField("EMPTY");
    field.setAccessible(true);
    return field.get(null);
  }
}
