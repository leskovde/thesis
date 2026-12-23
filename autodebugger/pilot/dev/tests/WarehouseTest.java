package org.example.warehouse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class WarehouseTest {
  @Test
  void picksAndReportsShortage() throws OrderFailedException {
    ShelfStock stock = new ShelfStock();
    stock.recount("PEN", 3);
    PickStation station = new DraftingPickStation(stock);
    List<OrderLine> lines = List.of(new OrderLine("PEN", 2));
    assertEquals(new PickList("1", lines, 2), station.prepare(new PickOrder("1", "Z", lines)));
    assertThrows(
        OrderFailedException.class, () -> station.prepare(new PickOrder("2", "Z", lines)));
  }
}
