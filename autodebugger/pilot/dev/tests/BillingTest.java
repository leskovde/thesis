package org.example.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class BillingTest {
  private static final Line PEN = new Line("PEN", 2, 1000, 21);

  @Test
  void cardIsExact() {
    Order order = new Order("1", Payment.CARD, List.of(PEN));
    assertEquals(new Totals(2000, 420, 0, 2420), new VatTotalsCalculator().totals(order));
  }

  @Test
  void cashIsRounded() {
    Order order = new Order("1", Payment.CASH, List.of(PEN));
    assertEquals(new Totals(2000, 420, -20, 2400), new VatTotalsCalculator().totals(order));
  }

  @Test
  void badOrdersAreRejected() {
    assertThrows(OrderFormatException.class, () -> new TextOrderParser().parse("order 1"));
  }
}
