package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.List;
import java.util.OptionalLong;

/**
 * Everything observed about one call. This is the unit of recording, replay, comparison and
 * evidence.
 *
 * @param id unique within a session, increasing in order of entry
 * @param parent the enclosing recorded call on the same thread
 * @param before receiver (Null for static methods and constructors) then arguments, at entry
 * @param after the same roots at exit; a constructor's first root is the constructed object
 */
public record CallRecord(
    long id,
    OptionalLong parent,
    MethodRef method,
    long threadId,
    String threadName,
    long startNanos,
    long durationNanos,
    CallSite caller,
    Ambient ambient,
    Snapshot before,
    List<Interaction> interactions,
    Outcome outcome,
    Snapshot after,
    List<Loss> losses) {
  public CallRecord {
    interactions = List.copyOf(interactions);
    losses = List.copyOf(losses);
    if (before.roots().isEmpty()) {
      throw new IllegalArgumentException("a call has at least a receiver slot");
    }
    if (parent.isPresent() && parent.getAsLong() >= id) {
      throw new IllegalArgumentException("a parent call starts before its child");
    }
    boolean opaque = !before.isComplete() || !after.isComplete();
    if (opaque && losses.isEmpty()) {
      throw new IllegalArgumentException("an incomplete snapshot must be declared as a loss");
    }
  }

  /** Only complete records may be used as evidence. */
  public boolean isComplete() {
    return losses.isEmpty()
        && interactions.stream().allMatch(crossing -> crossing.losses().isEmpty())
        && !(outcome instanceof Outcome.Unfinished);
  }
}
