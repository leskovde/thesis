package cz.cuni.mff.d3s.autodebugger.trace;

/** How a call ended. */
public sealed interface Outcome {
  /** Normal return; the snapshot has one root, or none for {@code void}. */
  record Returned(Snapshot result) implements Outcome {
    public Returned {
      if (result.roots().size() > 1) {
        throw new IllegalArgumentException("a call returns at most one value");
      }
    }
  }

  /** The call threw. The snapshot has the throwable as its only root, without its stack trace. */
  record Threw(String type, Snapshot throwable) implements Outcome {
    public Threw {
      if (throwable.roots().size() != 1) {
        throw new IllegalArgumentException("a thrown call has exactly one throwable");
      }
    }
  }

  /** Recording stopped before the call finished, so its outcome is unknown. */
  record Unfinished() implements Outcome {}
}
