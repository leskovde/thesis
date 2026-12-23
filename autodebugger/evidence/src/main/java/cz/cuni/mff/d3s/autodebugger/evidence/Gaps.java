package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;
import java.util.stream.Stream;

/**
 * Places of a state from which a replay must not load, because what they lead to was not recorded:
 * an opaque object, or an object of the JDK that reaches one through JDK code only. Nobody notices
 * what JDK code reads.
 */
final class Gaps {
  private final Snapshot state;

  /** Nodes that no place may be read for. */
  private final BitSet missing = new BitSet();

  Gaps(Snapshot state) {
    this.state = state;
    List<HeapNode> nodes = state.nodes();
    List<List<Integer>> readers = new ArrayList<>();
    nodes.forEach(node -> readers.add(new ArrayList<>()));
    // Everything that reaches an opaque object through JDK code, if JDK code gets hold of it.
    BitSet reaching = new BitSet();
    Deque<Integer> todo = new ArrayDeque<>();
    for (int i = 0; i < nodes.size(); i++) {
      for (Value value : readByJdk(nodes.get(i)))
        if (value instanceof Value.Ref ref) readers.get(ref.node()).add(i);
      if (nodes.get(i) instanceof HeapNode.Opaque) {
        reaching.set(i);
        todo.add(i);
      }
    }
    while (!todo.isEmpty())
      for (int reader : readers.get(todo.remove())) {
        if (reaching.get(reader)) continue;
        reaching.set(reader);
        todo.add(reader);
      }
    // The elements of an array are places of their own, unless a JDK object holds the array.
    reaching.stream().filter(i -> !(nodes.get(i) instanceof HeapNode.Array)).forEach(missing::set);
  }

  /** The values that JDK code may load from this object, given that it can reach the object. */
  private static List<Value> readByJdk(HeapNode node) {
    if (node instanceof HeapNode.Instance object)
      return object.fields().stream()
          .filter(field -> isJdk(field.declaringClass()))
          .map(HeapNode.Field::value)
          .toList();
    // It passes what it captured to the method behind it, and nothing else reads that.
    if (node instanceof HeapNode.Lambda lambda && !isJdk(lambda.implementation().className()))
      return List.of();
    return Snapshot.references(node);
  }

  private static boolean isJdk(String type) {
    return Stream.of("java.", "javax.", "jdk.", "sun.", "com.sun.").anyMatch(type::startsWith);
  }

  static int count(Snapshot state) {
    return new Gaps(state).count();
  }

  /** The gaps that application code can come to without reading another one. */
  int count() {
    int gaps = 0;
    BitSet seen = new BitSet();
    Deque<Value> todo = new ArrayDeque<>(state.roots());
    state.statics().forEach(field -> todo.add(field.value()));
    while (!todo.isEmpty()) {
      if (!(todo.remove() instanceof Value.Ref ref)) continue;
      if (missing.get(ref.node())) gaps++;
      else if (!seen.get(ref.node())) {
        seen.set(ref.node());
        todo.addAll(Snapshot.references(state.nodes().get(ref.node())));
      }
    }
    return gaps;
  }

  boolean leadsToOne(List<Value> values) {
    return values.stream().anyMatch(v -> v instanceof Value.Ref ref && missing.get(ref.node()));
  }

  /**
   * True if nothing but gaps of the state before is missing afterwards. A run that reads no gap
   * cannot make more of them, so others are losses of the recorder.
   */
  static boolean explainLosses(Snapshot before, Outcome outcome, Snapshot after) {
    if (!Behaviour.namesWhatItHolds(outcome)) return false;
    Snapshot result = Behaviour.held(outcome);
    if (before.isComplete() && after.isComplete() && result.isComplete()) return true;
    int gaps = count(before);
    return gaps > 0
        && count(after) <= gaps
        && count(result) <= gaps
        && !new Gaps(result).leadsToOne(result.roots());
  }

  /** The same for a record, whose losses must all be marked as opaque objects in its states. */
  static boolean explainLosses(CallRecord call) {
    if (call.outcome() instanceof Outcome.Unfinished
        || call.interactions().stream().anyMatch(crossing -> !crossing.losses().isEmpty())
        || !explainLosses(call.before(), call.outcome(), call.after())) return false;
    long marks =
        Stream.of(call.before(), call.after(), Behaviour.held(call.outcome()))
            .flatMap(snapshot -> snapshot.nodes().stream())
            .filter(HeapNode.Opaque.class::isInstance)
            .count();
    return call.losses().size() <= marks
        && call.losses().stream().noneMatch(loss -> loss.kind() == Loss.Kind.RECORDER_ERROR);
  }
}
