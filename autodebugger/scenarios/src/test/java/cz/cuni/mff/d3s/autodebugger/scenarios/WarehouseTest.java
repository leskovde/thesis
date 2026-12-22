package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WarehouseTest {
  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void aFailedOrderLeavesItsLinesAndReservationsBehind(int jdk) {
    var buggy = ScenarioRuns.observe(Scenario.WAREHOUSE, Variant.BUGGY, jdk);
    ScenarioRuns.assertOnlyAFewComplaints(buggy);
    assertEquals(Set.of("WRONG_PARCEL", "PHANTOM_SHORTAGE"), buggy.complaints().keySet());

    assertEquals(
        Map.of(), ScenarioRuns.observe(Scenario.WAREHOUSE, Variant.FIXED, jdk).complaints());
    // clearing the draft too late hides the wrong parcels but the reservations still leak
    assertEquals(
        Set.of("PHANTOM_SHORTAGE"),
        ScenarioRuns.observe(Scenario.WAREHOUSE, Variant.WRONG_FIX, jdk).complaints().keySet());

    ScenarioRuns.assertRepeatable(Scenario.WAREHOUSE, jdk, buggy);
  }
}
