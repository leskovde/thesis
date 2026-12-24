package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent.ImmutableOrder;
import java.lang.reflect.*;
import java.util.Optional;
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

  // These VM constants can be folded by the JIT. Write them once at startup, before
  // loading application classes. Never use an offset or field type from the recording.
  static void fixIterationOrder(Optional<ImmutableOrder> recorded)
      throws ReflectiveOperationException {
    Field salt;
    Field reverse;
    try {
      Class<?> owner = Class.forName("java.util.ImmutableCollections");
      salt = owner.getDeclaredField("SALT32L");
      reverse = owner.getDeclaredField("REVERSE");
    } catch (ClassNotFoundException | NoSuchFieldException unsupported) {
      return;
    }
    if (!constant(salt, long.class) || !constant(reverse, boolean.class)) return;
    var order =
        recorded
            .filter(o -> o.salt() >= 0 && o.salt() <= 0xffff_ffffL)
            .orElse(new ImmutableOrder(0L, false));
    Memory memory = new Memory();
    memory.setConstant(salt, "putLong", long.class, order.salt());
    memory.setConstant(reverse, "putBoolean", boolean.class, order.isReversed());
  }

  static void number(Thread thread, long id) throws ReflectiveOperationException {
    Memory memory = new Memory();
    Object offset =
        memory
            .api
            .getMethod("objectFieldOffset", Field.class)
            .invoke(memory.unsafe, Thread.class.getDeclaredField("tid"));
    memory
        .api
        .getMethod("putLong", Object.class, long.class, long.class)
        .invoke(memory.unsafe, thread, offset, id);
  }

  private static boolean constant(Field field, Class<?> type) {
    return field.getType() == type
        && Modifier.isStatic(field.getModifiers())
        && Modifier.isFinal(field.getModifiers());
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
