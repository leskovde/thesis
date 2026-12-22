package org.example.shop;

public record Quote(String sku, int quantity, long unitCents, long totalCents) {}
