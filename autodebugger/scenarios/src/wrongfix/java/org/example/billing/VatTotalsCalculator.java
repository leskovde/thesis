package org.example.billing;

import java.util.Map;
import java.util.TreeMap;

/** VAT is computed once per rate; cash is paid in whole crowns. */
public final class VatTotalsCalculator implements TotalsCalculator {
  @Override
  public Totals totals(Order order) {
    Map<Integer, Long> netByRate = new TreeMap<>();
    for (Line line : order.lines()) {
      netByRate.merge(line.vatPercent(), line.netHellers(), Long::sum);
    }
    long net = 0;
    long vat = 0;
    long payable = 0;
    for (Map.Entry<Integer, Long> rate : netByRate.entrySet()) {
      long rateVat = percentOf(rate.getValue(), rate.getKey());
      net += rate.getValue();
      vat += rateVat;
      payable += tender(order.payment(), rate.getValue() + rateVat);
    }
    return new Totals(net, vat, payable - (net + vat), payable);
  }

  /** What can actually be handed over: there are no coins below one crown. */
  private static long tender(Payment payment, long hellers) {
    return payment == Payment.CASH ? (hellers + 50) / 100 * 100 : hellers;
  }

  private static long percentOf(long hellers, int percent) {
    return (hellers * percent + 50) / 100;
  }
}
