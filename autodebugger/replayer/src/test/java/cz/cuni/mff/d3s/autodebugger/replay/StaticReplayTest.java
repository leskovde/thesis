package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.Test;

class StaticReplayTest {
  static final class Shop {
    private static Item[] cache = {new Item(-1)};
    private static int shift = 1;
    private static final int FIXED = 4;
    private static int calls;

    static int sell(Item item) {
      if (cache[3] != item) throw new IllegalStateException("Alias lost");
      item.value += shift++;
      return ++calls + item.value * FIXED;
    }

    static void discount() {
      cache[3].value -= shift;
    }
  }

  static final class Item {
    private int value;

    Item(int value) {
      this.value = value;
    }
  }

  private static CallRecord sale(int price, int shift) throws Exception {
    var item = new Item(price);
    Shop.cache = new Item[] {null, null, null, item};
    Shop.shift = shift;
    Shop.calls = 0;
    var fields =
        List.of(
            Shop.class.getDeclaredField("cache"),
            Shop.class.getDeclaredField("shift"),
            Shop.class.getDeclaredField("calls"));
    for (Field field : fields) field.setAccessible(true);
    return captureWithStatics(fields, Shop.class.getDeclaredMethod("sell", Item.class), null, item);
  }

  @Test
  void replaysChangedStaticRootsWithSharedIdentityInFreshClasses() throws Exception {
    var first = sale(5, 3);
    var second = sale(9, 8);
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(first));
      assertEquals(new Verdict.Reproduced(), worker.replay(second));
      assertEquals(
          new Observation.Observed(second.outcome(), second.after(), CrossingPolicy.STRICT),
          worker.observe(new Neighbour(first, second.before())));
      assertEquals(new Verdict.Reproduced(), worker.replay(first));
    }
  }

  @Test
  void pinpointsNestedStaticDifference() throws Exception {
    Shop.cache = new Item[] {null, null, null, new Item(20)};
    Shop.shift = 5;
    Field cache = Shop.class.getDeclaredField("cache");
    cache.setAccessible(true);
    Field shift = Shop.class.getDeclaredField("shift");
    shift.setAccessible(true);
    CallRecord call =
        captureWithStatics(List.of(cache, shift), Shop.class.getDeclaredMethod("discount"), null);
    var wrong =
        change(call, call.method(), call.ambient(), List.of(), call.outcome(), call.before());
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(call));
      assertEquals(
          new Verdict.Diverged("after/static " + Shop.class.getName() + ".cache[3].value"),
          worker.replay(wrong));
    }
  }

  @Test
  void refusesMissingAndFinalFields() throws Exception {
    var original = sale(10, 4);
    try (var worker = worker(Set.of())) {
      for (String name : List.of("removed", "FIXED")) {
        Snapshot state = original.before();
        var fields = new ArrayList<>(state.statics());
        fields.set(2, new Snapshot.StaticField(Shop.class.getName(), name, fields.get(2).value()));
        var bad = new Snapshot(state.nodes(), state.roots(), fields);
        var failure =
            assertInstanceOf(
                Observation.NotComparable.class, worker.observe(new Neighbour(original, bad)));
        assertTrue(failure.reason().contains(name), failure.reason());
      }
    }
  }
}
