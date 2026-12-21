package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.invoke.*;
import java.lang.reflect.Array;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Link a rewritten call site to its loader's interaction queue, never to the original target. */
public final class Crossings {
  private final Thread owner = Thread.currentThread();
  private final Queue<Interaction> remaining;
  private final Restore restore;
  private volatile @Nullable String failure;
  private boolean active;

  Crossings(List<Interaction> interactions, Restore restore) {
    this.remaining = new ArrayDeque<>(interactions);
    this.restore = restore;
  }

  void begin() {
    active = true;
  }

  void end() {
    active = false;
  }

  void verify() {
    if (failure != null) throw new IllegalArgumentException(failure);
    if (!remaining.isEmpty())
      throw new IllegalArgumentException(
          "Unused recorded crossing " + remaining.element().method());
  }

  public static java.lang.invoke.CallSite bootstrap(
      MethodHandles.Lookup lookup,
      String name,
      MethodType type,
      String owner,
      String descriptor,
      int isStatic)
      throws ReflectiveOperationException {
    ApplicationLoader loader = (ApplicationLoader) lookup.lookupClass().getClassLoader();
    MethodRef method = new MethodRef(owner, name, descriptor);
    MethodHandle handler =
        MethodHandles.lookup()
            .findVirtual(
                Crossings.class,
                "answer",
                MethodType.methodType(
                    Object.class,
                    MethodRef.class,
                    MethodType.class,
                    boolean.class,
                    Object[].class));
    handler =
        MethodHandles.insertArguments(handler, 0, loader.crossings(), method, type, isStatic != 0);
    return new ConstantCallSite(
        handler.asCollector(Object[].class, type.parameterCount()).asType(type));
  }

  @Nullable Object answer(MethodRef method, MethodType type, boolean isStatic, Object[] args)
      throws Throwable {
    Throwable thrown;
    try {
      if (Thread.currentThread() != owner || !active || failure != null)
        throw new IllegalStateException("Crossing outside replay " + method);
      Interaction next = remaining.poll();
      if (next == null || !next.method().equals(method))
        throw new IllegalArgumentException("Unrecorded crossing " + method);
      Class<?>[] types = type.parameterArray();
      if (isStatic) {
        types = type.insertParameterTypes(0, Object.class).parameterArray();
        Object[] roots = new Object[args.length + 1];
        System.arraycopy(args, 0, roots, 1, args.length);
        args = roots;
      } else if (args[0] == null) throw new IllegalArgumentException("Null crossing receiver");
      if (!CanonicalForm.equivalent(next.arguments(), ReflectiveCapture.snapshot(types, args)))
        throw new IllegalArgumentException("Changed crossing arguments " + method);
      if (!CanonicalForm.equivalent(next.arguments(), next.after()))
        applyChanges(next.after(), types, args);
      Object[] result = restore.roots(Compare.state(next.outcome()));
      if (next.outcome() instanceof Outcome.Returned returned) {
        if (type.returnType() == void.class && result.length == 0) return null;
        if (result.length != 1
            || !Restore.compatible(type.returnType(), returned.result().roots().get(0))
            || (!type.returnType().isPrimitive()
                && result[0] != null
                && !type.returnType().isInstance(result[0])))
          throw new IllegalArgumentException("Incompatible crossing result");
        return result[0];
      }
      thrown = (Throwable) result[0];
      if (!thrown.getClass().getName().equals(((Outcome.Threw) next.outcome()).type()))
        throw new IllegalArgumentException("Wrong crossing exception");
    } catch (Throwable problem) {
      failure = "Blocked " + method + ": " + problem;
      throw problem;
    }
    throw thrown;
  }

  // Copy into the actual buffers so caller aliases see writes. Refuse changes we can't apply.
  private void applyChanges(Snapshot after, Class<?>[] types, Object[] args)
      throws ReflectiveOperationException {
    Object[] changed = restore.roots(after);
    for (int i = 0; i < args.length; i++) {
      if (args[i] != null
          && args[i].getClass().isArray()
          && args[i].getClass().getComponentType().isPrimitive()) {
        System.arraycopy(changed[i], 0, args[i], 0, Array.getLength(args[i]));
      }
    }
    if (!CanonicalForm.equivalent(after, ReflectiveCapture.snapshot(types, args)))
      throw new IllegalArgumentException("Unsupported crossing mutation");
  }
}
