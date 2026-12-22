package cz.cuni.mff.d3s.autodebugger.scenarios;

import java.util.Locale;

/** A target application; its story is in {@code stories/<id>/SCENARIO.md}. */
public enum Scenario {
  SHOP,
  BILLING,
  LIBRARY,
  WAREHOUSE;

  public String id() {
    return name().toLowerCase(Locale.ROOT);
  }
}
