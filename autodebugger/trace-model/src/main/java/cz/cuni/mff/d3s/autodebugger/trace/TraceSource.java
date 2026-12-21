package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.stream.Stream;

/** Port through which recorded events are read back, in the order they were accepted. */
public interface TraceSource {
  /**
   * Reads all intact events lazily; the caller closes the stream. A trace that was cut short yields
   * every intact event and no {@link TraceEvent.SessionEnded}.
   */
  Stream<TraceEvent> events();
}
