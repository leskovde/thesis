package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.invoke.*;
import java.lang.reflect.Array;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Link a rewritten call site to its loader's interaction queue, never to the original target. */
public final class Crossings {
  static final int INSTANCE = 0;
  static final int STATIC = 1;
  static final int DISPATCH = 2;
  private final Thread owner = Thread.currentThread();
  private final CrossingPolicy policy;
  private final Queue<Numbered> remaining = new ArrayDeque<>();
  private final Map<Key, Queue<Numbered>> matches = new HashMap<>();

  private record Numbered(int index, Interaction interaction) {}

  // Parameterless sources (including clocks and unbounded random draws) form a FIFO
  // per method. Receiver state is still checked before returning any answer.
  private record Key(MethodRef method, Snapshot arguments) {
    static Key of(MethodRef method, Snapshot arguments) {
      return new Key(
          method,
          method.descriptor().startsWith("()")
              ? new Snapshot(List.of(), List.of())
              : Canonical.of(arguments));
    }
  }

  private final Restore restore;
  private final Gaps gaps;
  private volatile @Nullable String failure;
  private boolean active;

  Crossings(List<Interaction> interactions, Restore restore, Gaps gaps, CrossingPolicy policy) {
    this.policy = policy;
    for (int i = 0; i < interactions.size(); i++) {
      Interaction interaction = interactions.get(i);
      Numbered numbered = new Numbered(i, interaction);
      if (policy == CrossingPolicy.STRICT) remaining.add(numbered);
      else
        matches
            .computeIfAbsent(
                Key.of(interaction.method(), interaction.arguments()), k -> new ArrayDeque<>())
            .add(numbered);
    }
    this.restore = restore;
    this.gaps = gaps;
  }

  void begin() {
    active = true;
  }

  void end() {
    active = false;
  }

  void verify() {
    if (failure != null) throw new IllegalArgumentException(failure);
    while (!remaining.isEmpty() && restore.sinks.passedOn(remaining.element().interaction()))
      remaining.remove();
    if (!remaining.isEmpty())
      throw new IllegalArgumentException(
          "Unused recorded crossing " + remaining.element().interaction().method());
  }

  public static void entered(Class<?> caller, int index) {
    var loader = (ApplicationLoader) caller.getClassLoader();
    var crossings = loader.crossings();
    if (crossings.active && crossings.owner == Thread.currentThread()) loader.enter(index);
  }

  public static void reject(Class<?> caller, String reason) {
    var loader = (ApplicationLoader) caller.getClassLoader();
    throw loader.crossings().blocked(reason);
  }

  IllegalArgumentException blocked(String reason) {
    failure = reason;
    return new IllegalArgumentException(reason);
  }

  public static java.lang.invoke.CallSite bootstrap(
      MethodHandles.Lookup lookup,
      String name,
      MethodType type,
      String owner,
      String descriptor,
      int mode)
      throws ReflectiveOperationException {
    ApplicationLoader loader = (ApplicationLoader) lookup.lookupClass().getClassLoader();
    MethodRef method = new MethodRef(owner, name, descriptor);
    MethodHandle handler;
    if (mode == DISPATCH) {
      var original = lookup.findVirtual(type.parameterType(0), name, type.dropParameterTypes(0, 1));
      handler =
          MethodHandles.lookup()
              .findVirtual(
                  Crossings.class,
                  "dispatch",
                  MethodType.methodType(
                      Object.class,
                      MethodRef.class,
                      MethodType.class,
                      MethodHandle.class,
                      Object[].class));
      handler =
          MethodHandles.insertArguments(handler, 0, loader.crossings(), method, type, original);
    } else {
      handler =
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
          MethodHandles.insertArguments(
              handler, 0, loader.crossings(), method, type, mode == STATIC);
    }
    return new ConstantCallSite(
        handler.asCollector(Object[].class, type.parameterCount()).asType(type));
  }

  @Nullable Object dispatch(MethodRef method, MethodType type, MethodHandle original, Object[] args)
      throws Throwable {
    MethodRef resolved = Catalogue.resolve(method, args[0].getClass());
    if (resolved != null) return answer(resolved, type, false, args);
    if (args[0] instanceof java.time.InstantSource
        && (method.name().equals("instant") || method.name().equals("millis"))) {
      String source = args[0].getClass().getName();
      if (source.equals("java.time.Clock$SystemInstantSource")) {
        MethodRef target =
            method.name().equals("instant")
                ? new MethodRef("java.time.Clock", "currentInstant", "()Ljava/time/Instant;")
                : new MethodRef("java.lang.System", "currentTimeMillis", "()J");
        return answer(target, type.dropParameterTypes(0, 1), true, new Object[0]);
      }
      // A clock of the application crosses the boundary itself if it has to.
      if (Catalogue.isPlatform(args[0].getClass())
          && !source.equals("java.time.Clock$FixedClock")) {
        throw blocked("Unsupported clock " + source);
      }
    }
    return original.asFixedArity().invokeWithArguments(args);
  }

  @Nullable Object answer(MethodRef method, MethodType type, boolean isStatic, Object[] args)
      throws Throwable {
    Throwable thrown;
    try {
      if (Thread.currentThread() != owner || !active || failure != null)
        throw new IllegalStateException("Crossing outside replay " + method);

      // The recorded JVM may have run it long before the call, and got another answer.
      if (!gaps.statics.initializing().isEmpty())
        throw new IllegalStateException("Crossing in a class initializer " + method);

      Class<?>[] types = type.parameterArray();
      if (isStatic) {
        types = type.insertParameterTypes(0, Object.class).parameterArray();
        Object[] roots = new Object[args.length + 1];
        System.arraycopy(args, 0, roots, 1, args.length);
        args = roots;
      } else if (args[0] == null) throw new IllegalArgumentException("Null crossing receiver");
      ReflectiveCapture capture = restore.capture();
      Snapshot before = capture.capture(types, args);
      while (policy == CrossingPolicy.STRICT
          && !remaining.isEmpty()
          && !restore.resources.isSame(
              remaining.element().interaction().method(), method, gaps.resource(args[0]))
          && restore.sinks.passedOn(remaining.element().interaction())) remaining.remove();
      Queue<Numbered> answers =
          policy == CrossingPolicy.STRICT ? remaining : matches.get(Key.of(method, before));
      Numbered numbered = answers == null ? null : answers.poll();
      if (numbered == null
          || !restore.resources.isSame(
              numbered.interaction().method(), method, gaps.resource(args[0])))
        throw new IllegalArgumentException("Unrecorded crossing " + method);
      Interaction next = numbered.interaction();
      String where = "interactions[" + numbered.index() + "]/";
      requireKnown(next, where);
      if (!Canonical.equivalent(next.arguments(), before))
        throw new IllegalArgumentException("Changed crossing arguments " + method);
      if (!CanonicalForm.equivalent(next.arguments(), next.after()))
        applyChanges(capture, before, CanonicalForm.of(next.after()), types, args);
      restore.sinks.crossed(method);
      Object[] result = result(next.outcome(), where + "outcome");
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
      // Closing resources on the way out fails too, and says less.
      if (failure == null) failure = "Blocked " + method + ": " + problem;
      throw problem;
    }
    throw thrown;
  }

  /** Restores what the crossing answered. */
  private Object[] result(Outcome outcome, String where) throws ReflectiveOperationException {
    Snapshot graph = Compare.state(outcome);
    if (returnsResource(outcome, graph)) {
      Gap gap = new Gap.Unread(where + "/result");
      HeapNode node = graph.nodes().get(((Value.Ref) graph.roots().get(0)).node());
      Object standIn = restore.resources.returned(node, gap, this);
      if (standIn == null) throw gaps.touch(gap, "Needed a gap in the recording:");
      return new Object[] {standIn};
    }
    return restore.outcome(outcome, where);
  }

  private static boolean returnsResource(Outcome outcome, Snapshot graph) {
    return outcome instanceof Outcome.Returned
        && graph.roots().size() == 1
        && graph.roots().get(0) instanceof Value.Ref ref
        && Resources.identity(graph.nodes().get(ref.node())).isPresent();
  }

  // Two unsaved objects of one type look alike, so nobody can say that the arguments match, unless
  // the recorder numbered them. The answers of a resource depend on what was done to it before, so
  // they are good only in the recorded order.
  private void requireKnown(Interaction crossing, String where) {
    Snapshot result = Compare.state(crossing.outcome());
    var gap =
        new Places(crossing.arguments(), where + "before")
            .firstOpaque(i -> isUnknown(crossing.arguments(), i))
            .or(
                () ->
                    new Places(crossing.outcome(), where + "outcome")
                        .firstOpaque(
                            i ->
                                isUnknown(result, i) || !result.roots().contains(new Value.Ref(i))))
            .or(
                () ->
                    new Places(crossing.after(), where + "after")
                        .firstOpaque(i -> isUnknown(crossing.after(), i)));
    if (gap.isPresent()) throw gaps.touch(gap.get(), "Needed a gap in the recording:");
  }

  private boolean isUnknown(Snapshot graph, int node) {
    return policy != CrossingPolicy.STRICT || Resources.identity(graph.nodes().get(node)).isEmpty();
  }

  // Captured identities and canonical nodes share BFS indices. Never replace caller objects
  // with copies: other live aliases would miss those writes.
  private void applyChanges(
      ReflectiveCapture capture, Snapshot before, Snapshot after, Class<?>[] types, Object[] args)
      throws ReflectiveOperationException {
    if (!before.roots().equals(after.roots()) || before.nodes().size() != after.nodes().size())
      throw new IllegalArgumentException("Crossing changed graph shape");
    for (int i = 0; i < before.nodes().size(); i++) {
      HeapNode old = before.nodes().get(i);
      HeapNode node = after.nodes().get(i);
      if (old.equals(node)) continue;
      Object target = capture.object(i);
      if (node instanceof HeapNode.Array array
          && target.getClass().isArray()
          && target.getClass().getComponentType().isPrimitive()) {
        for (int j = 0; j < array.elements().size(); j++)
          Array.set(target, j, Scalars.decode((Value.Primitive) array.elements().get(j)));
      } else if (node instanceof HeapNode.Instance instance
          && old instanceof HeapNode.Instance previous
          && instance.type().equals(previous.type())) {
        var fields = restore.layout(instance);
        for (int j = 0; j < fields.size(); j++) {
          Value value = instance.fields().get(j).value();
          if (value instanceof Value.Primitive primitive
              && !value.equals(previous.fields().get(j).value())
              && !java.lang.reflect.Modifier.isFinal(fields.get(j).getModifiers()))
            fields.get(j).set(target, Scalars.decode(primitive));
        }
      }
    }
    if (!Canonical.equivalent(after, restore.capture().capture(types, args)))
      throw new IllegalArgumentException("Unsupported crossing mutation");
  }
}
