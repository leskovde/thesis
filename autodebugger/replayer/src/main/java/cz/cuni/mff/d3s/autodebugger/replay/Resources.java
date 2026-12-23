package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.util.*;
import java.util.regex.*;
import org.jspecify.annotations.Nullable;

/**
 * Stand-ins for resources that a crossing returned, such as a database connection. All that the
 * program can learn from one is what its methods answer, and those are crossings in the record. So
 * a stand-in has all interfaces of the recorded class, no fields, and asks the record for every
 * answer. Whatever the record cannot answer ends the replay.
 */
final class Resources {
  private static final Pattern NUMBERED = Pattern.compile("resource (\\d+) outside the heap");

  /**
   * @param type the recorded class, which the stand-in is no instance of
   */
  record Resource(Class<?> type, Gaps.Known known) {}

  private final Restore restore;
  private final Gaps gaps;
  private final Map<String, Object> byIdentity = new HashMap<>();

  Resources(Restore restore, Gaps gaps) {
    this.restore = restore;
    this.gaps = gaps;
  }

  /** What tells an unsaved object from the others in one call record, if the recorder saved it. */
  static Optional<String> identity(HeapNode node) {
    if (!(node instanceof HeapNode.Opaque opaque)) return Optional.empty();
    Matcher number = NUMBERED.matcher(opaque.reason());
    return number.matches() ? Optional.of(number.group(1)) : Optional.empty();
  }

  /** The state before holds this object. Its place is a gap, also if a crossing returns it. */
  void held(HeapNode node, Object standIn) {
    identity(node).ifPresent(identity -> byIdentity.put(identity, standIn));
  }

  /** The object that a crossing returned, or null if there can be no stand-in for it. */
  @Nullable Object returned(HeapNode node, Gap gap, Crossings crossings) {
    String identity = identity(node).orElse(null);
    if (identity == null) return null;
    Object known = byIdentity.get(identity);
    // One that only an unread object leads to has no stand-in that could be returned.
    if (known != null) return known.getClass() == Object.class ? null : known;
    try {
      Class<?> type = restore.type(node.type());
      Object made =
          Proxy.newProxyInstance(
              restore.loader(),
              interfaces(type).toArray(new Class<?>[0]),
              (self, method, arguments) -> ask(crossings, gap, self, method, arguments));
      gaps.add(made, new Resource(type, new Gaps.Known(node, List.of(), gap, 0)));
      byIdentity.put(identity, made);
      return made;
    } catch (ClassNotFoundException | LinkageError | IllegalArgumentException impossible) {
      return null;
    }
  }

  private @Nullable Object ask(
      Crossings crossings, Gap gap, Object self, Method method, Object @Nullable [] arguments)
      throws Throwable {
    // Nobody records these, and the identity of the stand-in would give a wrong answer.
    if (method.getDeclaringClass() == Object.class)
      throw gaps.touch(gap, "Asked for " + method.getName() + " of an unsaved object:");
    List<@Nullable Object> all = new ArrayList<>();
    all.add(self);
    if (arguments != null) Collections.addAll(all, arguments);
    MethodType type = MethodType.methodType(method.getReturnType(), method.getParameterTypes());
    MethodRef called =
        new MethodRef(
            method.getDeclaringClass().getName(), method.getName(), type.descriptorString());
    return crossings.answer(
        called, type.insertParameterTypes(0, Object.class), false, all.toArray());
  }

  /** Whether a call of this method on the resource runs what the record says was run. */
  boolean isSame(MethodRef recorded, MethodRef called, @Nullable Resource receiver) {
    if (recorded.equals(called)) return true;
    // The record names the class that implements the method, the program often an interface.
    if (receiver == null
        || !recorded.name().equals(called.name())
        || !parameters(recorded).equals(parameters(called))) return false;
    try {
      return restore.type(recorded.className()).isAssignableFrom(receiver.type());
    } catch (ClassNotFoundException e) {
      return false;
    }
  }

  private static String parameters(MethodRef method) {
    return method.descriptor().substring(0, method.descriptor().indexOf(')'));
  }

  private static Set<Class<?>> interfaces(Class<?> type) {
    Set<Class<?>> all = new LinkedHashSet<>();
    if (type.isInterface()) all.add(type);
    for (Class<?> c = type; c != null; c = c.getSuperclass())
      all.addAll(Arrays.asList(c.getInterfaces()));
    return all;
  }
}
