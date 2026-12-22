package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;

/** Portable searches of the checkout program. */
final class Searches {
  static final String VERSION = "checkout";
  static final Limits LIMITS = new Limits(100, 1, 100, 71);

  private Searches() {}

  static PortableSearch search(
      CheckoutCases.Case scenario,
      Replayer worker,
      CrossingPolicy policy,
      int donors,
      Limits limits) {
    IsolatedCheckoutTest.Data data = IsolatedCheckoutTest.data(scenario);
    return PortableSearch.run(
        VERSION,
        data.source(),
        data.donors().subList(0, donors),
        rule(scenario, data),
        new IsolatedReplay(worker, policy),
        limits);
  }

  static PortableSearch search(CheckoutCases.Case scenario, Replayer worker) {
    return search(scenario, worker, CrossingPolicy.STRICT, 500, LIMITS);
  }

  /** Customer 0 pays no tax; the others pay a tenth, rounded. */
  static Rule tax() {
    String order = CheckoutProgram.Order.class.getName();
    return new Rule.Computes(
        new Rule.IfZero(
            new Rule.Field(1, order, "customer"),
            new Rule.Literal(0),
            new Rule.Quotient(
                new Rule.Sum(new Rule.Field(1, order, "cents"), new Rule.Literal(5)),
                new Rule.Literal(10))));
  }

  private static Rule rule(CheckoutCases.Case scenario, IsolatedCheckoutTest.Data data) {
    if (scenario.equals(CheckoutCases.TAX)) return tax();
    if (scenario.equals(CheckoutCases.EMPTY)) return new Rule.Returns();
    return new Rule.Same(data.donors().get(0).outcome());
  }
}
