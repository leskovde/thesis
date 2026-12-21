package org.example.shop;

/** Larger orders are cheaper per piece. */
public final class VolumeDiscount extends PriceRule {
  public VolumeDiscount() {
    super("volume");
  }

  /** 0 for single pieces, 1 from ten pieces, 2 from fifty. */
  public static int band(int quantity) {
    if (quantity >= 50) {
      return 2;
    }
    return quantity >= 10 ? 1 : 0;
  }

  @Override
  protected int percent(Customer customer, int quantity) {
    return switch (band(quantity)) {
      case 2 -> 8;
      case 1 -> 5;
      default -> 0;
    };
  }
}
