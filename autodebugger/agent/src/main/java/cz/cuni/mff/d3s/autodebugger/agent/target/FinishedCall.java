package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.capture.RawGraph;
import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.Interaction;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import org.jspecify.annotations.Nullable;

/** Everything copied during one call, not yet in the form of the model. */
record FinishedCall(
    Probe probe,
    long id,
    OptionalLong parent,
    long threadId,
    String threadName,
    long startNanos,
    long durationNanos,
    CallSite caller,
    Ambient ambient,
    RawGraph before,
    List<RawCrossing> crossings,
    RawOutcome outcome,
    @Nullable RawGraph after,
    List<Loss> losses)
    implements Outbox.Item {

  /**
   * How a call ended.
   *
   * @param thrownType class name of the throwable, or null when the call returned
   * @param value the result or the throwable; null when the call has not ended
   */
  record RawOutcome(@Nullable String thrownType, @Nullable RawGraph value) {
    static final RawOutcome UNFINISHED = new RawOutcome(null, null);

    Outcome toOutcome(String where, List<Loss> losses) {
      if (value == null) {
        return new Outcome.Unfinished();
      }
      Snapshot snapshot = value.toSnapshot(where, losses);
      return thrownType == null
          ? new Outcome.Returned(snapshot)
          : new Outcome.Threw(thrownType, snapshot);
    }
  }

  record RawCrossing(
      MethodRef method, RawGraph arguments, RawOutcome outcome, @Nullable RawGraph after) {
    Interaction toInteraction() {
      List<Loss> losses = new ArrayList<>();
      return new Interaction(
          method,
          arguments.toSnapshot("before", losses),
          outcome.toOutcome("outcome", losses),
          snapshot(after, losses),
          losses);
    }

    long weight() {
      return arguments.bytes() + FinishedCall.weight(outcome.value) + FinishedCall.weight(after);
    }
  }

  /** The same call with its duration, which is measured before the copying at exit. */
  FinishedCall after(long nanos) {
    return new FinishedCall(
        probe,
        id,
        parent,
        threadId,
        threadName,
        startNanos,
        nanos,
        caller,
        ambient,
        before,
        crossings,
        outcome,
        after,
        losses);
  }

  long weight() {
    long weight = before.bytes() + weight(outcome.value) + weight(after);
    for (RawCrossing crossing : crossings) {
      weight += crossing.weight();
    }
    return weight;
  }

  CallRecord toRecord() {
    List<Loss> all = new ArrayList<>(losses);
    Snapshot entry = before.toSnapshot("before", all);
    Outcome end = outcome.toOutcome("outcome", all);
    Snapshot exit = snapshot(after, all);
    return new CallRecord(
        id,
        parent,
        probe.method(),
        threadId,
        threadName,
        startNanos,
        durationNanos,
        caller,
        ambient,
        entry,
        crossings.stream().map(RawCrossing::toInteraction).toList(),
        end,
        exit,
        all);
  }

  private static Snapshot snapshot(@Nullable RawGraph graph, List<Loss> losses) {
    return graph == null ? new Snapshot(List.of(), List.of()) : graph.toSnapshot("after", losses);
  }

  private static long weight(@Nullable RawGraph graph) {
    return graph == null ? 0 : graph.bytes();
  }
}
