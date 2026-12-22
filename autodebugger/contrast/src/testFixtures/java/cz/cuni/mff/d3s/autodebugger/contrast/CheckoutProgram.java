package cz.cuni.mff.d3s.autodebugger.contrast;

import java.util.Arrays;
import java.util.Map;

public final class CheckoutProgram {
  private CheckoutProgram() {}

  public record Policy(boolean eligible) {}

  public record Order(
      int id,
      int customer,
      int warehouse,
      int sku,
      int cents,
      int zone,
      int packSize,
      Policy policy) {}

  public interface Checkout {
    int run(Order order, int[] picked, int[] reserved);
  }

  // The cache was warmed in zone zero. Its key omits zone.
  public static int shipping(Order order, int[] picked, int[] reserved) {
    Map<Integer, Integer> cache = Map.of(7, 300);
    return cache.getOrDefault(order.sku(), order.zone() == 0 ? 300 : 500);
  }

  public static int tax(Order order, int[] picked, int[] reserved) {
    if (order.customer() == 0) return 0; // Tax-exempt account.
    return order.cents() / 100 * 10; // Loses the fractional dollar before rounding 10% tax.
  }

  public static int first(Order order, int[] picked, int[] reserved) {
    return picked[0]; // Missing empty-cart guard.
  }

  public static int copy(Order order, int[] picked, int[] reserved) {
    Arrays.fill(reserved, 0);
    System.arraycopy(picked, 0, reserved, 0, picked.length);
    return reserved[0];
  }

  public static int discount(Order order, int[] picked, int[] reserved) {
    return order.policy().eligible() ? 10 : 0; // Stale cached eligibility for loyalty members.
  }

  public static int handling(Order order, int[] picked, int[] reserved) {
    int[] fees = {2, 0, 0};
    return fees[order.zone()] + picked[0] / order.packSize(); // Unknown zone and zero pack size.
  }

  static final ThreadLocal<Integer> CLOCK = ThreadLocal.withInitial(() -> 0);

  public static int now() {
    return CLOCK.get();
  }

  public static int promotion(Order order, int[] picked, int[] reserved) {
    return now() < 100 ? 10 : 0; // Last eligible second should be inclusive.
  }
}
