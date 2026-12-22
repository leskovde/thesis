package cz.cuni.mff.d3s.autodebugger.replay;

import java.util.Optional;

public sealed interface Verdict {
  /**
   * Same outcome and same state after.
   *
   * @param gaps what the record did not know, and the replay did not need
   */
  record Reproduced(Untouched gaps) implements Verdict {
    public Reproduced() {
      this(Untouched.NONE);
    }
  }

  record Diverged(String path) implements Verdict {}

  /**
   * No answer.
   *
   * @param gap the place that must be recorded to get an answer, if that is what was missing
   */
  record NotComparable(String reason, Optional<Gap> gap) implements Verdict {
    public NotComparable(String reason) {
      this(reason, Optional.empty());
    }
  }
}
