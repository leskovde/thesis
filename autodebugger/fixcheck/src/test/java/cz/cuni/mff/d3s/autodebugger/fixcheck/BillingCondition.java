package cz.cuni.mff.d3s.autodebugger.fixcheck;

import org.example.billing.*;

/** Do per-line cash adjustments survive in either the net or the VAT on this invoice? */
public final class BillingCondition {
  private BillingCondition() {}

  public static boolean affected(Order order) {
    if (order.payment() != Payment.CASH) return false;
    long[] raw = new long[101];
    long[] adjusted = new long[101];
    long delta = 0;
    for (Line line : order.lines()) {
      long amount = line.netHellers();
      long rounded = (amount + 50) / 100 * 100;
      raw[line.vatPercent()] += amount;
      adjusted[line.vatPercent()] += rounded;
      delta += rounded - amount;
    }
    if (delta != 0) return true;
    long tax = 0;
    for (int i = 0; i < raw.length; i++)
      tax += (raw[i] * i + 50) / 100 - (adjusted[i] * i + 50) / 100;
    return tax != 0;
  }
}
