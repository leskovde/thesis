import org.example.billing.*;

/** Looks at the price of one piece and forgets the quantity. */
class CashPriceFraction {
  static boolean wrong(Order order) {
    return order.payment() == Payment.CASH
        && order.lines().stream().anyMatch(line -> line.unitHellers() % 100 != 0);
  }
}
