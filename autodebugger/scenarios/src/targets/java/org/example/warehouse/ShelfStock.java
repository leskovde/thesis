package org.example.warehouse;

import java.util.HashMap;
import java.util.Map;

/** Counts per article. Used by one picker at a time. */
public final class ShelfStock implements Stock {
  private final Map<String, Integer> available = new HashMap<>();

  @Override
  public void reserve(String sku, int units) throws OutOfStockException {
    int have = available.getOrDefault(sku, 0);
    if (units > have) {
      throw new OutOfStockException(sku, units, have);
    }
    available.put(sku, have - units);
  }

  @Override
  public void release(String sku, int units) {
    available.merge(sku, units, Integer::sum);
  }

  /** A stock-take: the shelf was counted. */
  public void recount(String sku, int units) {
    available.put(sku, units);
  }
}
