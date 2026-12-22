package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.Optional;

/** What a session writes, in order. */
public sealed interface TraceEvent {
  /**
   * First event of every session.
   *
   * @param immutableOrder how this JVM iterates {@code Set.of} and {@code Map.of}, if known
   */
  record SessionStarted(
      int formatVersion,
      String jvm,
      long pid,
      boolean attached,
      Optional<ImmutableOrder> immutableOrder)
      implements TraceEvent {
    public SessionStarted(int formatVersion, String jvm, long pid, boolean attached) {
      this(formatVersion, jvm, pid, attached, Optional.empty());
    }
  }

  /**
   * What each JVM draws at random when it starts: {@code SALT32L} and {@code REVERSE} of {@code
   * java.util.ImmutableCollections}. With them, the order of a collection follows from its
   * contents.
   */
  record ImmutableOrder(long salt, boolean isReversed) {}

  /** Calls to {@code method} are recorded from here on. */
  record ProbeInstalled(MethodRef method) implements TraceEvent {}

  /** A probe could not be installed; absence of calls must not be read as "never called". */
  record ProbeFailed(MethodRef method, String reason) implements TraceEvent {}

  record CallRecorded(CallRecord call) implements TraceEvent {}

  /** Calls that happened but were not recorded, e.g. because a budget was exhausted. */
  record CallsDropped(MethodRef method, long count, String reason) implements TraceEvent {}

  /** The original bytecode of {@code method} has been restored. */
  record ProbeRemoved(MethodRef method) implements TraceEvent {}

  /** Last event of a session that ended properly; its absence means the trace was cut short. */
  record SessionEnded(long recordedCalls, long droppedCalls) implements TraceEvent {}
}
