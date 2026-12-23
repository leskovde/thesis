package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/** Names places in a snapshot with the paths that the recorder's RawGraph writes into losses. */
final class Places {
  private final Snapshot graph;
  private final String where;
  private final int[] parents;
  private final String[] steps;

  /** The places of a state: receiver, arguments and static fields. */
  Places(Snapshot graph, String where) {
    this(graph, where, "");
  }

  /** The places of an outcome. */
  Places(Outcome outcome, String where) {
    this(outcome, Compare.state(outcome), where);
  }

  /** The places of an outcome whose nodes were renumbered. */
  Places(Outcome outcome, Snapshot graph, String where) {
    this(graph, where, root(outcome));
  }

  private Places(Snapshot graph, String where, String only) {
    this.graph = graph;
    this.where = where;
    parents = new int[graph.nodes().size()];
    steps = new String[parents.length];
    Queue<Integer> found = new ArrayDeque<>();
    roots(graph, only).forEach((name, value) -> discover(value, -1, name, found));
    while (!found.isEmpty()) {
      int node = found.remove();
      HeapNode holder = graph.nodes().get(node);
      List<Value> held = Snapshot.references(holder);
      for (int i = 0; i < held.size(); i++)
        if (held.get(i) instanceof Value.Ref) discover(held.get(i), node, step(holder, i), found);
    }
  }

  private void discover(Value value, int parent, String step, Queue<Integer> found) {
    if (!(value instanceof Value.Ref ref) || steps[ref.node()] != null) return;
    parents[ref.node()] = parent;
    steps[ref.node()] = step;
    found.add(ref.node());
  }

  /** The shortest way to a node. */
  String of(int node) {
    Deque<String> path = new ArrayDeque<>();
    if (node < 0) return where;
    for (int at = node; at >= 0; at = parents[at]) path.push(steps[at]);
    return where + "/" + String.join("", path);
  }

  /** The first unsaved object that matters, if any. */
  Optional<Gap> firstOpaque(java.util.function.IntPredicate matters) {
    for (int i = 0; i < steps.length; i++)
      if (steps[i] != null && graph.nodes().get(i) instanceof HeapNode.Opaque && matters.test(i))
        return Optional.of(new Gap.Unread(of(i)));
    return Optional.empty();
  }

  /** Whether a path leads to unsaved objects only. Fields that shadow each other share a path. */
  static boolean leadsToOpaque(Snapshot graph, String path) {
    return leadsToOpaque(graph, "", path);
  }

  static boolean leadsToOpaque(Outcome outcome, String path) {
    return leadsToOpaque(Compare.state(outcome), root(outcome), path);
  }

  private static String root(Outcome outcome) {
    return outcome instanceof Outcome.Threw ? "thrown" : "result";
  }

  private static boolean leadsToOpaque(Snapshot graph, String only, String path) {
    record Position(Value value, int read) {}
    Deque<Position> pending = new ArrayDeque<>();
    roots(graph, only)
        .forEach(
            (name, value) -> {
              if (continues(path, 0, name)) pending.push(new Position(value, name.length()));
            });
    boolean found = false;
    while (!pending.isEmpty()) {
      Position at = pending.pop();
      if (!(at.value instanceof Value.Ref ref)) continue;
      HeapNode node = graph.nodes().get(ref.node());
      if (at.read == path.length()) {
        if (!(node instanceof HeapNode.Opaque)) return false;
        found = true;
        continue;
      }
      List<Value> held = Snapshot.references(node);
      for (int i = 0; i < held.size(); i++) {
        if (!(held.get(i) instanceof Value.Ref)) continue;
        String step = step(node, i);
        if (continues(path, at.read, step))
          pending.push(new Position(held.get(i), at.read + step.length()));
      }
    }
    return found;
  }

  private static boolean continues(String path, int from, String step) {
    int end = from + step.length();
    return path.startsWith(step, from)
        && (end == path.length() || path.charAt(end) == '.' || path.charAt(end) == '[');
  }

  private static Map<String, Value> roots(Snapshot graph, String only) {
    Map<String, Value> named = new LinkedHashMap<>();
    for (int i = 0; i < graph.roots().size(); i++) {
      String name = !only.isEmpty() ? only : i == 0 ? "this" : "arg[" + (i - 1) + "]";
      named.put(name, graph.roots().get(i));
    }
    for (var field : graph.statics())
      named.put("static " + field.declaringClass() + "." + field.name(), field.value());
    return named;
  }

  private static String step(HeapNode node, int position) {
    if (node instanceof HeapNode.Instance instance)
      return "." + instance.fields().get(position).name();
    if (node instanceof HeapNode.Hashed)
      return (position % 2 == 0 ? ".key[" : ".value[") + position / 2 + "]";
    if (node instanceof HeapNode.Lambda) return ".arg$" + (position + 1);
    return "[" + position + "]";
  }
}
