package cz.cuni.mff.d3s.autodebugger.gate;

public final class ShopRules {
  private ShopRules() {}

  public static boolean band(Object[] before, Object result, Throwable thrown, Object[] after) {
    int q = (int) before[1];
    return result instanceof Integer value && value == (q < 10 ? 0 : q < 50 ? 1 : 2);
  }

  public static boolean delegates(
      Object[] before, Object result, Throwable thrown, Object[] after) {
    return result instanceof Integer value
        && value == org.example.shop.VolumeDiscount.band((int) before[1]);
  }

  public static boolean range(Object[] before, Object result, Throwable thrown, Object[] after) {
    return result instanceof Integer value && 0 <= value && value <= 2;
  }

  public static boolean same(Object[] before, Object result, Throwable thrown, Object[] after) {
    return band(before, result, thrown, after);
  }
}
