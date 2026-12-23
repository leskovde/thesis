package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;

/**
 * Makes the objects that stand for gaps. They need the recorded class, or at least the types of the
 * places that hold them: storing anything else would let the JIT compiler remove the checks.
 */
final class StandIns {
  private final Restore restore;
  private final Memory memory;
  private final Gaps gaps;

  /** Declared types of the places that hold each unsaved object. */
  private final Map<Integer, Set<Class<?>>> holders = new HashMap<>();

  private final List<HeapNode> nodes;

  StandIns(Restore restore, Memory memory, Gaps gaps, List<HeapNode> nodes) {
    this.restore = restore;
    this.memory = memory;
    this.gaps = gaps;
    this.nodes = nodes;
  }

  void heldBy(Class<?> type, Value value) {
    if (value instanceof Value.Ref ref
        && type != Object.class
        && (nodes.get(ref.node()) instanceof HeapNode.Opaque
            || nodes.get(ref.node()) instanceof HeapNode.Lambda))
      holders.computeIfAbsent(ref.node(), k -> new LinkedHashSet<>()).add(type);
  }

  Object make(int id, Gap gap) {
    String name = nodes.get(id).type();
    Class<?> type;
    try {
      type = restore.type(name);
    } catch (ClassNotFoundException hidden) {
      return proxy(id, gap);
    }
    try {
      return type.isArray() ? Array.newInstance(type.getComponentType(), 0) : memory.allocate(type);
    } catch (ReflectiveOperationException | LinkageError e) {
      throw gaps.touch(gap, "Cannot make a stand-in of " + name + " for");
    }
  }

  private Set<Class<?>> types(int id) {
    Set<Class<?>> held = holders.getOrDefault(id, Set.of());
    if (!(nodes.get(id) instanceof HeapNode.Lambda lambda)) return held;
    Set<Class<?>> types = new LinkedHashSet<>();
    try {
      for (String name : lambda.interfaces()) types.add(restore.type(name));
      return types;
    } catch (ClassNotFoundException missing) {
      return held;
    }
  }

  // A lambda's class exists only in the recorded JVM, but its interface is enough to hold it.
  private Object proxy(int id, Gap gap) {
    Class<?>[] types = types(id).toArray(new Class<?>[0]);
    try {
      return Proxy.newProxyInstance(
          restore.loader(),
          types,
          (self, method, arguments) -> {
            throw gaps.touch(gap, "Called a gap in the recording:");
          });
    } catch (IllegalArgumentException notInterfaces) {
      throw gaps.touch(gap, "Cannot make a stand-in of " + nodes.get(id).type() + " for");
    }
  }
}
