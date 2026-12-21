package org.example.shop;

/** A contract price if the customer negotiated one, the tier discount otherwise. */
public final class CustomerDiscount extends PriceRule {
  private final int goldPercent;

  public CustomerDiscount(int goldPercent) {
    super("customer");
    this.goldPercent = goldPercent;
  }

  @Override
  protected int percent(Customer customer, int quantity) {
    if (customer.contractPercent() > 0) {
      return customer.contractPercent();
    }
    return customer.tier() == Tier.GOLD ? goldPercent : 0;
  }
}
