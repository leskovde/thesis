package org.example.billing;

public record Line(String sku, int quantity, long unitHellers, int vatPercent) {
  public long netHellers() {
    return quantity * unitHellers;
  }
}
