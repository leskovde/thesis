package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Decides whether two snapshots describe the same state. Nodes are renumbered in breadth-first
 * order from the roots, then the static fields, and unreachable nodes are removed, so two snapshots
 * are equivalent exactly when their canonical forms are equal: same values, same shape, same
 * aliasing.
 */
public final class CanonicalForm {
  private CanonicalForm() {}

  public static boolean equivalent(Snapshot left, Snapshot right) {
    return of(left).equals(of(right));
  }

  public static Snapshot of(Snapshot snapshot) {
    int[] renumbered = new int[snapshot.nodes().size()];
    Arrays.fill(renumbered, -1);
    List<Integer> order = new ArrayList<>();
    List<Value> roots = visit(snapshot.roots(), renumbered, order);
    List<Value> held =
        visit(
            snapshot.statics().stream().map(Snapshot.StaticField::value).toList(),
            renumbered,
            order);
    List<Snapshot.StaticField> statics = new ArrayList<>(held.size());
    for (int i = 0; i < held.size(); i++) {
      Snapshot.StaticField field = snapshot.statics().get(i);
      statics.add(new Snapshot.StaticField(field.declaringClass(), field.name(), held.get(i)));
    }
    List<HeapNode> nodes = new ArrayList<>();
    // `order` grows while it is walked: this is the breadth-first queue.
    for (int next = 0; next < order.size(); next++) {
      HeapNode node = snapshot.nodes().get(order.get(next));
      nodes.add(withReferences(node, visit(Snapshot.references(node), renumbered, order)));
    }
    return new Snapshot(nodes, roots, statics);
  }

  private static List<Value> visit(List<Value> values, int[] renumbered, List<Integer> order) {
    List<Value> result = new ArrayList<>(values.size());
    for (Value value : values) {
      if (value instanceof Value.Ref ref) {
        if (renumbered[ref.node()] < 0) {
          renumbered[ref.node()] = order.size();
          order.add(ref.node());
        }
        result.add(new Value.Ref(renumbered[ref.node()]));
      } else {
        result.add(value);
      }
    }
    return result;
  }

  private static HeapNode withReferences(HeapNode node, List<Value> values) {
    if (node instanceof HeapNode.Instance instance) {
      List<HeapNode.Field> fields = new ArrayList<>(values.size());
      for (int i = 0; i < values.size(); i++) {
        HeapNode.Field field = instance.fields().get(i);
        fields.add(new HeapNode.Field(field.declaringClass(), field.name(), values.get(i)));
      }
      return new HeapNode.Instance(instance.type(), fields);
    }
    if (node instanceof HeapNode.Array array) {
      return new HeapNode.Array(array.type(), values);
    }
    if (node instanceof HeapNode.Hashed hashed) {
      List<HeapNode.Entry> entries = new ArrayList<>(values.size() / 2);
      for (int i = 0; i < values.size(); i += 2) {
        entries.add(new HeapNode.Entry(values.get(i), values.get(i + 1)));
      }
      return new HeapNode.Hashed(hashed.type(), entries);
    }
    if (node instanceof HeapNode.Lambda lambda) {
      return new HeapNode.Lambda(
          lambda.createdIn(), lambda.interfaces(), lambda.implementation(), values);
    }
    return node;
  }
}
