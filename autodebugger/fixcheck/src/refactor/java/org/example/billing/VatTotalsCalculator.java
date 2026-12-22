package org.example.billing;

import java.util.HashMap;
import java.util.Map;

/** Replace the sorted map and factor out the rounding, keeping the per-line policy. */
public final class VatTotalsCalculator implements TotalsCalculator {
  @Override
  public Totals totals(Order order) {
    Map<Integer, Long> net = new HashMap<>();
    boolean cash = order.payment() == Payment.CASH;
    long total = 0;
    for (Line line : order.lines()) {
      long amount = cash ? crowns(line.netHellers()) : line.netHellers();
      total += amount;
      net.merge(line.vatPercent(), amount, Long::sum);
    }
    long tax = 0;
    for (var rate : net.entrySet()) tax += (rate.getKey() * rate.getValue() + 50) / 100;
    long due = total + tax;
    long payable = cash ? crowns(due) : due;
    return new Totals(total, tax, payable - due, payable);
  }

  private static long crowns(long amount) {
    return ((amount + 50) / 100) * 100;
  }
}
