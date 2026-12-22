package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.Serializable;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Makes a lambda from its record alone, as a replayer would. Shows that the record suffices. */
final class RebuiltLambda {
  private RebuiltLambda() {}

  static Object of(HeapNode.Lambda lambda, List<@Nullable Object> captured) throws Throwable {
    ClassLoader loader = RebuiltLambda.class.getClassLoader();
    MethodHandles.Lookup lookup = lookup(Class.forName(lambda.createdIn(), false, loader));
    List<Class<?>> interfaces = new ArrayList<>();
    for (String name : lambda.interfaces()) {
      interfaces.add(Class.forName(name, false, loader));
    }
    Class<?> functional = interfaces.remove(0);
    List<Method> open =
        Arrays.stream(functional.getMethods())
            .filter(method -> Modifier.isAbstract(method.getModifiers()))
            // Comparator declares it again, although every object has one.
            .filter(method -> !method.getName().equals("equals"))
            .toList();
    MethodType called = type(open.get(0));
    MethodHandle target = target(lookup, lambda.implementation(), loader);
    MethodType taken = target.type();
    int count = captured.size();
    MethodType exact = taken.dropParameterTypes(0, count);
    for (int i = 0; i < exact.parameterCount(); i++) {
      if (!called.parameterType(i).isPrimitive()) {
        exact = exact.changeParameterType(i, boxed(exact.parameterType(i)));
      } else {
        exact = exact.changeParameterType(i, called.parameterType(i));
      }
    }
    if (called.returnType().isPrimitive()) {
      exact = exact.changeReturnType(called.returnType());
    } else {
      exact = exact.changeReturnType(boxed(exact.returnType()));
    }
    boolean isPortable =
        Serializable.class.isAssignableFrom(functional) || interfaces.contains(Serializable.class);
    List<Object> arguments = new ArrayList<>(List.of(called, target, exact));
    arguments.add(
        LambdaMetafactory.FLAG_MARKERS
            | LambdaMetafactory.FLAG_BRIDGES
            | (isPortable ? LambdaMetafactory.FLAG_SERIALIZABLE : 0));
    arguments.add(interfaces.size());
    arguments.addAll(interfaces);
    List<MethodType> bridges =
        open.stream().map(RebuiltLambda::type).distinct().filter(t -> !t.equals(called)).toList();
    arguments.add(bridges.size());
    arguments.addAll(bridges);
    return LambdaMetafactory.altMetafactory(
            lookup,
            open.get(0).getName(),
            MethodType.methodType(functional, taken.parameterList().subList(0, count)),
            arguments.toArray())
        .getTarget()
        .invokeWithArguments(captured);
  }

  /**
   * All rights of the class. From outside its module {@code privateLookupIn} does not give them,
   * and the metafactory insists on them, so classes of the JDK need the JDK's own lookup.
   */
  private static MethodHandles.Lookup lookup(Class<?> creator) throws ReflectiveOperationException {
    if (creator.getModule() == RebuiltLambda.class.getModule()) {
      return MethodHandles.privateLookupIn(creator, MethodHandles.lookup());
    }
    Field all = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
    all.setAccessible(true);
    return ((MethodHandles.Lookup) all.get(null)).in(creator);
  }

  private static MethodType type(Method method) {
    return MethodType.methodType(method.getReturnType(), method.getParameterTypes());
  }

  private static Class<?> boxed(Class<?> type) {
    return MethodType.methodType(type).wrap().returnType();
  }

  private static MethodHandle target(
      MethodHandles.Lookup lookup, MethodRef method, ClassLoader loader)
      throws ReflectiveOperationException {
    Class<?> owner = Class.forName(method.className(), false, loader);
    MethodType type = MethodType.fromMethodDescriptorString(method.descriptor(), loader);
    if (method.isConstructor()) {
      return lookup.findConstructor(owner, type);
    }
    // The record does not say static or not; a class cannot have both with one descriptor.
    try {
      return lookup.findStatic(owner, method.name(), type);
    } catch (NoSuchMethodException | IllegalAccessException notStatic) {
      return lookup.findVirtual(owner, method.name(), type);
    }
  }
}
