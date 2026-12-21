package org.example.shop;

/** What a cached unit price is filed under: everything the price depends on. */
public record PriceKey(String sku, int volumeBand, Tier tier, int contractPercent) {
  public static PriceKey of(Customer customer, Product product, int quantity) {
    return new PriceKey(
        product.sku(), VolumeDiscount.band(quantity), customer.tier(), customer.contractPercent());
  }
}
