package org.example.shop;

public interface PriceEngine {
  long unitCents(Customer customer, Product product, int quantity);
}
