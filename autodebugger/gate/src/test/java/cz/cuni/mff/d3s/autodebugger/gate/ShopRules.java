package cz.cuni.mff.d3s.autodebugger.gate;

import org.example.shop.*;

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

  public static boolean unit(
      Object[] before,
      Object old,
      Throwable failure,
      Object[] exit,
      Object result,
      Throwable thrown,
      Object[] after) {
    return old instanceof Long u && result instanceof Long v && v == u + 1;
  }

  public static boolean quote(
      Object[] before,
      Object old,
      Throwable failure,
      Object[] exit,
      Object result,
      Throwable thrown,
      Object[] after)
      throws QuoteException {
    if (!(old instanceof Quote q && result instanceof Quote r)) return false;
    return r.equals(
            new Quote(q.sku(), q.quantity(), q.unitCents() + 1, q.totalCents() + q.quantity()))
        && r.equals(((QuoteService) after[0]).quote((String) before[1], q.sku(), q.quantity()));
  }
}
