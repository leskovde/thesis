package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/**
 * Lambdas of the state before that the replay never read. The call cannot have changed what only
 * they lead to, so if the recording shows a change there, another thread made it.
 *
 * @param outcome their nodes in the observed outcome
 * @param after their nodes in the observed state after
 * @param lambdas how many there were, and where
 */
public record UnreadLambdas(List<Integer> outcome, List<Integer> after, Untouched lambdas) {
  public static final UnreadLambdas NONE = new UnreadLambdas(List.of(), List.of(), Untouched.NONE);

  public UnreadLambdas {
    outcome = List.copyOf(outcome);
    after = List.copyOf(after);
  }

  /** A recorded and an observed graph without what the unread lambdas captured. */
  record Pair(Snapshot expected, Snapshot actual) {}

  static Pair without(Snapshot expected, Snapshot actual, List<Integer> unread) {
    if (unread.isEmpty()) return new Pair(expected, actual);
    Map<Integer, Integer> matching = matching(expected, actual, unread);
    return new Pair(closed(expected, matching.values()), closed(actual, matching.keySet()));
  }

  private record Step(Value expected, Value actual) {}

  /** The recorded lambda in the place of each unread one, unless there is another. */
  private static Map<Integer, Integer> matching(
      Snapshot expected, Snapshot actual, List<Integer> unread) {
    Map<Integer, Integer> found = new HashMap<>();
    Set<Integer> wanted = Set.copyOf(unread);
    BitSet seen = new BitSet();
    Queue<Step> pending = new ArrayDeque<>();
    pair(expected.roots(), actual.roots(), pending);
    pair(statics(expected), statics(actual), pending);
    while (!pending.isEmpty()) {
      Step step = pending.remove();
      if (!(step.expected instanceof Value.Ref left)
          || !(step.actual instanceof Value.Ref right)
          || seen.get(right.node())) continue;
      seen.set(right.node());
      HeapNode a = expected.nodes().get(left.node());
      HeapNode b = actual.nodes().get(right.node());
      if (!wanted.contains(right.node()))
        pair(Snapshot.references(a), Snapshot.references(b), pending);
      else if (a instanceof HeapNode.Lambda && close(a).equals(close(b)))
        found.put(right.node(), left.node());
    }
    return found;
  }

  private static List<Value> statics(Snapshot graph) {
    return graph.statics().stream().map(Snapshot.StaticField::value).toList();
  }

  private static void pair(List<Value> left, List<Value> right, Queue<Step> pending) {
    for (int i = 0; i < Math.min(left.size(), right.size()); i++)
      pending.add(new Step(left.get(i), right.get(i)));
  }

  private static Snapshot closed(Snapshot graph, Collection<Integer> lambdas) {
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    // One recorded lambda may be in the places of two unread ones.
    new HashSet<>(lambdas).forEach(i -> nodes.set(i, close(nodes.get(i))));
    return new Snapshot(nodes, graph.roots(), graph.statics());
  }

  /** Says which lambda it is, and that nobody looked inside. */
  private static HeapNode close(HeapNode node) {
    HeapNode.Lambda lambda = (HeapNode.Lambda) node;
    return new HeapNode.Opaque(
        lambda.type() + lambda.interfaces() + lambda.implementation(), "unread lambda");
  }
}
