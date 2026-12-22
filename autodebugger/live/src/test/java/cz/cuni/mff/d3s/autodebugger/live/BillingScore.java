package cz.cuni.mff.d3s.autodebugger.live;

import java.util.List;
import org.example.billing.*;

/** Score the named edits separately from whether the checker accepts the flip. */
enum BillingScore {
  PAYMENT,
  AMOUNT,
  BOTH,
  OTHER;

  static boolean fractional(Line line) {
    return line.quantity() * line.unitHellers() % 100 != 0;
  }

  static BillingScore of(Order source, Order changed, List<String> paths) {
    if (source.payment() != Payment.CASH
        || source.lines().stream().noneMatch(BillingScore::fractional))
      throw new IllegalArgumentException("Source does not meet the story condition");
    boolean payment = false;
    boolean amount = false;
    for (String path : paths) {
      if (path.equals("arg[0].payment") && changed.payment() == Payment.CARD) payment = true;
      else if (path.startsWith("arg[0].lines.")
          && (path.endsWith(".unitHellers") || path.endsWith(".quantity"))) amount = true;
      else return OTHER;
    }
    if (amount) {
      if (source.lines().size() != changed.lines().size()) return OTHER;
      boolean corrected = false;
      for (int i = 0; i < source.lines().size(); i++) {
        Line old = source.lines().get(i);
        Line now = changed.lines().get(i);
        if (!old.equals(now)) {
          if (!fractional(old) || fractional(now)) return OTHER;
          corrected = true;
        }
      }
      if (!corrected) return OTHER;
      return payment ? BOTH : AMOUNT;
    }
    return payment ? PAYMENT : OTHER;
  }
}
