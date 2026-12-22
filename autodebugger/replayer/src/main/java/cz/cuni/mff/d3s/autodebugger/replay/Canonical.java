package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * CanonicalForm without what says nothing about the program: why the recorder left an object out
 * (this can change during a call), the order in which Map.of and Set.of iterate (every JVM picks
 * its own), and whether the mark of an {@link EmptySlot} has a name (this depends on the recorder).
 */
final class Canonical {
  private Canonical() {}

  static boolean equivalent(Snapshot left, Snapshot right) {
    return of(left).equals(of(right));
  }

  static Snapshot of(Snapshot graph) {
    if (graph.nodes().stream().noneMatch(Canonical::varies)) return CanonicalForm.of(graph);
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    // Contents usually follow their containers, so nested sets are sorted before outer ones.
    for (int i = nodes.size() - 1; i >= 0; i--) {
      HeapNode node = nodes.get(i);
      if (node instanceof HeapNode.Opaque)
        nodes.set(i, new HeapNode.Opaque(node.type(), Resources.identity(node).orElse("")));
      else if (EmptySlot.isNamed(node)) nodes.set(i, new HeapNode.Instance(node.type(), List.of()));
      else if (node instanceof HeapNode.Hashed hashed && varies(node))
        nodes.set(i, new HeapNode.Hashed(node.type(), sorted(hashed.entries(), nodes)));
    }
    return CanonicalForm.of(new Snapshot(nodes, graph.roots(), graph.statics()));
  }

  /** Whether this JVM is known to iterate a restored object as the recorded JVM did. */
  static boolean keepsOrder(HeapNode node, Object restored, List<@Nullable Object> keys) {
    if (node instanceof HeapNode.Hashed && immutable(node.type()))
      return Containers.isOrdered(restored, keys);
    // Its fields do not tell which of two elements comes first.
    return !node.type().equals("java.util.ImmutableCollections$Set12")
        || ((Set<?>) restored).size() < 2;
  }

  static boolean immutable(String type) {
    return type.equals("java.util.ImmutableCollections$MapN")
        || type.equals("java.util.ImmutableCollections$SetN");
  }

  /** The same object with other values in its places. */
  static HeapNode holding(HeapNode node, List<Value> held) {
    if (node instanceof HeapNode.Instance instance) {
      List<HeapNode.Field> fields = new ArrayList<>();
      for (int i = 0; i < held.size(); i++) {
        HeapNode.Field field = instance.fields().get(i);
        fields.add(new HeapNode.Field(field.declaringClass(), field.name(), held.get(i)));
      }
      return new HeapNode.Instance(instance.type(), fields);
    }
    if (node instanceof HeapNode.Hashed) {
      List<HeapNode.Entry> entries = new ArrayList<>();
      for (int i = 0; i < held.size(); i += 2)
        entries.add(new HeapNode.Entry(held.get(i), held.get(i + 1)));
      return new HeapNode.Hashed(node.type(), entries);
    }
    return node instanceof HeapNode.Array ? new HeapNode.Array(node.type(), held) : node;
  }

  private static boolean varies(HeapNode node) {
    return node instanceof HeapNode.Opaque
        || EmptySlot.isNamed(node)
        || (node instanceof HeapNode.Hashed && immutable(node.type()));
  }

  private static List<HeapNode.Entry> sorted(List<HeapNode.Entry> entries, List<HeapNode> nodes) {
    Map<HeapNode.Entry, String> keys = new HashMap<>();
    for (var entry : entries) keys.put(entry, content(entry.key(), nodes));
    return entries.stream().sorted(Comparator.comparing(keys::get)).toList();
  }

  private static String content(Value key, List<HeapNode> nodes) {
    if (key instanceof Value.Ref ref && Snapshot.references(nodes.get(ref.node())).isEmpty())
      return nodes.get(ref.node()).toString();
    return CanonicalForm.of(new Snapshot(nodes, List.of(key))).toString();
  }
}
