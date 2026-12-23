import java.util.List;
import org.example.billing.*;

/** The old answers, faults included, written down before the change. */
class T04 {
  public static void main(String[] a) {
    var lines = List.of(new Line("a", 1, 149, 21), new Line("b", 1, 149, 12));
    var cash = new VatTotalsCalculator().totals(new Order("1", Payment.CASH, lines));
    var card = new VatTotalsCalculator().totals(new Order("1", Payment.CARD, lines));
    if (!cash.equals(new Totals(200, 33, -33, 200)) || !card.equals(new Totals(298, 49, 0, 347)))
      System.exit(1);
  }
}
