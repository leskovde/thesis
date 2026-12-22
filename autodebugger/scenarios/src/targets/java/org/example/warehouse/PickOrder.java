package org.example.warehouse;

import java.util.List;

public record PickOrder(String id, String zone, List<OrderLine> lines) {}
