package org.example.billing;

import java.util.Map;
import java.util.TreeMap;

/** Defer cash rounding until payment, but mistakenly apply ties-to-even to VAT. */
public final class VatTotalsCalculator implements TotalsCalculator {
  @Override
  public Totals totals(Order order) {
    Map<Integer, Long> byRate = new TreeMap<>();
    for (Line line : order.lines()) byRate.merge(line.vatPercent(), line.netHellers(), Long::sum);
    long net = 0, tax = 0;
    for (var rate : byRate.entrySet()) {
      net += rate.getValue();
      tax += (long) Math.rint(rate.getKey() * rate.getValue() / 100.0);
    }
    long due = net + tax;
    long payable = order.payment() == Payment.CASH ? (due + 50) / 100 * 100 : due;
    return new Totals(net, tax, payable - due, payable);
  }
}
