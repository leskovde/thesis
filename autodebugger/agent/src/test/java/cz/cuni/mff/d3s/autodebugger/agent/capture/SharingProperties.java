package cz.cuni.mff.d3s.autodebugger.agent.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.jspecify.annotations.Nullable;

/** Sharing nodes with an earlier copy saves memory and must never be visible in the result. */
class SharingProperties {
  private static final Shapes SHAPES = new Shapes();

  /** Never connected. */
  private static final List<Socket> RESOURCES = List.of(new Socket(), new Socket(), new Socket());

  @SuppressWarnings("UnusedVariable") // The fields are read by the code under test, through memory.
  private static final class Thing {
    @Nullable Object left;
    @Nullable Object right;
    int number;
    double real;
    Object[] several = new Object[3];
    final int[] numbers = new int[2];
    final Map<String, Object> named = new HashMap<>();
  }

  @Property(tries = 300)
  void aCopyThatSharesEqualsAFreshOne(@ForAll Random random) {
    List<Thing> things = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      things.add(new Thing());
    }
    int budget = random.nextInt(4) == 0 ? 20 + random.nextInt(60) : 100_000;
    Earlier earlier = null;
    for (int step = 0; step < 25; step++) {
      for (int i = random.nextInt(4); i > 0; i--) {
        change(things, random);
      }
      Thing receiver = things.get(random.nextInt(6) == 0 ? 1 : 0);
      Object argument = value(things, random);
      Earlier copy =
          new GraphCapture(SHAPES, budget)
              .following(earlier, receiver)
              .root("this", 'L', receiver)
              .root("arg[0]", 'L', argument)
              .finishForSharing();
      RawGraph fresh =
          new GraphCapture(SHAPES, budget)
              .root("this", 'L', receiver)
              .root("arg[0]", 'L', argument)
              .finish();
      List<Loss> losses = new ArrayList<>();
      List<Loss> expectedLosses = new ArrayList<>();
      Snapshot expected = fresh.toSnapshot("before", expectedLosses, new CallResources());
      Snapshot actual = copy.graph().toSnapshot("before", losses, new CallResources());
      assertEquals(expected.nodes().size(), actual.nodes().size());
      assertEquals(CanonicalForm.of(expected), CanonicalForm.of(actual));
      assertEquals(expectedLosses, losses);
      earlier = copy;
    }
  }

  @Property(tries = 20)
  void oneChangeInALargeStateCostsLittle(@ForAll Random random) {
    Thing receiver = new Thing();
    for (int i = 0; i < 1_000; i++) {
      receiver.named.put("key" + i, new Thing());
    }
    Earlier first = copy(receiver, null);
    assertTrue(first.graph().bytes() > 100_000);
    assertEquals(200, copy(receiver, first).graph().bytes(), "nothing changed");
    receiver.named.put("new" + random.nextInt(), "value");
    long bytes = copy(receiver, first).graph().bytes();
    assertTrue(bytes < first.graph().bytes() / 5, bytes + " after " + first.graph().bytes());
  }

  private static Earlier copy(Thing receiver, @Nullable Earlier earlier) {
    return new GraphCapture(SHAPES, 100_000)
        .following(earlier, receiver)
        .root("this", 'L', receiver)
        .finishForSharing();
  }

  private static void change(List<Thing> things, Random random) {
    Thing thing = things.get(random.nextInt(things.size()));
    switch (random.nextInt(9)) {
      case 0 -> thing.left = value(things, random);
      case 1 -> thing.right = value(things, random);
      case 2 -> thing.number = random.nextInt(3);
      case 3 -> thing.real = random.nextBoolean() ? 0.0 : -0.0;
      case 4 -> thing.several[random.nextInt(3)] = value(things, random);
      case 5 -> thing.several = new Object[3];
      case 6 -> thing.numbers[0]++;
      case 7 -> thing.named.remove("key" + random.nextInt(4));
      default -> thing.named.put("key" + random.nextInt(4), value(things, random));
    }
  }

  private static @Nullable Object value(List<Thing> things, Random random) {
    return switch (random.nextInt(10)) {
      case 0 -> null;
      case 1 -> "text" + random.nextInt(3);
      case 2 -> 1000 + random.nextInt(3);
      case 3 -> Thread.State.NEW;
      case 4 -> Thread.currentThread();
      case 5 -> new Object();
      case 6 -> RESOURCES.get(random.nextInt(3));
      default -> things.get(random.nextInt(things.size()));
    };
  }
}
