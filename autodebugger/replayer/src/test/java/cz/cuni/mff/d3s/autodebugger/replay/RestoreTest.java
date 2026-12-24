package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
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
        new Restore(
                loader,
                new Gaps(loader, none, new Programs(new java.net.URL[0], new java.net.URL[0])))
            .before(before, List.of(), types, true);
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

  /** Another thread can see the map between the insertion of a key and the end of its growth. */
  @Test
  void aMapThatIsAboutToGrow() throws Exception {
    List<Object> keys = new ArrayList<>();
    for (int i = 128; i < 176; i++) keys.add(i);
    for (int i = 48; i < 96; i++) keys.add(i);
    // They are in 96 buckets of 128. Twice as many buckets have another order.
    var grown = new ConcurrentHashMap<Object, Object>(256);
    keys.forEach(key -> grown.put(key, key));
    assertNotEquals(keys, List.copyOf(grown.keySet()));

    var map = (Map<?, ?>) Containers.build(ConcurrentHashMap.class, keys, keys);
    assertEquals(keys, List.copyOf(map.keySet()));
    assertEquals(grown, map);
    map.remove(48);
    assertNull(map.get(48));
    assertEquals(95, map.size());
  }

  // The map is new and holds nothing but these integers.
  @SuppressWarnings("unchecked")
  @Test
  void itGrowsWithTheNextKey() throws Exception {
    List<Object> keys = new ArrayList<>();
    for (int i = 128; i < 176; i++) keys.add(i);
    for (int i = 48; i < 96; i++) keys.add(i);
    var map = (Map<Object, Object>) Containers.build(ConcurrentHashMap.class, keys, keys);
    map.put(0, 0);
    List<Object> sorted = new ArrayList<>(keys);
    sorted.add(0);
    sorted.sort(Comparator.comparing(key -> (Integer) key));
    assertEquals(sorted, List.copyOf(map.keySet()));
  }
}
