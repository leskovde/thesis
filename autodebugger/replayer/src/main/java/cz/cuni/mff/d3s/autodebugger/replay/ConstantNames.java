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
  // A stream that the program puts in their place can have state of its own.
  private static final java.io.PrintStream OUT = System.out;
  private static final java.io.PrintStream ERR = System.err;
  private final IdentityHashMap<Object, Field> names = new IdentityHashMap<>();
  private final Set<Class<?>> scanned = new HashSet<>();
  private final Set<Class<?>> holders = new HashSet<>();

  ConstantNames() {
    try {
      names.put(OUT, System.class.getField("out"));
      names.putIfAbsent(ERR, System.class.getField("err"));
      names.put(System.in, System.class.getField("in"));
      Class<?> holder = Class.forName("java.nio.file.FileSystems$DefaultFileSystemHolder");
      names.put(
          java.nio.file.FileSystems.getDefault(), holder.getDeclaredField("defaultFileSystem"));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Unsupported JDK layout", e);
    }
  }

  void scan(Class<?> type) throws IllegalAccessException {
    if (type.isArray() || type == Class.class || type == String.class || !scanned.add(type)) return;
    Set<Class<?>> owners = hierarchy(type);
    if (!type.isHidden()) addEnclosing(type, owners);
    for (Class<?> owner : owners) {
      if (!holders.add(owner) || !Memory.initialized(owner)) continue;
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

  // A holder can name an instance of a nested class. Match the recorder's binary name
  // search without loading application classes or triggering an enclosing initializer.
  private static void addEnclosing(Class<?> type, Set<Class<?>> owners) {
    ClassLoader loader = type.getClassLoader();
    String name = type.getName();
    for (int i = name.lastIndexOf('$'); i > 0; i = name.lastIndexOf('$', i - 1)) {
      String outer = name.substring(0, i);
      if (loader == null || loader == ClassLoader.getPlatformClassLoader()) {
        try {
          owners.add(Class.forName(outer, false, loader));
        } catch (ClassNotFoundException ignored) {
          // A dollar sign is also legal in a top-level class name.
        }
      } else {
        Class<?> loaded = Memory.loaded(loader, outer);
        if (loaded != null) owners.add(loaded);
      }
    }
  }

  @Nullable Field lookup(Object value) throws IllegalAccessException {
    scan(value.getClass());
    if (value instanceof String || value instanceof Class<?> || value instanceof Enum<?>)
      return null;
    return names.get(value);
  }

  /** Whether the name says all about the object. Exceptions are those of the recorder. */
  static boolean identifies(Field field, Object value) {
    if (Catalogue.isPlatform(field.getDeclaringClass()) && Catalogue.isPlatform(value.getClass()))
      return !(value instanceof java.util.concurrent.ForkJoinPool) && value != System.in;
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
