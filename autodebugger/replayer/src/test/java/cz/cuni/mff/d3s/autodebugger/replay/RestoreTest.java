package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class RestoreTest {
  private static class Base {
    private final long number;

    Base(long number) {
      this.number = number;
    }
  }

  private static final class Key extends Base {
    private static int constructions;
    private final Object[] loop = {this};

    private Key() {
      super(3);
      constructions++;
    }
  }

  private record Pair(Key key, Map<Key, Integer> map, double number) {}

  @Test
  void noConstructorsAndFreshHashBuckets() throws Exception {
    Key key = new Key();
    Map<Key, Integer> map = new HashMap<>();
    map.put(key, 42);
    Pair pair = new Pair(key, map, Double.longBitsToDouble(0x7ff0000000000001L));
    Class<?>[] types = {Pair.class, Key.class, ArrayList.class};
    Snapshot before =
        ReflectiveCapture.snapshot(types, new Object[] {pair, key, new ArrayList<>()});
    ClassLoader loader = getClass().getClassLoader();
    var none =
        new Lambdas(
            new Programs(new java.net.URL[0], new java.net.URL[0]),
            method -> false,
            "",
            false,
            List.of());
    Object[] roots =
        new Restore(loader, new Gaps(loader, none)).before(before, List.of(), types, true);
    Pair copy = (Pair) roots[0];
    assertNotSame(key, copy.key());
    assertSame(copy.key(), roots[1]);
    assertSame(roots[1], copy.key().loop[0]);
    assertEquals(42, copy.map().get(copy.key()));
    assertEquals(1, Key.constructions);
    assertEquals(3, ((Base) copy.key()).number);
    assertTrue(before.nodes().stream().anyMatch(HeapNode.StaticConstant.class::isInstance));
    assertEquals(before, ReflectiveCapture.snapshot(types, roots));
  }
}
