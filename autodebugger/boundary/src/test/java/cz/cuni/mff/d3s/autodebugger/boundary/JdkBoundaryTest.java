package cz.cuni.mff.d3s.autodebugger.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** A misspelt entry would silently record nothing, so each one is looked up in the real JDK. */
class JdkBoundaryTest {
  @Test
  void everyEntryNamesRealMethodsOfTheKindItClaims() {
    assertEquals(List.of(), problems());
  }

  /** Lets the same check run on another JDK: prints nothing when all is well. */
  public static void main(String[] args) {
    problems().forEach(System.out::println);
  }

  private static List<String> problems() {
    List<String> problems = new ArrayList<>();
    for (BoundaryMethod entry : JdkBoundary.methods()) {
      Class<?> owner = load(entry.owner(), problems);
      if (owner == null) {
        continue;
      }
      if (entry.reach() == BoundaryMethod.Reach.IMPLEMENTATIONS) {
        if (!owner.isInterface()) {
          problems.add("not an interface: " + entry);
        }
        continue;
      }
      List<Executable> found =
          Stream.<Executable>concat(
                  Arrays.stream(owner.getDeclaredMethods()),
                  Arrays.stream(owner.getDeclaredConstructors()))
              .filter(method -> entry.names(name(method), descriptor(method)))
              .toList();
      if (found.isEmpty()) {
        problems.add("no such method: " + entry);
      }
      for (Executable method : found) {
        if (Modifier.isNative(method.getModifiers()) != entry.isNative()) {
          problems.add("native flag is wrong: " + method);
        }
      }
    }
    JdkBoundary.handles().forEach(name -> load(name, problems));
    JdkBoundary.callersOfNatives().forEach(name -> load(name, problems));
    return problems;
  }

  private static @Nullable Class<?> load(String name, List<String> problems) {
    try {
      return Class.forName(name, false, ClassLoader.getPlatformClassLoader());
    } catch (ClassNotFoundException e) {
      problems.add("no such class: " + name);
      return null;
    }
  }

  private static String name(Executable method) {
    return method instanceof Constructor ? "<init>" : method.getName();
  }

  private static String descriptor(Executable method) {
    Class<?> result = method instanceof Method m ? m.getReturnType() : void.class;
    return MethodType.methodType(result, method.getParameterTypes()).descriptorString();
  }
}
