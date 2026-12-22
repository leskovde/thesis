package cz.cuni.mff.d3s.autodebugger.replay;

public sealed interface Verdict {
  record Reproduced() implements Verdict {}

  record Diverged(String path) implements Verdict {}

  record NotComparable(String reason) implements Verdict {}
}
