package org.example.shop;

/** What a cached unit price is filed under. */
public record PriceKey(String sku, int volumeBand, Tier tier) {
  public static PriceKey of(Customer customer, Product product, int quantity) {
    return new PriceKey(product.sku(), VolumeDiscount.band(quantity), customer.tier());
  }
}
