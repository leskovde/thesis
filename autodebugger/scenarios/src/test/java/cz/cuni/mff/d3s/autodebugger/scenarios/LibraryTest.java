package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LibraryTest {
  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void finesFollowTheServersCalendarInsteadOfTheBranchs(int jdk) {
    var buggy = ScenarioRuns.observe(Scenario.LIBRARY, Variant.BUGGY, jdk);
    ScenarioRuns.assertOnlyAFewComplaints(buggy);
    assertEquals(
        Set.of("WRONG_FINE_PRAGUE", "WRONG_FINE_CHICAGO", "WRONG_FINE_TOKYO"),
        buggy.complaints().keySet());

    assertEquals(Map.of(), ScenarioRuns.observe(Scenario.LIBRARY, Variant.FIXED, jdk).complaints());
    // hard-coding the head office's zone leaves the other branches wrong
    assertEquals(
        Set.of("WRONG_FINE_CHICAGO", "WRONG_FINE_TOKYO"),
        ScenarioRuns.observe(Scenario.LIBRARY, Variant.WRONG_FIX, jdk).complaints().keySet());

    ScenarioRuns.assertRepeatable(Scenario.LIBRARY, jdk, buggy);
  }
}
