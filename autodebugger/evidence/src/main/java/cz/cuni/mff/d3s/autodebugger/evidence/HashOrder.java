package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/**
 * Hash containers whose keys got new fields. The order in which they iterate follows from the hash,
 * and that from fields nobody compares. So their entries are sorted by what is compared.
 */
public final class HashOrder {
  private static final Set<String> UNORDERED =
      Set.of("java.util.HashMap", "java.util.HashSet", "java.util.concurrent.ConcurrentHashMap");

  private HashOrder() {}

  /**
   * The same graph with sorted entries where a key is or leads to an object with a field declared
   * by one of these classes.
   */
  public static Snapshot without(Set<String> classes, Snapshot graph) {
    if (classes.isEmpty()) return graph;
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    BitSet affected = affected(classes, nodes);
    // Contents usually follow their containers, so nested ones are sorted before outer ones.
    for (int i = nodes.size() - 1; i >= 0; i--) {
      if (!(nodes.get(i) instanceof HeapNode.Hashed hashed)
          || !UNORDERED.contains(hashed.type())
          || hashed.entries().stream()
              .noneMatch(e -> e.key() instanceof Value.Ref ref && affected.get(ref.node())))
        continue;
      IdentityHashMap<HeapNode.Entry, String> texts = new IdentityHashMap<>();
      for (var entry : hashed.entries())
        texts.put(entry, text(entry.key(), nodes) + " = " + text(entry.value(), nodes));
      List<HeapNode.Entry> entries = new ArrayList<>(hashed.entries());
      entries.sort(Comparator.comparing(texts::get));
      nodes.set(i, new HeapNode.Hashed(hashed.type(), entries));
    }
    return new Snapshot(nodes, graph.roots(), graph.statics());
  }

  /** The same for what a call returned or threw. */
  public static Outcome without(Set<String> classes, Outcome outcome) {
    if (outcome instanceof Outcome.Returned r)
      return new Outcome.Returned(without(classes, r.result()));
    if (outcome instanceof Outcome.Threw t)
      return new Outcome.Threw(t.type(), without(classes, t.throwable()));
    return outcome;
  }

  /** Objects that have, or lead to one that has, a field of these classes. */
  private static BitSet affected(Set<String> classes, List<HeapNode> nodes) {
    List<List<Integer>> holders = new ArrayList<>();
    nodes.forEach(node -> holders.add(new ArrayList<>()));
    BitSet found = new BitSet();
    Deque<Integer> pending = new ArrayDeque<>();
    for (int i = 0; i < nodes.size(); i++) {
      for (Value value : Snapshot.references(nodes.get(i)))
        if (value instanceof Value.Ref ref) holders.get(ref.node()).add(i);
      if (classes.contains(nodes.get(i).type())
          || (nodes.get(i) instanceof HeapNode.Instance object
              && object.fields().stream().anyMatch(f -> classes.contains(f.declaringClass()))))
        pending.add(i);
    }
    while (!pending.isEmpty()) {
      int node = pending.remove();
      if (found.get(node)) continue;
      found.set(node);
      pending.addAll(holders.get(node));
    }
    return found;
  }

  /** What a value leads to, whatever the numbers of the nodes. */
  private static String text(Value value, List<HeapNode> nodes) {
    StringBuilder text = new StringBuilder();
    Map<Integer, Integer> numbers = new HashMap<>();
    Deque<Integer> pending = new ArrayDeque<>();
    add(value, numbers, pending, text);
    while (!pending.isEmpty()) {
      HeapNode node = nodes.get(pending.remove());
      List<Value> held = Snapshot.references(node);
      text.append('|').append(held.isEmpty() ? node.toString() : node.type());
      for (Value each : held) add(each, numbers, pending, text);
    }
    return text.toString();
  }

  private static void add(
      Value value, Map<Integer, Integer> numbers, Deque<Integer> pending, StringBuilder text) {
    text.append(',');
    if (!(value instanceof Value.Ref ref)) {
      text.append(value);
      return;
    }
    Integer number = numbers.get(ref.node());
    if (number == null) {
      number = numbers.size();
      numbers.put(ref.node(), number);
      pending.add(ref.node());
    }
    text.append('#').append(number);
  }
}
