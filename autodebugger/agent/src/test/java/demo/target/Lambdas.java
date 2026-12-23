package demo.target;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;
import java.util.function.UnaryOperator;

/** Makes a lambda of each kind when it starts, and shows them to a method once per input line. */
public final class Lambdas {
  private Lambdas() {}

  interface Marker {}

  interface Portable<T, R> extends Function<T, R>, Serializable {}

  interface Change<T> {
    T apply(T value);
  }

  /** Has a bridge method, because it narrows the type. */
  interface TextChange extends Change<String> {
    @Override
    String apply(String value);
  }

  static class Parent {
    String name(String of) {
      return "parent of " + of;
    }
  }

  static final class Inner {
    private final int size;

    private Inner(int size) {
      this.size = size;
    }

    private int plus(int more) {
      return size + more;
    }

    @Override
    public String toString() {
      return "inner " + size;
    }
  }

  private record Case(String name, Object lambda, List<Object> arguments) {}

  static final class Maker extends Parent {
    @Override
    String name(String of) {
      return "child of " + of;
    }

    private List<Case> cases() throws Throwable {
      List<Case> cases = new ArrayList<>();
      String text = "x";
      int small = 5;
      long big = 1L << 40;
      double half = 0.5;
      add(cases, "no capture", (Function<Integer, Integer>) x -> x + 1, 4);
      add(cases, "captures", (Function<Integer, String>) x -> x + text + small + big + half, 4);
      add(cases, "this", (UnaryOperator<String>) x -> name(x) + "!", "me");
      add(cases, "static reference", (ToIntFunction<String>) Integer::parseInt, "12");
      add(cases, "bound reference", (UnaryOperator<String>) text::concat, "y");
      add(cases, "unbound reference", (Function<String, Integer>) String::length, "four");
      add(
          cases,
          "interface reference",
          (Function<CharSequence, Integer>) CharSequence::length,
          "ab");
      add(cases, "constructor", (Function<String, StringBuilder>) StringBuilder::new, "built");
      add(cases, "private constructor", (IntFunction<Inner>) Inner::new, 3);
      add(
          cases,
          "private reference",
          (BiFunction<Inner, Integer, Integer>) Inner::plus,
          new Inner(4),
          3);
      add(cases, "array constructor", (IntFunction<int[]>) int[]::new, 2);
      add(cases, "varargs", (Function<String, String>) Lambdas::join, "one");
      add(cases, "super", (UnaryOperator<String>) super::name, "me");
      add(cases, "own method", (UnaryOperator<String>) this::name, "me");
      add(cases, "serializable", (Portable<String, Integer>) String::length, "four");
      add(cases, "marker", (Function<String, String> & Marker) x -> x + x, "ab");
      add(cases, "bridge", (TextChange) x -> x + "?", "why");
      add(cases, "boxing only", (IntFunction<Integer>) Integer::valueOf, 3);
      add(cases, "boxed result", (ToLongFunction<String>) Lambdas::boxedLength, "four");
      add(cases, "two boxes", (BiFunction<Long, Integer, String>) Lambdas::mixed, 1L, 2);
      add(cases, "of the JDK", Function.identity(), "same");
      add(cases, "comparator", Comparator.comparing(String::length), "longer", "short");
      // From here on, the class of the lambda does not say enough.
      add(cases, "boxed twice?", (Function<Integer, Integer>) Integer::intValue, 3);
      add(cases, "widened?", (Function<Integer, String>) Lambdas::wide, 3);
      add(cases, "one widened?", (BiFunction<Integer, Integer, String>) Lambdas::mixed, 1, 2);
      add(cases, "new object?", (Supplier<Object>) Object::new);
      add(cases, "handle?", withHandle(), "me");
      return cases;
    }

    /** What a compiler could ask for: the class then holds a method handle instead of calling. */
    private Object withHandle() throws Throwable {
      MethodHandles.Lookup lookup = MethodHandles.lookup();
      MethodHandle target =
          lookup.findSpecial(
              Parent.class, "name", MethodType.methodType(String.class, String.class), Maker.class);
      return LambdaMetafactory.metafactory(
              lookup,
              "apply",
              MethodType.methodType(TextChange.class, Maker.class),
              MethodType.methodType(String.class, String.class),
              target,
              MethodType.methodType(String.class, String.class))
          .getTarget()
          .invoke(this);
    }
  }

  static String join(Object... parts) {
    return Arrays.toString(parts);
  }

  static String wide(long value) {
    return "wide " + value;
  }

  static String mixed(long left, int right) {
    return left + " and " + right;
  }

  static Integer boxedLength(String text) {
    return text.length();
  }

  private static void add(List<Case> cases, String name, Object lambda, Object... arguments) {
    cases.add(new Case(name, lambda, List.of(arguments)));
  }

  /** Calls the only method that the interfaces of the lambda leave open. */
  public static String call(Object lambda, Object... arguments) throws Exception {
    for (Class<?> each : lambda.getClass().getInterfaces()) {
      for (Method method : each.getMethods()) {
        if (Modifier.isAbstract(method.getModifiers()) && !method.getName().equals("equals")) {
          method.setAccessible(true);
          Object result = method.invoke(lambda, arguments);
          return result instanceof int[] array ? "array of " + array.length : "" + result;
        }
      }
    }
    throw new IllegalArgumentException("not a lambda");
  }

  static void hold(String name, Object lambda, Object[] arguments, String answer) {}

  public static void main(String[] args) throws Throwable {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    List<Case> cases = new Maker().cases();
    System.out.println("ready");
    while (input.readLine() != null) {
      for (Case each : cases) {
        Object[] given = each.arguments().toArray();
        String answer = each.name().endsWith("?") ? "" : call(each.lambda(), given);
        hold(each.name(), each.lambda(), given, answer);
      }
      System.out.println("done");
    }
  }
}
