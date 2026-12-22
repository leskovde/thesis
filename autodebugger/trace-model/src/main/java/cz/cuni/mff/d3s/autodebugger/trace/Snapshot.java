package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.Comparator;
import java.util.List;

/**
 * A self-contained object graph. Aliasing and cycles are preserved because objects are nodes and
 * references are indices.
 *
 * @param roots entry points, by position (for a call: the receiver, then each argument)
 * @param statics further entry points, by name: static fields that are part of this state. They
 *     share the graph with the roots, so an argument that is also held by a static field is one
 *     node. The list holds the fields the recorder knows about and is not a promise that no other
 *     static field was read.
 */
public record Snapshot(List<HeapNode> nodes, List<Value> roots, List<StaticField> statics) {
  /** A static field and what it held. */
  public record StaticField(String declaringClass, String name, Value value) {}

  public Snapshot {
    nodes = List.copyOf(nodes);
    roots = List.copyOf(roots);
    statics =
        statics.stream()
            .sorted(
                Comparator.comparing(StaticField::declaringClass).thenComparing(StaticField::name))
            .toList();
    int size = nodes.size();
    roots.forEach(value -> requireInside(value, size));
    statics.forEach(field -> requireInside(field.value(), size));
    for (HeapNode node : nodes) {
      references(node).forEach(value -> requireInside(value, size));
    }
  }

  /** A state without static fields. */
  public Snapshot(List<HeapNode> nodes, List<Value> roots) {
    this(nodes, roots, List.of());
  }

  /** The values a node points to, in a fixed order. */
  public static List<Value> references(HeapNode node) {
    if (node instanceof HeapNode.Instance instance) {
      return instance.fields().stream().map(HeapNode.Field::value).toList();
    }
    if (node instanceof HeapNode.Array array) {
      return array.elements();
    }
    if (node instanceof HeapNode.Hashed hashed) {
      return hashed.entries().stream()
          .flatMap(entry -> List.of(entry.key(), entry.value()).stream())
          .toList();
    }
    if (node instanceof HeapNode.Lambda lambda) {
      return lambda.captured();
    }
    return List.of();
  }

  /** True when every object was saved faithfully. */
  public boolean isComplete() {
    return nodes.stream().noneMatch(HeapNode.Opaque.class::isInstance);
  }

  private static void requireInside(Value value, int size) {
    if (value instanceof Value.Ref ref && ref.node() >= size) {
      throw new IllegalArgumentException(
          "dangling reference to node " + ref.node() + " of " + size);
    }
  }
}
