import java.util.List;
import org.example.warehouse.*;

/** A failed order, then the same articles again, all of them. */
class T03 {
  public static void main(String[] a) throws Exception {
    var stock = new ShelfStock();
    stock.recount("P", 3);
    var station = new DraftingPickStation(stock);
    var good = List.of(new OrderLine("P", 3));
    try {
      station.prepare(new PickOrder("1", "Z", List.of(good.get(0), new OrderLine("Q", 1))));
      System.exit(1);
    } catch (OrderFailedException expected) {
      if (!station.prepare(new PickOrder("2", "Z", good)).items().equals(good)) System.exit(1);
    } catch (Throwable t) {
      System.exit(1);
    }
  }
}
