package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.util.List;

/**
 * Claims, and the recorded calls and trials that are to support them. Nothing in it is trusted.
 *
 * @param versions names of the program versions that were run
 * @param notes about the search, for readers; the checker ignores them
 */
public record Evidence(
    List<String> versions,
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
