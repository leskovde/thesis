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
      throw new IllegalArgumentException("Static roots changed");
    if (!statics.isEmpty()) Class.forName(owner.getName(), true, loader);
    Object[] roots = restore.roots(before, statics);
    if ((roots[0] == null) != (method.isConstructor() || Modifier.isStatic(target.getModifiers())))
      throw new IllegalArgumentException("Invalid receiver");
    if (roots[0] != null && Catalogue.resolve(method, roots[0].getClass()) != null)
      throw new IllegalArgumentException("Target implements a boundary " + method);
    if (!CanonicalForm.equivalent(
        before, restore.capture().knowing(owner).capture(types, roots, statics)))
      throw new IllegalArgumentException("Cannot reconstruct before");
    Object[] args = Arrays.copyOfRange(roots, 1, roots.length);
    Outcome actual;
    Crossings crossings = loader.crossings();
    crossings.begin();
    try {
      Object result;
      if (target instanceof Constructor<?> constructor) {
        roots[0] = constructor.newInstance(args);
        result = null;
      } else result = ((Method) target).invoke(roots[0], args);
      crossings.end();
      actual = restore.capture().knowing(owner).result(type.returnType(), result);
    } catch (InvocationTargetException error) {
      crossings.end();
      Throwable cause = Objects.requireNonNull(error.getCause());
      if (cause instanceof LinkageError || cause instanceof VirtualMachineError)
        throw new IllegalArgumentException("JVM or linkage failure", cause);
      actual = restore.capture().knowing(owner).failure(cause);
    }
    crossings.verify();
    return new Observation.Observed(
        actual, restore.capture().knowing(owner).capture(types, roots, statics), policy);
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
