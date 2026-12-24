package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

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
   * Version {@code from} does not do on these calls what their records say, but the same in two
   * replays of the recorded input. Of them exactly the listed ones behave differently in version
   * {@code to}. Nothing here is about what happened when the calls were recorded. No proof covers
   * the rule for this.
   */
  record ChangesRebased(int from, int to, List<Long> calls, List<Long> changed) implements Claim {
    public ChangesRebased {
      calls = List.copyOf(calls);
      changed = List.copyOf(changed);
    }
  }

  /** An instance field that only one of two versions has. */
  record NewField(String declaringClass, String name) {}

  /**
   * Another claim about two versions, of which nobody compared all: the second version has these
   * fields in addition, and the trials do not show what they held. Nor is the order compared in
   * which a hash container iterates whose keys have such fields. No proof covers the rule for this.
   */
  record LeavingOut(List<NewField> fields, Claim claim) implements Claim {
    public LeavingOut {
      fields = List.copyOf(fields);
      if (fields.isEmpty() || !(claim instanceof ChangesExactly || claim instanceof ChangesRebased))
        throw new IllegalArgumentException("only a comparison of versions can leave out fields");
    }

    Set<String> classes() {
      return fields.stream().map(NewField::declaringClass).collect(Collectors.toSet());
    }
  }

  /**
   * A condition is not true exactly when a call of this method goes wrong. From the changed state,
   * or the recorded one if there are no edits, it holds although the call hits (it is too wide), or
   * does not hold although the call misses (too narrow). No proof covers the rule for this yet.
   *
   * @param holds the value of the condition
   */
  record Refutes(int version, Change change, Condition condition, boolean holds) implements Claim {}

  /**
   * A predicate over the state before a call, by the text its author wrote and the digest of what
   * that compiles to. The text is for comparison only: code from a file is never run.
   */
  record Condition(String source, MethodRef method, String sha256) {
    public Condition {
      if (!sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Expected SHA-256");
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
      return Gaps.count(CanonicalForm.of(state));
    }

    public WithGaps {
      if (gaps < 1 || claim instanceof WithGaps)
        throw new IllegalArgumentException("gaps are declared once, and only if there are any");
    }

    /** Wraps a claim about this state if the state has gaps. */
    public static Claim ifAny(Snapshot state, Claim claim) {
      int gaps = in(state);
      return gaps == 0 ? claim : new WithGaps(gaps, claim);
    }
  }
}
