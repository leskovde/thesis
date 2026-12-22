package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.contrast.Neighbours;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import java.util.stream.Stream;

/** One small edit at a time. These are challenges to a predicate, never executions. */
final class Mutations {
  private Mutations() {}

  static Stream<CallRecord> inputs(CallRecord c) {
    return variants(c, c.before(), 12).map(s -> replace(c, s, c.outcome(), c.after()));
  }

  static Stream<CallRecord> behaviours(CallRecord c) {
    Stream<CallRecord> outcomes = Stream.empty();
    if (c.outcome() instanceof Outcome.Returned r) {
      if (!r.result().roots().isEmpty()) {
        var graph = r.result();
        // Neighbours leaves the receiver alone. The result is a value, not a receiver.
        var wrapped = new Snapshot(graph.nodes(), List.of(new Value.Null(), graph.roots().get(0)));
        outcomes =
            variants(c, wrapped, 16)
                .map(
                    s ->
                        with(
                            c,
                            new Outcome.Returned(new Snapshot(s.nodes(), s.roots().subList(1, 2))),
                            c.after()));
      }
      outcomes = Stream.concat(outcomes, Stream.of(with(c, failure(), c.after())));
    } else if (c.outcome() instanceof Outcome.Threw t) {
      outcomes =
          variants(c, t.throwable(), 8)
              .map(s -> with(c, new Outcome.Threw(t.type(), s), c.after()));
      if (!t.type().equals(IllegalStateException.class.getName()))
        outcomes = Stream.concat(outcomes, Stream.of(with(c, failure(), c.after())));
    }
    return Stream.concat(outcomes, variants(c, c.after(), 8).map(s -> with(c, c.outcome(), s)));
  }

  // An ordinary exception without a stack, message, cause or suppressed exceptions.
  private static Outcome.Threw failure() {
    var fields =
        List.of("cause", "detailMessage", "suppressedExceptions").stream()
            .map(n -> new HeapNode.Field(Throwable.class.getName(), n, new Value.Null()))
            .toList();
    String type = IllegalStateException.class.getName();
    return new Outcome.Threw(
        type,
        new Snapshot(List.of(new HeapNode.Instance(type, fields)), List.of(new Value.Ref(0))));
  }

  private static Stream<Snapshot> variants(CallRecord c, Snapshot graph, int limit) {
    if (graph.roots().isEmpty() || tooLarge(graph)) return Stream.empty();
    return Neighbours.generate(replace(c, graph, c.outcome(), c.after()), List.of(), 1)
        .limit(limit)
        .map(Neighbours.Neighbour::before);
  }

  // The number of nodes alone misses a large primitive array in one node.
  private static boolean tooLarge(Snapshot graph) {
    long size = (long) graph.roots().size() + graph.statics().size() + graph.nodes().size();
    for (HeapNode node : graph.nodes()) {
      if (node instanceof HeapNode.Array a) size += a.elements().size();
      else if (node instanceof HeapNode.Instance i) size += i.fields().size();
      else if (node instanceof HeapNode.Hashed h) size += 2L * h.entries().size();
      if (size > 4096) return true;
    }
    return size > 4096;
  }

  static CallRecord with(CallRecord c, Outcome outcome, Snapshot after) {
    return replace(c, c.before(), outcome, after);
  }

  private static CallRecord replace(
      CallRecord c, Snapshot before, Outcome outcome, Snapshot after) {
    return new CallRecord(
        c.id(),
        c.parent(),
        c.method(),
        c.threadId(),
        c.threadName(),
        c.startNanos(),
        c.durationNanos(),
        c.caller(),
        c.ambient(),
        before,
        List.of(),
        outcome,
        after,
        c.losses());
  }
}
