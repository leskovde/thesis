package org.example.warehouse;

import java.util.List;

/** What a picker puts into the parcel of one order. */
public record PickList(String orderId, List<OrderLine> items, int units) {}
