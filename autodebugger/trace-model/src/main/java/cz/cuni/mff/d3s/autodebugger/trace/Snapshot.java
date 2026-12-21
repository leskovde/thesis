package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.List;

/**
 * A self-contained object graph. Aliasing and cycles are preserved because objects are nodes and
 * references are indices.
 *
 * @param roots entry points, by position (for a call: the receiver, then each argument)
 */
public record Snapshot(List<HeapNode> nodes, List<Value> roots) {
  public Snapshot {
    nodes = List.copyOf(nodes);
    roots = List.copyOf(roots);
    int size = nodes.size();
    roots.forEach(value -> requireInside(value, size));
    for (HeapNode node : nodes) {
      references(node).forEach(value -> requireInside(value, size));
    }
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
