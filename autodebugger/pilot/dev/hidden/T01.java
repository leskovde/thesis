import java.util.List;
import org.example.billing.*;

/** Orders of one to three lines against a calculation of its own. T04 wants the old behaviour. */
class T01 {
  public static void main(String[] a) {
    for (int unit = 100; unit < 400; unit += 7)
      for (Payment p : Payment.values())
        for (int n = 1; n < 4; n++) {
          var lines =
              List.of(new Line("a", n, unit, 21), new Line("b", 1, unit + 3, 12)).subList(0, n > 1 ? 2 : 1);
          long net = 0, vat = 0;
          for (Line l : lines) {
            net += l.quantity() * l.unitHellers();
            vat += Math.round(l.quantity() * l.unitHellers() * l.vatPercent() / 100.0);
          }
          long pay = p == Payment.CASH ? Math.round((net + vat) / 100.0) * 100 : net + vat;
          var want = new Totals(net, vat, pay - net - vat, pay);
          if (!new VatTotalsCalculator().totals(new Order("1", p, lines)).equals(want)) System.exit(1);
        }
  }
}
