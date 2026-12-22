package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.List;

/**
 * What a request to install probes led to. The same facts are in the trace.
 *
 * @param waiting patterns with no matching class loaded yet; they take effect when one is
 */
public record ProbeReport(
    List<MethodRef> installed, List<Failure> failed, List<MethodPattern> waiting) {
  /** A method that is not being recorded. */
  public record Failure(MethodRef method, String reason) {}

  public ProbeReport {
    installed = List.copyOf(installed);
    failed = List.copyOf(failed);
    waiting = List.copyOf(waiting);
  }
}
