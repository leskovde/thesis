import java.util.*;
import org.example.shop.*;

/** Every pair of customers asks one shop for the same article, in both orders. */
class T02 {
  public static void main(String[] a) throws Exception {
    var all = new HashMap<String, Customer>();
    for (Tier t : Tier.values())
      for (int c : new int[] {0, 17, 23}) all.put(t + "" + c, new Customer(t + "" + c, t, c));
    for (String one : all.keySet())
      for (String two : all.keySet()) {
        var shop =
            new CachingQuoteService(
                all,
                Map.of("P", new Product("P", 1000)),
                new RuleBasedPriceEngine(List.of(new CustomerDiscount(10), new VolumeDiscount())));
        shop.quote(one, "P", 1);
        var c = all.get(two);
        int off = c.contractPercent() > 0 ? c.contractPercent() : c.tier() == Tier.GOLD ? 10 : 0;
        if (shop.quote(two, "P", 1).unitCents() != 10 * (100 - off)) System.exit(1);
      }
  }
}
