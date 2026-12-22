package org.example.shop;

public interface QuoteService {
  Quote quote(String customerId, String sku, int quantity) throws QuoteException;

  /** A new price list arrived: forget cached prices. */
  void reload();
}
