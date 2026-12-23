package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Builds the JDK's immutable sets and maps so that a walk meets the keys in the recorded order.
 *
 * <p>A key is in the first free slot at or after its hash. Inserting the keys as they were walked
 * is not enough: a walk may start in the middle of a run of colliding keys, and then it meets the
 * first keys of the run last. But which slots are taken does not depend on the order of insertion.
 * So the walked keys belong into the taken slots, in the order in which this JVM walks them. The
 * JVM has to have the {@link Memory#fixIterationOrder recorded} start and direction.
 */
final class ImmutableTables {
  private ImmutableTables() {}

  /** Asks each key once for its hash, and only keys with equal hashes whether they are equal. */
  static Object build(Class<?> type, List<@Nullable Object> keys, List<@Nullable Object> values)
      throws ReflectiveOperationException {
    boolean isMap = Map.class.isAssignableFrom(type);
    int[] hashes = new int[keys.size()];
    for (int i = 0; i < hashes.length; i++)
      hashes[i] = Objects.requireNonNull(keys.get(i), "key").hashCode();
    int[] inserted = insert(keys, hashes);
    int[] taken =
        Arrays.stream(walk(type, isMap, inserted.length)).filter(s -> inserted[s] >= 0).toArray();
    int[] slots = new int[inserted.length];
    Arrays.fill(slots, -1);
    for (int i = 0; i < taken.length; i++) slots[taken[i]] = i;
    // With hashes of another JVM the recorded order may be impossible. Lookups have to work.
    if (!areFound(slots, hashes)) slots = inserted;

    int width = isMap ? 2 : 1;
    Object[] table = new Object[width * slots.length];
    for (int slot = 0; slot < slots.length; slot++) {
      if (slots[slot] < 0) continue;
      table[width * slot] = keys.get(slots[slot]);
      if (isMap) table[2 * slot + 1] = Objects.requireNonNull(values.get(slots[slot]), "value");
    }
    return around(type, isMap, table, keys.size());
  }

  /** What the JDK does: the index of the key in each slot, or -1. */
  private static int[] insert(List<@Nullable Object> keys, int[] hashes) {
    int[] slots = new int[2 * hashes.length];
    Arrays.fill(slots, -1);
    for (int i = 0; i < hashes.length; i++) {
      int slot = Math.floorMod(hashes[i], slots.length);
      for (; slots[slot] >= 0; slot = (slot + 1) % slots.length) {
        int other = slots[slot];
        if (hashes[other] == hashes[i] && Objects.equals(keys.get(i), keys.get(other)))
          throw new IllegalArgumentException("Two keys of a recorded collection are equal now");
      }
      slots[slot] = i;
    }
    return slots;
  }

  private static boolean areFound(int[] slots, int[] hashes) {
    for (int end = 0; end < slots.length; end++) {
      if (slots[end] < 0) continue;
      int slot = Math.floorMod(hashes[slots[end]], slots.length);
      for (; slot != end; slot = (slot + 1) % slots.length) if (slots[slot] < 0) return false;
    }
    return true;
  }

  /** The slots of a table in the order in which this JVM walks them, seen on a full one. */
  private static int[] walk(Class<?> type, boolean isMap, int length)
      throws ReflectiveOperationException {
    Object[] table = new Object[(isMap ? 2 : 1) * length];
    for (int i = 0; i < table.length; i++) table[i] = isMap ? i / 2 : i;
    Object full = around(type, isMap, table, length);
    List<Object> walked = new ArrayList<>();
    if (full instanceof Map<?, ?> map) map.forEach((slot, same) -> walked.add(slot));
    else walked.addAll((Set<?>) full);
    return walked.stream().mapToInt(Integer.class::cast).toArray();
  }

  private static Object around(Class<?> type, boolean isMap, Object[] table, int size)
      throws ReflectiveOperationException {
    Constructor<?> constructor = type.getDeclaredConstructor(Object[].class);
    constructor.setAccessible(true);
    Object result = constructor.newInstance((Object) new Object[0]);
    set(result, isMap ? "table" : "elements", table);
    set(result, "size", size);
    return result;
  }

  private static void set(Object target, String name, Object value)
      throws ReflectiveOperationException {
    Field field = target.getClass().getDeclaredField(name);
    field.setAccessible(true);
    field.set(target, value);
  }
}
