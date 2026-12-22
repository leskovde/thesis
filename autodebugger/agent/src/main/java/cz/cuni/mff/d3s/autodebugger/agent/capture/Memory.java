package cz.cuni.mff.d3s.autodebugger.agent.capture;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.jspecify.annotations.Nullable;

/**
 * Reads fields directly from memory. Unlike reflection this works for private fields in any module,
 * for records and hidden classes, and never initialises a class.
 *
 * <p>It uses the JDK's internal {@code Unsafe} through constant method handles, which the JIT
 * compiles to plain loads. {@link MemoryAccess#open} must run before this class is first used.
 */
public final class Memory {
  private static final Object UNSAFE;
  private static final MethodHandle INT;
  private static final MethodHandle LONG;
  private static final MethodHandle BOOLEAN;
  private static final MethodHandle BYTE;
  private static final MethodHandle SHORT;
  private static final MethodHandle CHAR;
  private static final MethodHandle FLOAT;
  private static final MethodHandle DOUBLE;
  private static final MethodHandle REFERENCE;
  private static final MethodHandle UNINITIALISED;
  private static final MethodHandle FIND_LOADED;
  private static final Slot THREAD_ID;

  static {
    try {
      Class<?> type = Class.forName("jdk.internal.misc.Unsafe");
      UNSAFE = type.getMethod("getUnsafe").invoke(null);
      INT = reader("getInt", int.class);
      LONG = reader("getLong", long.class);
      BOOLEAN = reader("getBoolean", boolean.class);
      BYTE = reader("getByte", byte.class);
      SHORT = reader("getShort", short.class);
      CHAR = reader("getChar", char.class);
      FLOAT = reader("getFloat", float.class);
      DOUBLE = reader("getDouble", double.class);
      REFERENCE = reader("getReference", Object.class);
      UNINITIALISED =
          MethodHandles.lookup()
              .findVirtual(
                  type, "shouldBeInitialized", MethodType.methodType(boolean.class, Class.class))
              .bindTo(UNSAFE);
      FIND_LOADED =
          MethodHandles.privateLookupIn(ClassLoader.class, MethodHandles.lookup())
              .findVirtual(
                  ClassLoader.class,
                  "findLoadedClass",
                  MethodType.methodType(Class.class, String.class));
      THREAD_ID = slot(Thread.class.getDeclaredField("tid"));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("this JVM does not allow reading object state", e);
    }
  }

  private Memory() {}

  private static MethodHandle reader(String name, Class<?> result)
      throws ReflectiveOperationException {
    return MethodHandles.lookup()
        .findVirtual(
            UNSAFE.getClass(), name, MethodType.methodType(result, Object.class, long.class))
        .bindTo(UNSAFE);
  }

  /** Where a field lives; for a static field also the object that holds it. */
  static Slot slot(Field field) {
    try {
      Class<?> unsafe = UNSAFE.getClass();
      boolean isStatic = Modifier.isStatic(field.getModifiers());
      Object base =
          isStatic ? unsafe.getMethod("staticFieldBase", Field.class).invoke(UNSAFE, field) : null;
      long offset =
          (long)
              unsafe
                  .getMethod(isStatic ? "staticFieldOffset" : "objectFieldOffset", Field.class)
                  .invoke(UNSAFE, field);
      Class<?> type = field.getType();
      char kind = type.isPrimitive() ? type.descriptorString().charAt(0) : 'L';
      return new Slot(field.getDeclaringClass(), field.getName(), kind, offset, base);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("cannot locate " + field, e);
    }
  }

  static @Nullable Object reference(@Nullable Object holder, long offset) {
    try {
      return (Object) REFERENCE.invokeExact(holder, offset);
    } catch (Throwable e) {
      throw unexpected(e);
    }
  }

  /** The value of a primitive slot, in the encoding of {@link Bits}. */
  static long bits(@Nullable Object holder, long offset, char kind) {
    try {
      return switch (kind) {
        case 'Z' -> (boolean) BOOLEAN.invokeExact(holder, offset) ? 1 : 0;
        case 'B' -> (byte) BYTE.invokeExact(holder, offset);
        case 'S' -> (short) SHORT.invokeExact(holder, offset);
        case 'C' -> (char) CHAR.invokeExact(holder, offset);
        case 'I' -> (int) INT.invokeExact(holder, offset);
        case 'J' -> (long) LONG.invokeExact(holder, offset);
        case 'F' -> Bits.of((float) FLOAT.invokeExact(holder, offset));
        case 'D' -> Bits.of((double) DOUBLE.invokeExact(holder, offset));
        default -> throw new IllegalArgumentException("not a primitive: " + kind);
      };
    } catch (Throwable e) {
      throw unexpected(e);
    }
  }

  /** False only once the static initialiser has completed. */
  static boolean uninitialised(Class<?> type) {
    try {
      return (boolean) UNINITIALISED.invokeExact(type);
    } catch (Throwable e) {
      throw unexpected(e);
    }
  }

  /** Finds a class the loader already knows, without loading anything. */
  static @Nullable Class<?> loaded(ClassLoader loader, String name) {
    try {
      return (Class<?>) FIND_LOADED.invokeExact(loader, name);
    } catch (Throwable e) {
      throw unexpected(e);
    }
  }

  /** The thread's id, even if its class overrides {@code getId}. */
  public static long threadId(Thread thread) {
    return THREAD_ID.bits(thread);
  }

  private static RuntimeException unexpected(Throwable e) {
    if (e instanceof Error error) {
      throw error;
    }
    return new IllegalStateException(e);
  }
}
