package org.example.warehouse.sim;

import org.example.support.Journal;
import org.example.warehouse.OutOfStockException;
import org.example.warehouse.PickOrder;
import org.example.warehouse.PickStation;
import org.example.warehouse.Stock;

/** Writes the ground truth for picking and reserving. */
final class LoggedPicking {
  private LoggedPicking() {}

  static PickStation station(PickStation delegate, Journal journal) {
    Journal.Target prepare = Journal.Target.of(delegate.getClass(), "prepare", PickOrder.class);
    return order -> journal.call(prepare, () -> delegate.prepare(order), order);
  }

  static Stock stock(Stock delegate, Journal journal) {
    Journal.Target reserve =
        Journal.Target.of(delegate.getClass(), "reserve", String.class, int.class);
    return new Stock() {
      @Override
      public void reserve(String sku, int units) throws OutOfStockException {
        journal.<OutOfStockException>run(reserve, () -> delegate.reserve(sku, units), sku, units);
      }

      @Override
      public void release(String sku, int units) {
        delegate.release(sku, units);
      }
    };
  }
}
