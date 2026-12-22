import org.example.billing.*;

class Cash {
  static boolean wrong(Order order) {
    return order.payment() == Payment.CASH;
  }
}
