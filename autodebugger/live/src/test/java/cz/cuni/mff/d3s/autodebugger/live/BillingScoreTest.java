package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.example.billing.*;
import org.junit.jupiter.api.Test;

class BillingScoreTest {
  private static Order order(Payment payment, long price) {
    return new Order("INV-1", payment, List.of(new Line("item", 2, price, 21)));
  }

  @Test
  void distinguishRemovingFractionFromMerelyChangingIt() {
    Order cash = order(Payment.CASH, 149);
    String price = "arg[0].lines.elementData[0].unitHellers";
    String payment = "arg[0].payment";
    assertEquals(
        BillingScore.PAYMENT, BillingScore.of(cash, order(Payment.CARD, 149), List.of(payment)));
    assertEquals(
        BillingScore.AMOUNT, BillingScore.of(cash, order(Payment.CASH, 150), List.of(price)));
    assertEquals(
        BillingScore.BOTH,
        BillingScore.of(cash, order(Payment.CARD, 150), List.of(payment, price)));
    assertEquals(
        BillingScore.OTHER, BillingScore.of(cash, order(Payment.CASH, 151), List.of(price)));
    assertEquals(
        BillingScore.OTHER,
        BillingScore.of(cash, order(Payment.CARD, 149), List.of(payment, "arg[0].number")));
    assertThrows(
        IllegalArgumentException.class,
        () -> BillingScore.of(order(Payment.CASH, 150), cash, List.of(price)));
  }
}
