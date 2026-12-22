package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * The queue between the application's threads and the writer. Adding never waits for the writer:
 * the lock is only held to append to a list or to swap it.
 */
final class Outbox {
  /** Either an event ready to write or a call that still has to be converted. */
  sealed interface Item permits Ready, FinishedCall {}

  record Ready(TraceEvent event) implements Item {}

  private final int capacity;
  private final long weightLimit;
  private List<Item> items = new ArrayList<>();
  private int calls;
  private long weight;
  private boolean isClosed;

  /**
   * @param capacity how many finished calls may wait
   * @param weightLimit how much copied state may wait, in {@code RawGraph.weight} units; protects
   *     the application's heap when the waiting calls are large
   */
  Outbox(int capacity, long weightLimit) {
    this.capacity = capacity;
    this.weightLimit = weightLimit;
  }

  synchronized boolean isFull() {
    return calls >= capacity || weight >= weightLimit;
  }

  /** False when the call was not accepted and must be counted as dropped. */
  synchronized boolean offer(FinishedCall call) {
    if (isClosed || isFull()) {
      return false;
    }
    calls++;
    weight += call.weight();
    items.add(call);
    notifyAll();
    return true;
  }

  /**
   * Adds an event, always accepted, and runs {@code change} at the same position in the trace: no
   * call that depends on the change can be added before the event.
   */
  synchronized void publish(TraceEvent event, Runnable change) {
    change.run();
    items.add(new Ready(event));
    notifyAll();
  }

  /** Accepts the last items regardless of capacity; anything later is refused. */
  synchronized void close(List<Item> last) {
    items.addAll(last);
    isClosed = true;
    notifyAll();
  }

  /** Everything that is waiting, after at most {@code millis}. */
  synchronized List<Item> take(long millis) throws InterruptedException {
    long deadline = System.nanoTime() + millis * 1_000_000;
    long left = millis;
    while (items.isEmpty() && !isClosed && left > 0) {
      wait(left);
      left = (deadline - System.nanoTime()) / 1_000_000;
    }
    List<Item> taken = items;
    items = new ArrayList<>();
    calls = 0;
    weight = 0;
    return taken;
  }

  /** True once closed and emptied. */
  synchronized boolean isDone() {
    return isClosed && items.isEmpty();
  }
}
