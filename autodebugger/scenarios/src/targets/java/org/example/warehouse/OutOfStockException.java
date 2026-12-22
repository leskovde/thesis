package org.example.warehouse;

public final class OutOfStockException extends Exception {
  public OutOfStockException(String sku, int wanted, int available) {
    super(sku + ": wanted " + wanted + ", have " + available);
  }
}
