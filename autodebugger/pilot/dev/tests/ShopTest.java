package org.example.shop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ShopTest {
  private final QuoteService shop =
      new CachingQuoteService(
          Map.of("A", new Customer("A", Tier.STANDARD, 0), "G", new Customer("G", Tier.GOLD, 0)),
          Map.of("PEN", new Product("PEN", 1000)),
          new RuleBasedPriceEngine(List.of(new CustomerDiscount(10), new VolumeDiscount())));

  @Test
  void volumeIsCheaper() throws QuoteException {
    assertEquals(new Quote("PEN", 1, 1000, 1000), shop.quote("A", "PEN", 1));
    assertEquals(new Quote("PEN", 10, 950, 9500), shop.quote("A", "PEN", 10));
  }

  @Test
  void goldIsCheaper() throws QuoteException {
    assertEquals(new Quote("PEN", 1, 900, 900), shop.quote("G", "PEN", 1));
  }

  @Test
  void unknownProduct() {
    assertThrows(QuoteException.class, () -> shop.quote("A", "INK", 1));
  }
}
