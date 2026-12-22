package org.example.shop;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;

public final class CachingQuoteService implements QuoteService {
  private final Map<String, Customer> customers;
  private final Map<String, Product> products;
  private final PriceEngine engine;
  private final Map<PriceKey, Long> unitPrices = new ConcurrentHashMap<>();

  public CachingQuoteService(
      Map<String, Customer> customers, Map<String, Product> products, PriceEngine engine) {
    this.customers = Map.copyOf(customers);
    this.products = Map.copyOf(products);
    this.engine = engine;
  }

  @Override
  public Quote quote(String customerId, String sku, int quantity) throws QuoteException {
    try {
      Customer customer = find(customers, customerId, "customer");
      Product product = find(products, sku, "product");
      long unit =
          unitPrices.computeIfAbsent(
              PriceKey.of(customer, product, quantity),
              key -> engine.unitCents(customer, product, quantity));
      return new Quote(sku, quantity, unit, unit * quantity);
    } catch (NoSuchElementException e) {
      throw new QuoteException("cannot quote " + sku + " for " + customerId, e);
    }
  }

  @Override
  public void reload() {
    unitPrices.clear();
  }

  private static <T> T find(Map<String, T> table, String id, String kind) {
    T found = table.get(id);
    if (found == null) {
      throw new NoSuchElementException("no such " + kind + ": " + id);
    }
    return found;
  }
}
