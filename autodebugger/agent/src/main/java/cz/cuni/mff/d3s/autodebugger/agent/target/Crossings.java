package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.boundary.BoundaryMethod;
import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.bytebuddy.jar.asm.ClassReader;
import org.jspecify.annotations.Nullable;

/** Decides which methods of a class are crossings according to the boundary catalogue. */
final class Crossings {
  private final Map<String, List<BoundaryMethod>> declared = new HashMap<>();

  /** Boundary interfaces present in this JVM, with the names and descriptors of their methods. */
  private final Map<Class<?>, Set<String>> interfaces = new HashMap<>();

  /** Classes known to implement each boundary interface, by name, the interface included. */
  private final Map<Class<?>, Set<String>> implementers = new HashMap<>();

  Crossings() {
    for (BoundaryMethod method : JdkBoundary.methods()) {
      if (method.isNative()) {
        continue;
      }
      if (method.reach() == BoundaryMethod.Reach.DECLARED) {
        declared.computeIfAbsent(method.owner(), o -> new ArrayList<>()).add(method);
        continue;
      }
      try {
        Class<?> type = Class.forName(method.owner(), false, ClassLoader.getPlatformClassLoader());
        Set<String> names = new HashSet<>();
        for (Method each : type.getMethods()) {
          names.add(
              each.getName()
                  + MethodType.methodType(each.getReturnType(), each.getParameterTypes())
                      .descriptorString());
        }
        interfaces.put(type, names);
        Set<String> known = ConcurrentHashMap.newKeySet();
        known.add(type.getName());
        implementers.put(type, known);
      } catch (ClassNotFoundException e) {
        // This runtime has no java.sql module, so nothing can implement the interface.
      }
    }
  }

  /** Whether a loaded class may contain crossings, judged without its bytecode. */
  boolean mayConcern(Class<?> type) {
    if (declared.containsKey(type.getName())) {
      return true;
    }
    return !type.isInterface()
        && interfaces.keySet().stream().anyMatch(each -> each.isAssignableFrom(type));
  }

  /** The same question while the class may still be loading. */
  boolean mayConcern(String name, @Nullable Class<?> type, ClassReader reader) {
    if (type != null) {
      return mayConcern(type);
    }
    if (declared.containsKey(name)) {
      return true;
    }
    List<String> supertypes = new ArrayList<>(List.of(reader.getInterfaces()));
    String superName = reader.getSuperName();
    if (superName != null) {
      supertypes.add(superName);
    }
    supertypes.replaceAll(each -> each.replace('/', '.'));
    boolean concerns = false;
    for (Set<String> known : implementers.values()) {
      if (supertypes.stream().anyMatch(known::contains)) {
        known.add(name);
        concerns = true;
      }
    }
    return concerns;
  }

  boolean concerns(
      String name, @Nullable Class<?> type, ClassOutline outline, ClassOutline.Method method) {
    for (BoundaryMethod entry : declared.getOrDefault(name, List.of())) {
      if (entry.names(method.name, method.descriptor)) {
        return true;
      }
    }
    for (Map.Entry<Class<?>, Set<String>> each : interfaces.entrySet()) {
      Class<?> boundary = each.getKey();
      boolean implementsIt =
          type != null
              ? boundary.isAssignableFrom(type) && !type.isInterface()
              : outline.supertypes().stream()
                  .anyMatch(implementers.getOrDefault(boundary, Set.of())::contains);
      if (implementsIt && each.getValue().contains(method.key())) {
        return true;
      }
    }
    return false;
  }

  /** Remembers an implementing class that is already loaded, for the sake of its subclasses. */
  void noteLoaded(Class<?> type) {
    interfaces
        .keySet()
        .forEach(
            boundary -> {
              if (boundary.isAssignableFrom(type)) {
                implementers.getOrDefault(boundary, Set.of()).add(type.getName());
              }
            });
  }
}
