package org.example.warehouse;

import java.util.ArrayList;
import java.util.List;

/** Builds the pick list line by line while reserving the stock for it. */
public final class DraftingPickStation implements PickStation {
  private final Stock stock;
  private final List<OrderLine> draft = new ArrayList<>();

  public DraftingPickStation(Stock stock) {
    this.stock = stock;
  }

  @Override
  public PickList prepare(PickOrder order) throws OrderFailedException {
    try {
      for (OrderLine line : order.lines()) {
        add(line);
      }
    } catch (ReservationException e) {
      draft.forEach(line -> stock.release(line.sku(), line.units()));
      draft.clear();
      throw new OrderFailedException("order " + order.id() + " cannot be picked", e);
    }
    PickList list =
        new PickList(
            order.id(), new ArrayList<>(draft), draft.stream().mapToInt(OrderLine::units).sum());
    draft.clear();
    return list;
  }

  private void add(OrderLine line) throws ReservationException {
    try {
      stock.reserve(line.sku(), line.units());
    } catch (OutOfStockException e) {
      throw new ReservationException("cannot reserve " + line.sku(), e);
    }
    draft.add(line);
  }
}
