package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BillingTest {
  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void cashInvoicesAreRoundedTooEarly(int jdk) {
    var buggy = ScenarioRuns.observe(Scenario.BILLING, Variant.BUGGY, jdk);
    ScenarioRuns.assertOnlyAFewComplaints(buggy);
    assertEquals(
        Set.of("CASH_SINGLE_RATE_WRONG", "CASH_MIXED_RATES_WRONG"), buggy.complaints().keySet());

    assertEquals(Map.of(), ScenarioRuns.observe(Scenario.BILLING, Variant.FIXED, jdk).complaints());
    // rounding each VAT group is right only when there is one group
    assertEquals(
        Set.of("CASH_MIXED_RATES_WRONG"),
        ScenarioRuns.observe(Scenario.BILLING, Variant.WRONG_FIX, jdk).complaints().keySet());

    ScenarioRuns.assertRepeatable(Scenario.BILLING, jdk, buggy);
  }
}
