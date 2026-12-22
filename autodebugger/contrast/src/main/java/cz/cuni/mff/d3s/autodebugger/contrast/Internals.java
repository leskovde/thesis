package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Set;

/**
 * Which objects are the insides of one JDK object. Its parts depend on each other, like the size of
 * a list and its array, so an input that changes only some of them could never exist. Contents that
 * a list merely holds are not part of it. Keys that an application class orders are not covered.
 */
final class Internals {
  /** Any object may be at any position of these. In others the position means something. */
  private static final Set<String> SEQUENCES =
      Set.of(
          "java.util.ArrayList",
          "java.util.Arrays$ArrayList",
          "java.util.ArrayDeque",
          "java.util.Vector",
          "java.util.ImmutableCollections$ListN",
          "java.util.concurrent.CopyOnWriteArrayList");

  private static final List<String> JDK = List.of("java.", "javax.", "jdk.", "sun.", "com.sun.");

  private final int[] part;

  /** Arrays of sequences. */
  private final BitSet loose = new BitSet();

  Internals(Snapshot graph) {
    List<HeapNode> nodes = graph.nodes();
    part = new int[nodes.size()];
    for (int i = 0; i < part.length; i++) part[i] = isJdk(nodes.get(i)) ? i : -1;
    for (HeapNode node : nodes)
      if (SEQUENCES.contains(node.type()))
        for (Value value : Snapshot.references(node))
          if (value instanceof Value.Ref ref && nodes.get(ref.node()) instanceof HeapNode.Array)
            loose.set(ref.node());
    boolean changed = true;
    while (changed) {
      changed = false;
      for (int i = 0; i < part.length; i++) {
        if (part[i] < 0) continue;
        for (Value value : Snapshot.references(nodes.get(i)))
          if (value instanceof Value.Ref ref && belongs(i, nodes.get(ref.node())))
            changed |= join(i, ref.node());
      }
    }
  }

  /** The same number for all parts of one JDK object, and -1 for everything else. */
  int of(int node) {
    return node < 0 || node >= part.length ? -1 : part[node];
  }

  boolean isAlone(int node) {
    return Arrays.stream(part).filter(p -> p == part[node]).count() == 1;
  }

  private static boolean isJdk(HeapNode node) {
    return node instanceof HeapNode.Instance && JDK.stream().anyMatch(node.type()::startsWith);
  }

  private boolean belongs(int holder, HeapNode held) {
    if (loose.get(holder)) return false;
    return held instanceof HeapNode.Array || held instanceof HeapNode.Text || isJdk(held);
  }

  private boolean join(int a, int b) {
    int from = part[b];
    int to = part[a];
    if (from == to) return false;
    if (from < 0) {
      part[b] = to;
      return true;
    }
    int least = Math.min(from, to);
    for (int i = 0; i < part.length; i++) if (part[i] == from || part[i] == to) part[i] = least;
    return true;
  }
}
