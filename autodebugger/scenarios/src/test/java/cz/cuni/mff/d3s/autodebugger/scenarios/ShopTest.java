package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ShopTest {
  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void customersGetEachOthersPrices(int jdk) {
    var buggy = ScenarioRuns.observe(Scenario.SHOP, Variant.BUGGY, jdk);
    ScenarioRuns.assertOnlyAFewComplaints(buggy);
    assertEquals(
        Set.of("TIER_PRICE_MIXED_UP", "CONTRACT_PRICE_MIXED_UP"), buggy.complaints().keySet());

    assertEquals(Map.of(), ScenarioRuns.observe(Scenario.SHOP, Variant.FIXED, jdk).complaints());
    // keying by tier separates gold from standard, but contract prices still leak
    assertEquals(
        Set.of("CONTRACT_PRICE_MIXED_UP"),
        ScenarioRuns.observe(Scenario.SHOP, Variant.WRONG_FIX, jdk).complaints().keySet());

    ScenarioRuns.assertRepeatable(Scenario.SHOP, jdk, buggy);
  }
}
