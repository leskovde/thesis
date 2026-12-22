package cz.cuni.mff.d3s.autodebugger.agent;

import java.nio.file.Path;
import java.util.List;

/**
 * What to record and where.
 *
 * @param trace file to create; written by the target JVM, so the target must be able to reach it
 * @param statics further static fields to record, see {@link RecordingSession#captureStatics}
 */
public record RecorderConfig(
    Path trace, List<MethodPattern> probes, Budgets budgets, List<ExtraStatic> statics) {
  public RecorderConfig {
    trace = trace.toAbsolutePath();
    probes = List.copyOf(probes);
    statics = List.copyOf(statics);
  }

  public RecorderConfig(Path trace, List<MethodPattern> probes, Budgets budgets) {
    this(trace, probes, budgets, List.of());
  }
}
