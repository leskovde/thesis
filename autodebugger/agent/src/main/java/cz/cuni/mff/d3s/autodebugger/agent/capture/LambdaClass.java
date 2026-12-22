package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.bytebuddy.jar.asm.Type;
import org.jspecify.annotations.Nullable;

/**
 * Finds the method behind a lambda from the class that the JVM made for it, also when that was long
 * before the recorder came. The class calls the method, so its constant pool names it. The pool
 * does not say which entry it is, so everything else in there must be accounted for; if that is not
 * possible, the lambda stays opaque.
 */
final class LambdaClass {
  private static final String MARK = "$$Lambda";

  /** The primitive type inside each box, as a descriptor. */
  private static final Map<String, String> UNBOXED =
      Map.of(
          "java.lang.Boolean", "Z",
          "java.lang.Byte", "B",
          "java.lang.Character", "C",
          "java.lang.Double", "D",
          "java.lang.Float", "F",
          "java.lang.Integer", "I",
          "java.lang.Long", "J",
          "java.lang.Short", "S");

  /** Constructors that the generated class may call on its own account. */
  private static final Set<String> SUPPORT =
      Set.of(
          "java.lang.Object",
          "java.io.NotSerializableException",
          "java.lang.invoke.SerializedLambda");

  private LambdaClass() {}

  /** What to record for instances of the class, without what they captured; null if unknown. */
  static HeapNode.@Nullable Lambda describe(Class<?> type) {
    int mark = type.getName().lastIndexOf(MARK);
    if (!type.isHidden() || mark < 0 || type.getSuperclass() != Object.class) {
      return null;
    }
    String createdIn = type.getName().substring(0, mark);
    Class<?> host = type.getNestHost();
    if (host.isHidden()
        || !(createdIn.equals(host.getName()) || createdIn.startsWith(host.getName() + "$"))) {
      // Made by code of another hidden class, which nobody can look up.
      return null;
    }
    Field[] captured = type.getDeclaredFields();
    for (int i = 0; i < captured.length; i++) {
      if (!captured[i].getName().equals("arg$" + (i + 1))) {
        return null;
      }
    }
    Method called = called(type);
    try {
      MethodRef implementation =
          called == null || Pool.hasClassData(type)
              ? null
              : implementation(Pool.calls(type), captured.length, called);
      return implementation == null
          ? null
          : new HeapNode.Lambda(
              createdIn,
              Arrays.stream(type.getInterfaces()).map(Class::getName).toList(),
              implementation,
              List.of());
    } catch (ReflectiveOperationException e) {
      return null;
    }
  }

  /** The method of the interface; with bridges, any of them, as they differ in classes only. */
  private static @Nullable Method called(Class<?> type) {
    Method called = null;
    for (Method method : type.getDeclaredMethods()) {
      if (Set.of("writeReplace", "writeObject", "readObject").contains(method.getName())) {
        continue;
      }
      if (called != null
          && (!called.getName().equals(method.getName())
              || called.getParameterCount() != method.getParameterCount())) {
        return null;
      }
      called = method;
    }
    return called;
  }

  private static @Nullable MethodRef implementation(
      List<MethodRef> calls, int captured, Method called) {
    List<MethodRef> left = new ArrayList<>(calls);
    left.removeIf(call -> call.isConstructor() && SUPPORT.contains(call.className()));
    if (left.size() > 1) {
      left.removeIf(call -> isBoxing(call) || unboxed(call) != null);
    }
    if (left.size() != 1) {
      // E.g. Integer::intValue as a Function, whose arguments and results are converted as well.
      return null;
    }
    MethodRef found = left.get(0);
    int given = captured + called.getParameterCount();
    int taken = Type.getArgumentTypes(found.descriptor()).length;
    boolean isPlausible = given == taken || given == taken + 1;
    return isPlausible && isUnboxedExactly(found, called, calls) ? found : null;
  }

  /**
   * Whether every primitive that the method takes comes out of its own box. An {@code Integer}
   * passed as {@code long} is unboxed by {@code Integer.longValue}; the types of the method do not
   * tell, so whoever rebuilds the lambda would expect a {@code Long}.
   */
  private static boolean isUnboxedExactly(MethodRef found, Method called, List<MethodRef> calls) {
    Type[] given = Type.getArgumentTypes(called);
    Type[] taken = Type.getArgumentTypes(found.descriptor());
    Set<String> parameters = new HashSet<>();
    // From the end, because captured values come first.
    for (int i = 1; i <= Math.min(given.length, taken.length); i++) {
      if (isReference(given[given.length - i])) {
        parameters.add(taken[taken.length - i].getDescriptor());
      }
    }
    String result = Type.getReturnType(found.descriptor()).getClassName();
    for (MethodRef call : calls) {
      String inside = call.equals(found) ? null : unboxed(call);
      boolean isOwnBox = inside == null || inside.equals(UNBOXED.get(call.className()));
      boolean isForResult = call.className().equals(result) && !parameters.contains(inside);
      if (!isOwnBox && !isForResult) {
        return false;
      }
    }
    return true;
  }

  private static boolean isReference(Type type) {
    return type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY;
  }

  private static boolean isBoxing(MethodRef call) {
    String inside = UNBOXED.get(call.className());
    return inside != null
        && call.name().equals("valueOf")
        && call.descriptor().startsWith("(" + inside + ")");
  }

  /** The primitive type that the call takes out of a box, or null if it does something else. */
  private static @Nullable String unboxed(MethodRef call) {
    boolean isBox =
        UNBOXED.containsKey(call.className()) || call.className().equals("java.lang.Number");
    return isBox && call.name().endsWith("Value") && call.descriptor().startsWith("()")
        ? call.descriptor().substring(2)
        : null;
  }

  /** The JDK's own view of a class file that it no longer has. */
  private static final class Pool {
    private static final Object ACCESS;
    private static final Method POOL;
    private static final Method CLASS_DATA;
    private static final Method SIZE;
    private static final Method TAG;
    private static final Method MEMBER;

    static {
      try {
        Class<?> access = Class.forName("jdk.internal.access.JavaLangAccess");
        ACCESS =
            Class.forName("jdk.internal.access.SharedSecrets")
                .getMethod("getJavaLangAccess")
                .invoke(null);
        POOL = access.getMethod("getConstantPool", Class.class);
        CLASS_DATA = access.getMethod("classData", Class.class);
        Class<?> pool = Class.forName("jdk.internal.reflect.ConstantPool");
        SIZE = pool.getMethod("getSize");
        TAG = pool.getMethod("getTagAt", int.class);
        MEMBER = pool.getMethod("getMemberRefInfoAt", int.class);
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("this JVM does not show constant pools", e);
      }
    }

    /** With class data, the class calls a method handle stored there. No Java compiler asks so. */
    static boolean hasClassData(Class<?> type) throws ReflectiveOperationException {
      return CLASS_DATA.invoke(ACCESS, type) != null;
    }

    /** Every method that the class can call. Only reads names, so nothing is loaded. */
    static List<MethodRef> calls(Class<?> type) throws ReflectiveOperationException {
      Object pool = POOL.invoke(ACCESS, type);
      List<MethodRef> calls = new ArrayList<>();
      int size = (int) SIZE.invoke(pool);
      for (int i = 1; i < size; i++) {
        if (TAG.invoke(pool, i).toString().endsWith("METHODREF")) {
          String[] member = (String[]) MEMBER.invoke(pool, i);
          calls.add(new MethodRef(member[0].replace('/', '.'), member[1], member[2]));
        }
      }
      return calls;
    }
  }
}
