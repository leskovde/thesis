package cz.cuni.mff.d3s.autodebugger.agent;

/**
 * Limits that keep the target application responsive. Going over one is declared in the trace.
 *
 * @param nodesPerSnapshot objects, array elements and container entries copied per snapshot; beyond
 *     it objects are opaque, with a {@code SIZE_LIMIT} loss
 * @param callsPerSecond recorded calls per method per second; the others are counted as dropped
 * @param queueSize finished calls waiting to be written; when full, calls are counted as dropped
 */
public record Budgets(int nodesPerSnapshot, int callsPerSecond, int queueSize) {
  public static final Budgets DEFAULT = new Budgets(20_000, 1_000, 1_024);

  public Budgets {
    if (nodesPerSnapshot < 1 || callsPerSecond < 1 || queueSize < 1) {
      throw new IllegalArgumentException("budgets must be positive");
    }
  }
}
