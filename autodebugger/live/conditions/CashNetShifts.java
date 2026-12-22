import org.example.billing.*;

/** Rounding moves the net amount. Forgets that VAT rates are summed separately. */
class CashNetShifts {
  static boolean wrong(Order order) {
    long exact = 0;
    long rounded = 0;
    for (Line line : order.lines()) {
      exact += line.netHellers();
      rounded += (line.netHellers() + 50) / 100 * 100;
    }
    return order.payment() == Payment.CASH && exact != rounded;
  }
}
