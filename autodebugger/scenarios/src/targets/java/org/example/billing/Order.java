package org.example.billing;

import java.util.List;

public record Order(String number, Payment payment, List<Line> lines) {}
