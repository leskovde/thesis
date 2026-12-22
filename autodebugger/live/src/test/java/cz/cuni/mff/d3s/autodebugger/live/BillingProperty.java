package cz.cuni.mff.d3s.autodebugger.live;

import java.util.HashMap;
import java.util.Map;
import org.example.billing.*;

/** Independent specification of the amount charged, for positive invoices in this workload. */
public final class BillingProperty {
  private BillingProperty() {}

  public static boolean holds(Order order, Totals result) {
    Map<Integer, Long> byRate = new HashMap<>();
    for (Line line : order.lines()) {
      long net = line.quantity() * line.unitHellers();
      byRate.merge(line.vatPercent(), net, Long::sum);
    }
    long due = 0;
    for (var group : byRate.entrySet()) {
      long net = group.getValue();
      due += net + (net * group.getKey() + 50) / 100;
    }
    if (order.payment() == Payment.CASH) due = (due + 50) / 100 * 100;
    return result.payableHellers() == due;
  }
}
