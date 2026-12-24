package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.util.*;

final class Invocation {
  private Invocation() {}

  static Observation run(
      CallRecord call, Snapshot before, ApplicationLoader loader, CrossingPolicy policy)
      throws ReflectiveOperationException {
    Restore restore = loader.restore;
    restore.validate(before);
    restore.validate(call.after());
    restore.validate(Compare.state(call.outcome()));
    for (Interaction interaction : call.interactions()) {
      restore.validate(interaction.arguments());
      restore.validate(interaction.after());
      restore.validate(Compare.state(interaction.outcome()));
    }
    MethodRef method = call.method();
    MethodType type = MethodType.fromMethodDescriptorString(method.descriptor(), loader);
    Class<?> owner = restore.type(method.className());
    Executable target = target(owner, method, type);
    target.setAccessible(true);
    Class<?>[] types = type.insertParameterTypes(0, owner).parameterArray();
    List<Field> statics = restore.staticFields(before);
    if (!statics.equals(restore.staticFields(call.after()))
        || !statics.equals(restore.staticFields(call.before())))
      throw new IllegalArgumentException("Static roots changed: " + statics);
    if (!statics.isEmpty()) Class.forName(owner.getName(), true, loader);
    Object[] roots = restore.before(before, statics, types, true);
    if ((roots[0] == null) != (method.isConstructor() || Modifier.isStatic(target.getModifiers())))
      throw new IllegalArgumentException("Invalid receiver");
    if (roots[0] != null && Catalogue.resolve(method, roots[0].getClass()) != null)
      throw new IllegalArgumentException("Target implements a boundary " + method);
    loader.gaps.verify();
    Snapshot rebuilt = restore.capture().knowing(owner).capture(types, roots, statics);
    if (!Canonical.equivalent(before, rebuilt))
      throw new IllegalArgumentException(
          "Cannot reconstruct " + Compare.difference("before", before, rebuilt).path());
    Object[] args = Arrays.copyOfRange(roots, 1, roots.length);
    Outcome actual;
    ReflectiveCapture ending = restore.capture().knowing(owner);
    Crossings crossings = loader.crossings();
    crossings.begin();
    try {
      Object result;
      if (target instanceof Constructor<?> constructor) {
        roots[0] = constructor.newInstance(args);
        result = null;
      } else result = ((Method) target).invoke(roots[0], args);
      crossings.end();
      loader.gaps.verify();
      actual = ending.result(type.returnType(), result);
    } catch (InvocationTargetException error) {
      crossings.end();
      loader.gaps.verify();
      Throwable cause = Objects.requireNonNull(error.getCause());
      if (cause instanceof LinkageError || cause instanceof VirtualMachineError)
        throw new IllegalArgumentException("JVM or linkage failure", cause);
      actual = ending.failure(cause);
    }
    crossings.verify();
    if (ending.unsupported() >= 0)
      return unsupported(new Places(actual, "outcome").of(ending.unsupported()), policy);
    ReflectiveCapture end = restore.capture().knowing(owner);
    Snapshot after = end.capture(types, roots, statics);
    if (end.unsupported() >= 0)
      return unsupported(new Places(after, "after").of(end.unsupported()), policy);
    Set<AddedField> more = new TreeSet<>(ending.added());
    more.addAll(end.added());
    var seen =
        new Observation.Observed(
            actual,
            after,
            policy,
            restore.untouched(),
            restore.unread(ending, end),
            restore.unsaved(ending, end),
            restore.sinks.writes(),
            List.copyOf(more));
    // The doubt may be about the result, unless the result is the recorded one.
    if (restore.doubt().isPresent()
        && !(before.equals(call.before())
            && Compare.judge(call, seen) instanceof Verdict.Reproduced))
      return new Observation.NotComparable(restore.doubt().get(), policy);
    return seen;
  }

  /** The replay made something, such as a lambda, that cannot be compared with anything. */
  private static Observation unsupported(String path, CrossingPolicy policy) {
    return new Observation.NotComparable("Cannot compare " + path, policy);
  }

  private static Executable target(Class<?> owner, MethodRef ref, MethodType type)
      throws NoSuchMethodException {
    if (ref.isConstructor() && type.returnType() == void.class)
      return owner.getDeclaredConstructor(type.parameterArray());
    for (Method m : owner.getDeclaredMethods()) {
      if (m.getName().equals(ref.name())
          && type.equals(MethodType.methodType(m.getReturnType(), m.getParameterTypes()))) return m;
    }
    throw new NoSuchMethodException(ref.toString());
  }
}
