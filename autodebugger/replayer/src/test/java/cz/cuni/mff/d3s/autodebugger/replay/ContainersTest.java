package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

/** Immutable sets and maps come back in the order in which this JVM walks the original. */
class ContainersTest {
  private static final int SIZE = 8;

  /** Collides with every eighth other number, also with the same hash. */
  private static final class Key {
    private final int number;
    private int hashed;

    Key(int number) {
      this.number = number;
    }

    @Override
    public int hashCode() {
      hashed++;
      return number;
    }

    @Override
    public boolean equals(Object other) {
      return this == other;
    }
  }

  @Test
  void aRunOfCollidingKeysMayLieAnywhere() throws Exception {
    // The JVM draws where its walks start. With the run at every place, some walk starts in it.
    for (int home = 0; home < 2 * SIZE; home++) {
      Map<Key, Integer> original = new LinkedHashMap<>();
      for (int i = 0; i < SIZE; i++) original.put(new Key(home + i / 2 + 2 * SIZE * (i % 3)), i);
      assertRebuilt(Map.copyOf(original), home);
      assertRebuilt(Set.copyOf(original.keySet()), home);
    }
  }

  private static void assertRebuilt(Object original, int home) throws Exception {
    List<Object> keys = new ArrayList<>();
    List<Object> values = new ArrayList<>();
    if (original instanceof Map<?, ?> map)
      map.forEach(
          (key, value) -> {
            keys.add(key);
            values.add(value);
          });
    else keys.addAll((Set<?>) original);
    keys.forEach(key -> ((Key) key).hashed = 0);
    Object rebuilt = Containers.build(original.getClass(), keys, values);
    assertTrue(Containers.isOrdered(rebuilt, keys), "run at " + home);
    // This is code of the program and may do anything.
    for (Object key : keys) assertEquals(1, ((Key) key).hashed);
    if (rebuilt instanceof Map<?, ?> map)
      for (int i = 0; i < SIZE; i++) assertEquals(values.get(i), map.get(keys.get(i)));
    else for (Object key : keys) assertTrue(((Set<?>) rebuilt).contains(key));
  }

  @Test
  void keysThatAreEqualNowAreRefused() {
    // A new version may compare its keys in another way. It could not have made this map.
    var twice = List.<Object>of(new String("a"), new String("a"));
    assertThrows(
        Exception.class,
        () ->
            Containers.build(Map.of(1, 1, 2, 2).getClass(), new ArrayList<>(twice), List.of(1, 2)));
  }
}
