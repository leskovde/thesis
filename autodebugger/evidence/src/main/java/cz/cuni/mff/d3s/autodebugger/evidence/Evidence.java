package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent.ImmutableOrder;
import java.util.List;
import java.util.Optional;

/**
 * Claims, and the recorded calls and trials that are to support them. Nothing in it is trusted.
 *
 * @param versions names of the program versions that were run
 * @param order how the workers of all trials iterated {@code Set.of} and {@code Map.of}; a rerun
 *     has to do the same. Empty if the recording does not say
 * @param notes about the search, for readers; the checker ignores them
 */
public record Evidence(
    List<String> versions,
    Optional<ImmutableOrder> order,
    List<CallRecord> calls,
    Rule rule,
    List<Trial> trials,
    List<Claim> claims,
    String notes) {
  public Evidence {
    versions = List.copyOf(versions);
    calls = List.copyOf(calls);
    trials = List.copyOf(trials);
    claims = List.copyOf(claims);
  }
}
