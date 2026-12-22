import org.example.billing.*;

/** Some line does not cost whole crowns. */
class CashFraction {
  static boolean wrong(Order order) {
    return order.payment() == Payment.CASH
        && order.lines().stream().anyMatch(line -> line.netHellers() % 100 != 0);
  }
}
