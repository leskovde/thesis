package cz.cuni.mff.d3s.autodebugger.agent;

import java.nio.file.Path;
import java.util.List;

/**
 * What to record and where.
 *
 * @param trace file to create; written by the target JVM, so the target must be able to reach it
 */
public record RecorderConfig(Path trace, List<MethodPattern> probes, Budgets budgets) {
  public RecorderConfig {
    trace = trace.toAbsolutePath();
    probes = List.copyOf(probes);
  }
}
