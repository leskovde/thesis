package cz.cuni.mff.d3s.autodebugger.trace;

/**
 * Port through which a recorder hands over events. Implementations are thread-safe, keep the order
 * in which events were accepted, and throw rather than lose an event silently.
 */
public interface TraceSink extends AutoCloseable {
  void accept(TraceEvent event);

  /** Makes every accepted event durable and releases resources. Closing twice is harmless. */
  @Override
  void close();
}
