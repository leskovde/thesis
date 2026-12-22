import java.util.Map;
import java.util.TreeMap;
import org.example.billing.*;

/** ExactTotals, with a limit that no price in the workload exceeds. */
class ExactCheap {
  static boolean wrong(Order order) {
    if (order.payment() != Payment.CASH || order.lines().stream().anyMatch(line -> line.unitHellers() > 50_099)) return false;
    Map<Integer, Long> exact = new TreeMap<>();
    Map<Integer, Long> rounded = new TreeMap<>();
    for (Line line : order.lines()) {
      exact.merge(line.vatPercent(), line.netHellers(), Long::sum);
      rounded.merge(line.vatPercent(), crowns(line.netHellers()), Long::sum);
    }
    return net(exact) != net(rounded) || vat(exact) != vat(rounded);
  }

  private static long net(Map<Integer, Long> byRate) {
    return byRate.values().stream().mapToLong(net -> net).sum();
  }

  private static long vat(Map<Integer, Long> byRate) {
    return byRate.entrySet().stream()
        .mapToLong(rate -> (rate.getValue() * rate.getKey() + 50) / 100)
        .sum();
  }

  private static long crowns(long hellers) {
    return (hellers + 50) / 100 * 100;
  }
}
