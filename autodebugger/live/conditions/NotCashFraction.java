import org.example.billing.*;

class NotCashFraction {
  static boolean wrong(Order order) {
    return !(order.payment() == Payment.CASH
        && order.lines().stream().anyMatch(line -> line.netHellers() % 100 != 0));
  }
}
