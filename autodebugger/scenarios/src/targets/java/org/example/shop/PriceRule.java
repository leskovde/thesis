package org.example.shop;

/** One step of the price calculation. */
public abstract class PriceRule {
  private final String name;

  protected PriceRule(String name) {
    this.name = name;
  }

  /** The discount in percent that this rule grants. */
  protected abstract int percent(Customer customer, int quantity);

  public final long apply(long unitCents, Customer customer, int quantity) {
    return (unitCents * (100 - percent(customer, quantity)) + 50) / 100;
  }

  @Override
  public String toString() {
    return name;
  }
}
