package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Shared steps of the scenario tests. */
final class ScenarioRuns {
  static final int OPERATIONS = 4000;

  private ScenarioRuns() {}

  /** What one run showed. Calls are sorted, without sequence and thread. */
  record Observed(Map<String, Long> complaints, List<String> calls, List<GroundTruthCall> raw) {
    long complaintCount() {
      return complaints.values().stream().mapToLong(Long::longValue).sum();
    }
  }

  static Observed observe(Scenario scenario, Variant variant, int jdk) {
    try (RunningTarget target =
        Launch.of(scenario, variant)
            .on(Jdk.of(jdk))
            // short-lived JVMs side by side: the optimising compiler would not pay off
            .withJvmOptions("-XX:TieredStopAtLevel=1")
            .start()) {
      target.run(OPERATIONS);
      List<GroundTruthCall> calls = target.groundTruth();
      return new Observed(
          target.complaints().stream()
              .collect(Collectors.groupingBy(Complaint::kind, Collectors.counting())),
          calls.stream().map(GroundTruthCall::withoutScheduling).sorted().toList(),
          calls);
    }
  }

  /** Thousands of calls, of which only a few make a user complain. */
  static void assertOnlyAFewComplaints(Observed buggy) {
    assertTrue(buggy.calls().size() > 1000, () -> "calls: " + buggy.calls().size());
    assertTrue(
        buggy.complaintCount() >= 5 && buggy.complaintCount() < OPERATIONS / 20,
        () -> "complaints: " + buggy.complaints());
  }

  /** The same seed gives the same calls; only scheduling may differ. */
  static void assertRepeatable(Scenario scenario, int jdk, Observed first) {
    Observed second = observe(scenario, Variant.BUGGY, jdk);
    assertEquals(first.calls(), second.calls());
    assertEquals(first.complaints(), second.complaints());
  }
}
