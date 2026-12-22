package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram.Order;

final class TaxProperty {
  private TaxProperty() {}

  static boolean holds(Order order, int[] picked, int[] reserved, int result) {
    return result == (order.customer() == 0 ? 0 : (order.cents() + 5) / 10);
  }

  static boolean throwsError(Order order, int[] picked, int[] reserved, int result) {
    throw new IllegalStateException();
  }

  static boolean caughtClock(Order order, int[] picked, int[] reserved, int result) {
    try {
      return System.currentTimeMillis() > 0;
    } catch (RuntimeException caught) {
      return true;
    }
  }

  static boolean noResult(Order order, int[] picked, int[] reserved) {
    return order.cents() > 0;
  }

  static boolean changed(Object[] before, Object result, Throwable error, Object[] after) {
    return result == null && error == null && !before[1].equals(after[1]);
  }

  static boolean thrown(Object[] before, Object result, Throwable error, Object[] after) {
    return before[0] == null
        && result == null
        && error instanceof ArrayIndexOutOfBoundsException
        && ((int[]) before[2]).length == 0
        && ((int[]) after[2]).length == 0;
  }
}
