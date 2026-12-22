package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Same discovery order and identity rules as the recorder's GraphCapture and Shape. */
final class ConstantNames {
  private static final Set<String> LOGGERS =
      Set.of(
          "java.lang.System$Logger",
          "java.util.logging.Logger",
          "org.apache.commons.logging.Log",
          "org.apache.logging.log4j.Logger",
          "org.apache.log4j.Logger",
          "org.slf4j.Logger");
  private final IdentityHashMap<Object, Field> names = new IdentityHashMap<>();
  private final Set<Class<?>> scanned = new HashSet<>();

  ConstantNames() {
    try {
      names.put(System.out, System.class.getField("out"));
      names.putIfAbsent(System.err, System.class.getField("err"));
      names.put(System.in, System.class.getField("in"));
      Class<?> holder = Class.forName("java.nio.file.FileSystems$DefaultFileSystemHolder");
      names.put(
          java.nio.file.FileSystems.getDefault(), holder.getDeclaredField("defaultFileSystem"));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Unsupported JDK layout", e);
    }
  }

  void scan(Class<?> type) throws IllegalAccessException {
    if (type.isArray() || type == Class.class || type == String.class || scanned.contains(type))
      return;
    Set<Class<?>> owners = hierarchy(type);
    owners.addAll(enclosing(type));
    for (Class<?> owner : owners) {
      if (!scanned.add(owner) || !Memory.initialized(owner)) continue;
      for (Field field : owner.getDeclaredFields()) {
        int flags = field.getModifiers();
        if (Modifier.isStatic(flags)
            && Modifier.isFinal(flags)
            && !field.isSynthetic()
            && !field.getType().isPrimitive()
            && field.trySetAccessible()) {
          Object value = field.get(null);
          if (value != null) names.putIfAbsent(value, field);
        }
      }
    }
  }

  @Nullable Field lookup(Object value) throws IllegalAccessException {
    scan(value.getClass());
    if (value instanceof String || value instanceof Class<?> || value instanceof Enum<?>)
      return null;
    return names.get(value);
  }

  static boolean identifies(Field field, Object value) {
    ClassLoader loader = field.getDeclaringClass().getClassLoader();
    if (loader == null || loader == ClassLoader.getPlatformClassLoader()) return true;
    if (value.getClass().isArray()) return Array.getLength(value) == 0;
    if (isLogger(value.getClass())) return true;
    for (Class<?> owner : hierarchy(value.getClass()))
      for (Field f : owner.getDeclaredFields())
        if (!Modifier.isStatic(f.getModifiers())) return false;
    return true;
  }

  static boolean isLogger(Class<?> type) {
    return hierarchy(type).stream().anyMatch(owner -> LOGGERS.contains(owner.getName()));
  }

  /** A constant is often an instance of a class nested in its holder. */
  private static List<Class<?>> enclosing(Class<?> type) {
    List<Class<?>> found = new ArrayList<>();
    String name = type.getName();
    if (type.isHidden()) return found;
    for (int at = name.lastIndexOf('$'); at > 0; at = name.lastIndexOf('$', at - 1)) {
      try {
        found.add(Class.forName(name.substring(0, at), false, type.getClassLoader()));
      } catch (ClassNotFoundException notNested) {
        // The dollar sign was part of the name.
      }
    }
    return found;
  }

  private static Set<Class<?>> hierarchy(Class<?> type) {
    Set<Class<?>> all = new LinkedHashSet<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass()) all.add(c);
    for (Class<?> c = type; c != null; c = c.getSuperclass()) interfaces(c, all);
    return all;
  }

  private static void interfaces(Class<?> type, Set<Class<?>> all) {
    for (Class<?> parent : type.getInterfaces()) if (all.add(parent)) interfaces(parent, all);
  }
}
