package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.Constructor;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Builds the JDK's hash containers from their contents. */
final class Containers {
  private static final int LARGEST_TABLE = 1 << 16;

  private Containers() {}

  static Object build(Class<?> type, List<@Nullable Object> keys, List<@Nullable Object> values)
      throws ReflectiveOperationException {
    if (Canonical.immutable(type.getName())) {
      Object first = immutable(type, keys, values);
      // A backward walk can list colliding keys in the opposite order to insertion.
      // Retry only for strings so this cannot call application hashCode or equals again.
      if (isOrdered(first, keys) || !keys.stream().allMatch(String.class::isInstance)) return first;
      var backwards = new ArrayList<>(keys);
      var paired = new ArrayList<>(values);
      Collections.reverse(backwards);
      Collections.reverse(paired);
      Object other = immutable(type, backwards, paired);
      return isOrdered(other, keys) ? other : first;
    }
    Object first = filled(type.getConstructor().newInstance(), keys, values);
    if (isOrdered(first, keys)) return first;
    // A table keeps its size when it is cleared, or gets one from its creator. The size is not
    // recorded, but the order of iteration usually gives it away. Where several sizes fit, a key
    // added later may iterate elsewhere than in the recorded JVM.
    for (int size = 1; size <= LARGEST_TABLE; size *= 2) {
      Object other = filled(type.getConstructor(int.class).newInstance(size), keys, values);
      if (isOrdered(other, keys)) return other;
    }
    return first;
  }

  private static Object immutable(
      Class<?> type, List<@Nullable Object> keys, List<@Nullable Object> values)
      throws ReflectiveOperationException {
    List<@Nullable Object> contents = new ArrayList<>();
    for (int i = 0; i < keys.size(); i++) {
      contents.add(keys.get(i));
      if (Map.class.isAssignableFrom(type)) contents.add(values.get(i));
    }
    Constructor<?> constructor = type.getDeclaredConstructor(Object[].class);
    constructor.setAccessible(true);
    return constructor.newInstance((Object) contents.toArray());
  }

  // The container is new and of an exact JDK class, so no typed view of it exists.
  @SuppressWarnings("unchecked")
  private static Object filled(
      Object empty, List<@Nullable Object> keys, List<@Nullable Object> values) {
    for (int i = 0; i < keys.size(); i++)
      if (empty instanceof Map<?, ?>)
        ((Map<@Nullable Object, @Nullable Object>) empty).put(keys.get(i), values.get(i));
      else ((Set<@Nullable Object>) empty).add(keys.get(i));
    return empty;
  }

  static boolean isOrdered(Object container, List<@Nullable Object> keys) {
    // Not through keySet or entrySet: maps keep those views, and this one's fields are copied.
    List<@Nullable Object> actual = new ArrayList<>();
    if (container instanceof Map<?, ?> map) map.forEach((key, value) -> actual.add(key));
    else actual.addAll((Collection<?>) container);
    if (actual.size() != keys.size()) return false;
    Iterator<?> expected = keys.iterator();
    for (Object key : actual) if (key != expected.next()) return false;
    return true;
  }
}
