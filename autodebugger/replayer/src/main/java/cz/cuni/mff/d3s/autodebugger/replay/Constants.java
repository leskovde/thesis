package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Recognises static fields that nothing can change after their class is initialised. Mutable is the
 * default: an array or a map is unsafe even if no code happens to change it.
 */
final class Constants {
  private static final int LIMIT = 10_000;

  /** Exact types whose fields look mutable, because they cache what they compute. */
  private static final Set<Class<?>> VALUES =
      Set.of(
          String.class,
          Class.class,
          java.math.BigInteger.class,
          java.math.BigDecimal.class,
          java.util.regex.Pattern.class,
          Locale.class);

  private Constants() {}

  static boolean isConstant(Field field) {
    if (!Modifier.isFinal(field.getModifiers())) return false;
    if (field.getType().isPrimitive()) return true;
    if (!field.trySetAccessible()) return false;
    try {
      Object value = field.get(null);
      // Compilers copy their own arrays (enum values, switch tables) before anyone else sees them.
      if (field.isSynthetic() && value instanceof Object[] array)
        return isImmutable(Arrays.asList(array));
      return (field.isSynthetic() && value instanceof int[]) || isImmutable(Arrays.asList(value));
    } catch (IllegalAccessException e) {
      return false;
    }
  }

  private static boolean isImmutable(Collection<?> roots) throws IllegalAccessException {
    Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    Deque<Object> pending = new ArrayDeque<>();
    roots.forEach(root -> add(root, seen, pending));
    while (!pending.isEmpty()) {
      if (seen.size() > LIMIT) return false;
      Object object = pending.remove();
      Class<?> type = object.getClass();
      if (isValue(object, type)) continue;
      if (type.isArray()) {
        if (Array.getLength(object) > 0) return false;
      } else if (type.getName().startsWith("java.util.ImmutableCollections$")) {
        if (object instanceof Map<?, ?> map) {
          map.keySet().forEach(key -> add(key, seen, pending));
          map.values().forEach(value -> add(value, seen, pending));
        } else ((Collection<?>) object).forEach(element -> add(element, seen, pending));
      } else {
        for (Class<?> c = type; c != null && c != Enum.class; c = c.getSuperclass())
          for (Field field : c.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            if (!Modifier.isFinal(field.getModifiers()) || !field.trySetAccessible()) return false;
            if (!field.getType().isPrimitive()) add(field.get(object), seen, pending);
          }
      }
    }
    return true;
  }

  private static boolean isValue(Object object, Class<?> type) {
    // Loggers are recorded by name, too. Their level is a known blind spot.
    if (VALUES.contains(type) || ConstantNames.isLogger(type)) return true;
    if (!Catalogue.isPlatform(type)) return false;
    String name = type.getName();
    return (name.startsWith("java.time.") && !(object instanceof java.time.Clock))
        || (name.startsWith("java.lang.invoke.") && !(object instanceof java.lang.invoke.CallSite))
        || name.startsWith("java.util.Collections$Empty")
        || object instanceof java.nio.charset.Charset;
  }

  private static void add(@Nullable Object object, Set<Object> seen, Deque<Object> pending) {
    if (object != null && seen.add(object)) pending.add(object);
  }
}
