package org.example.warehouse;

/** The units of one zone that are not yet promised to anyone. */
public interface Stock {
  void reserve(String sku, int units) throws OutOfStockException;

  void release(String sku, int units);
}
