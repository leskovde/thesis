package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.TraceSink;
import java.util.Collection;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** The background thread that turns copied state into model values and writes them. */
final class TraceWriter extends Thread {
  private static final long TICK_MILLIS = 250;

  private final Outbox outbox;
  private final TraceSink sink;
  private final CallTracker tracker;
  private final Collection<Probe> probes;
  private final Runnable eachTick;
  private long recorded;
  private long dropped;
  private volatile @Nullable Throwable failure;

  /**
   * @param probes every probe there has been, updated by the session
   * @param eachTick regular work for the session, done between writes
   */
  TraceWriter(
      Outbox outbox,
      TraceSink sink,
      CallTracker tracker,
      Collection<Probe> probes,
      Runnable eachTick) {
    super("auto-debugger-writer");
    this.outbox = outbox;
    this.sink = sink;
    this.tracker = tracker;
    this.probes = probes;
    this.eachTick = eachTick;
    setDaemon(true);
    setContextClassLoader(null);
  }

  /** The counts are only final after the thread has ended. */
  long recorded() {
    return recorded;
  }

  long dropped() {
    return dropped;
  }

  /** Why the trace is incomplete, or null. */
  @Nullable Throwable failure() {
    return failure;
  }

  @Override
  public void run() {
    tracker.exemptThisThread();
    try (sink) {
      while (!outbox.isDone()) {
        for (Outbox.Item item : outbox.take(TICK_MILLIS)) {
          write(item);
        }
        writeDropped();
        eachTick.run();
      }
      sink.accept(new TraceEvent.SessionEnded(recorded, dropped));
    } catch (Throwable problem) {
      // Without SessionEnded, readers see that the trace was cut short.
      failure = problem;
      tracker.stop();
    }
  }

  private void write(Outbox.Item item) {
    if (item instanceof Outbox.Ready ready) {
      sink.accept(ready.event());
      if (ready.event() instanceof TraceEvent.CallsDropped gone) {
        dropped += gone.count();
      }
      return;
    }
    FinishedCall call = (FinishedCall) item;
    try {
      sink.accept(new TraceEvent.CallRecorded(call.toRecord()));
      recorded++;
    } catch (RuntimeException | OutOfMemoryError refusal) {
      // If the sink itself is broken, this throws as well and ends the recording.
      drop(call.probe().method(), 1, "not writable: " + refusal.getMessage());
    }
  }

  private void writeDropped() {
    for (Probe probe : probes) {
      for (Map.Entry<String, Long> each : probe.takeDropped().entrySet()) {
        drop(probe.method(), each.getValue(), each.getKey());
      }
    }
  }

  private void drop(MethodRef method, long count, String reason) {
    sink.accept(new TraceEvent.CallsDropped(method, count, reason));
    dropped += count;
  }
}
