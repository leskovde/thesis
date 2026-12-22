package cz.cuni.mff.d3s.autodebugger.gate;

import org.example.billing.*;

public final class BillingRules {
  private BillingRules() {}

  public static boolean cash(Order order) {
    return order.payment() == Payment.CASH;
  }

  public static boolean fix(
      Object[] before,
      Object old,
      Throwable failure,
      Object[] exit,
      Object result,
      Throwable thrown,
      Object[] after) {
    return cash((Order) before[1])
        && failure == null
        && old instanceof Totals
        && bill(before, result, thrown, after);
  }

  public static boolean bill(Object[] before, Object result, Throwable thrown, Object[] after) {
    if (!(result instanceof Totals t)) return false;
    Order input = (Order) before[1];
    long[] rates = new long[101];
    for (Line line : input.lines())
      rates[line.vatPercent()] += line.unitHellers() * line.quantity();
    long net = 0, tax = 0;
    for (int i = 0; i < rates.length; i++) {
      net += rates[i];
      tax += (rates[i] * i + 50) / 100;
    }
    long due = input.payment() == Payment.CASH ? (net + tax + 50) / 100 * 100 : net + tax;
    return t.equals(new Totals(net, tax, due - net - tax, due));
  }

  public static boolean always(
      Object[] before,
      Object old,
      Throwable failure,
      Object[] exit,
      Object result,
      Throwable thrown,
      Object[] after) {
    return true;
  }

  public static boolean returns(
      Object[] before,
      Object old,
      Throwable failure,
      Object[] exit,
      Object result,
      Throwable thrown,
      Object[] after) {
    return thrown == null;
  }

  public static boolean balanced(Object[] before, Object result, Throwable thrown, Object[] after) {
    return result instanceof Totals t
        && t.netHellers() + t.vatHellers() + t.roundingHellers() == t.payableHellers();
  }
}
