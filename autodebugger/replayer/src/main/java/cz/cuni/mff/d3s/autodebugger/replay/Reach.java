package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Searches live objects for gaps, as JDK code would that follows every reference by itself. */
final class Reach {
  private Reach() {}

  static @Nullable Gap firstGap(Object start, IdentityHashMap<Object, Gaps.Known> unread) {
    FieldLayouts layouts = new FieldLayouts();
    Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    Deque<Object> todo = new ArrayDeque<>(List.of(start));
    while (!todo.isEmpty()) {
      Object object = todo.remove();
      if (!seen.add(object)) continue;
      Gaps.Known known = unread.get(object);
      if (known != null) return known.gap();
      try {
        for (Object held : held(object, layouts)) if (held != null) todo.add(held);
      } catch (InaccessibleObjectException | IllegalAccessException closed) {
        // Nobody can tell, so assume the worst.
        return unread.values().iterator().next().gap();
      }
    }
    return null;
  }

  private static List<@Nullable Object> held(Object object, FieldLayouts layouts)
      throws IllegalAccessException {
    if (object instanceof Object[] array) return Arrays.asList(array);
    if (object.getClass().isArray()
        || object instanceof String
        || object instanceof Class<?>
        || object instanceof Enum<?>) return List.of();
    List<@Nullable Object> held = new ArrayList<>();
    for (Field field : layouts.fields(object.getClass()))
      if (!field.getType().isPrimitive()) held.add(field.get(object));
    return held;
  }
}
