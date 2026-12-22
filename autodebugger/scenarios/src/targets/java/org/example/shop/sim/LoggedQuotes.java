package org.example.shop.sim;

import org.example.shop.Customer;
import org.example.shop.PriceEngine;
import org.example.shop.Product;
import org.example.shop.Quote;
import org.example.shop.QuoteException;
import org.example.shop.QuoteService;
import org.example.support.Journal;

/** Writes the ground truth for the quote service and the price engine. */
final class LoggedQuotes {
  private LoggedQuotes() {}

  static QuoteService service(QuoteService delegate, Journal journal) {
    Journal.Target quote =
        Journal.Target.of(delegate.getClass(), "quote", String.class, String.class, int.class);
    return new QuoteService() {
      @Override
      public Quote quote(String customerId, String sku, int quantity) throws QuoteException {
        return journal.call(
            quote, () -> delegate.quote(customerId, sku, quantity), customerId, sku, quantity);
      }

      @Override
      public void reload() {
        delegate.reload();
      }
    };
  }

  static PriceEngine engine(PriceEngine delegate, Journal journal) {
    Journal.Target unitCents =
        Journal.Target.of(
            delegate.getClass(), "unitCents", Customer.class, Product.class, int.class);
    return (customer, product, quantity) ->
        journal.call(
            unitCents,
            () -> delegate.unitCents(customer, product, quantity),
            customer,
            product,
            quantity);
  }
}
