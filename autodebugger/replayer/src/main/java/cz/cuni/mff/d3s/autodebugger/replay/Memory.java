package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.*;
import org.jspecify.annotations.Nullable;

/** Keep all VM-specific operations here. Field offsets always come from validated local fields. */
final class Memory {
  private final Class<?> api;
  private final Object unsafe;

  Memory() throws ReflectiveOperationException {
    api = Class.forName("jdk.internal.misc.Unsafe");
    unsafe = api.getMethod("getUnsafe").invoke(null);
  }

  // An implemented interface may still be uninitialized. Field.get would run its initializer.
  // Standalone captures also run in test JVMs without an open jdk.internal.misc package.
  private static final class Initialization {
    static final Object UNSAFE;
    static final Method PENDING;
    static final Method FIND_LOADED;

    static {
      try {
        Class<?> type = Class.forName("sun.misc.Unsafe");
        Field field = type.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        UNSAFE = field.get(null);
        PENDING = type.getMethod("shouldBeInitialized", Class.class);
        FIND_LOADED = ClassLoader.class.getDeclaredMethod("findLoadedClass", String.class);
        FIND_LOADED.setAccessible(true);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Cannot check class initialization", e);
      }
    }
  }

  static @Nullable Class<?> loaded(ClassLoader loader, String name) {
    try {
      return (Class<?>) Initialization.FIND_LOADED.invoke(loader, name);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Cannot check if " + name + " is loaded", e);
    }
  }

  static boolean initialized(Class<?> type) {
    try {
      return !(boolean) Initialization.PENDING.invoke(Initialization.UNSAFE, type);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Cannot check initialization of " + type, e);
    }
  }

  /**
   * Every JVM iterates Map.of and Set.of in an order of its own. Pick one, so that a replay in a
   * restarted worker gives the same result. Must run before anything is compiled.
   */
  static void fixIterationOrder() throws ReflectiveOperationException {
    Memory memory = new Memory();
    Class<?> owner = Class.forName("java.util.ImmutableCollections");
    memory.setConstant(owner.getDeclaredField("SALT32L"), "putLong", long.class, 0L);
    memory.setConstant(owner.getDeclaredField("REVERSE"), "putBoolean", boolean.class, false);
  }

  private void setConstant(Field field, String put, Class<?> type, Object value)
      throws ReflectiveOperationException {
    Object base = api.getMethod("staticFieldBase", Field.class).invoke(unsafe, field);
    Object offset = api.getMethod("staticFieldOffset", Field.class).invoke(unsafe, field);
    api.getMethod(put, Object.class, long.class, type).invoke(unsafe, base, offset, value);
  }

  Object allocate(Class<?> type) throws ReflectiveOperationException {
    return api.getMethod("allocateInstance", Class.class).invoke(unsafe, type);
  }

  void set(Object receiver, Field field, @Nullable Object value)
      throws ReflectiveOperationException {
    Class<?> type = field.getType();
    if (!field.getDeclaringClass().isRecord()) {
      field.set(receiver, value);
      return;
    }
    // Field.set rejects record components even when accessible.
    String suffix = "Reference";
    Class<?> parameter = Object.class;
    if (type.isPrimitive()) {
      String name = type.getName();
      suffix = Character.toUpperCase(name.charAt(0)) + name.substring(1);
      parameter = type;
    } else if (value != null && !type.isInstance(value))
      throw new IllegalArgumentException("Incompatible record component " + field);
    Object offset = api.getMethod("objectFieldOffset", Field.class).invoke(unsafe, field);
    api.getMethod("put" + suffix, Object.class, long.class, parameter)
        .invoke(unsafe, receiver, offset, value);
  }
}
