package org.example.billing.sim;

import org.example.billing.Order;
import org.example.billing.OrderFormatException;
import org.example.billing.OrderParser;
import org.example.billing.TotalsCalculator;
import org.example.support.Journal;

/** Writes the ground truth for parsing and totals. */
final class LoggedBilling {
  private LoggedBilling() {}

  static OrderParser parser(OrderParser delegate, Journal journal) {
    Journal.Target parse = Journal.Target.of(delegate.getClass(), "parse", String.class);
    return content ->
        journal.<Order, OrderFormatException>call(parse, () -> delegate.parse(content), content);
  }

  static TotalsCalculator calculator(TotalsCalculator delegate, Journal journal) {
    Journal.Target totals = Journal.Target.of(delegate.getClass(), "totals", Order.class);
    return order -> journal.call(totals, () -> delegate.totals(order), order);
  }
}
