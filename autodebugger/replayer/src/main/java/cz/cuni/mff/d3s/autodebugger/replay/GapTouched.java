package cz.cuni.mff.d3s.autodebugger.replay;

/** Ends a replay. An Error, because applications retry and log mere exceptions. */
final class GapTouched extends Error {
  GapTouched(String reason) {
    super(reason);
  }
}
