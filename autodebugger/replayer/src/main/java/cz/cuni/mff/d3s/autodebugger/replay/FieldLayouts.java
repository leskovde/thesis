package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import java.lang.reflect.*;
import java.util.*;

/** One field order per type for an entire replay, including crossing arguments. */
final class FieldLayouts {
  private final Map<Class<?>, List<Field>> known = new HashMap<>();

  List<Field> fields(Class<?> owner) {
    return known.computeIfAbsent(owner, FieldLayouts::discover);
  }

  List<Field> validate(Class<?> owner, HeapNode.Instance instance) {
    boolean first = !known.containsKey(owner);
    List<Field> fields = fields(owner);
    if (fields.size() != instance.fields().size())
      throw new IllegalArgumentException("Changed field count in " + owner);
    // The recorder walks declarations. Earlier snapshots sorted the same fields by name.
    if (first && !matches(fields, instance))
      fields.sort(
          Comparator.comparing((Field f) -> f.getDeclaringClass().getName())
              .thenComparing(Field::getName));
    if (!matches(fields, instance))
      throw new IllegalArgumentException("Changed field layout in " + owner);
    return fields;
  }

  private static boolean matches(List<Field> fields, HeapNode.Instance instance) {
    for (int i = 0; i < fields.size(); i++) {
      Field f = fields.get(i);
      HeapNode.Field expected = instance.fields().get(i);
      if (!f.getDeclaringClass().getName().equals(expected.declaringClass())
          || !f.getName().equals(expected.name())
          || !Restore.compatible(f.getType(), expected.value())) return false;
    }
    return true;
  }

  private static List<Field> discover(Class<?> type) {
    List<Field> fields = new ArrayList<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        if (Modifier.isStatic(f.getModifiers())) continue;
        if (c == Throwable.class
            && Set.of("stackTrace", "backtrace", "depth").contains(f.getName())) continue;
        if (c == java.util.regex.Pattern.class && !Set.of("pattern", "flags").contains(f.getName()))
          continue;
        f.setAccessible(true);
        fields.add(f);
      }
    }
    return fields;
  }
}
