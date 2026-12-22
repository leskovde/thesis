package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.List;

/** What evidence can support. Versions are indices into {@link Evidence#versions()}. */
public sealed interface Claim {
  /** The call does again what its record says. */
  record Reproduces(int version, long call) implements Claim {}

  /** The recorded call misses the class that is looked for, and the changed one hits it. */
  record Flips(int version, Change change) implements Claim {}

  /** The same, and without any one of the edits the call still misses. */
  record FlipsMinimally(int version, Change change) implements Claim {}

  /** The change is one edit of a number, and undoing it in another call makes that one miss. */
  record Reverses(int version, Change change, long other) implements Claim {}

  /** From one version to another, of these calls exactly the listed ones behave differently. */
  record ChangesExactly(int from, int to, List<Long> calls, List<Long> changed) implements Claim {
    public ChangesExactly {
      calls = List.copyOf(calls);
      changed = List.copyOf(changed);
    }
  }

  /**
   * Another claim, some of whose states had gaps: places whose content was not recorded, and that
   * the replays did not read. A claim that is not wrapped in this says that there were none.
   *
   * @param gaps the most that one state had
   */
  record WithGaps(int gaps, Claim claim) implements Claim {
    /** How many gaps the checker counts in a state. */
    public static int in(Snapshot state) {
      return Gaps.count(state);
    }

    public WithGaps {
      if (gaps < 1 || claim instanceof WithGaps)
        throw new IllegalArgumentException("gaps are declared once, and only if there are any");
    }
  }
}
