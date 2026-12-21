package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.List;

/**
 * One crossing of the boundary between the recorded call and the outside world (clock, random
 * numbers, files, network, database). Replay answers it from here instead of repeating the side
 * effect.
 *
 * @param arguments receiver (Null if static) then arguments, before the crossing
 * @param after the same roots afterwards, because e.g. {@code InputStream.read(byte[])} writes to
 *     them
 */
public record Interaction(
    MethodRef method, Snapshot arguments, Outcome outcome, Snapshot after, List<Loss> losses) {
  public Interaction {
    losses = List.copyOf(losses);
  }
}
