package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

final class Restore {
  private final ClassLoader loader;
  private final Gaps gaps;
  private Untouched missing = Untouched.NONE;
  private Untouched untouched = Untouched.NONE;
  private Untouched missingLambdas = Untouched.NONE;
  private Untouched untouchedLambdas = Untouched.NONE;
  private @Nullable String doubt;
  private final Memory memory;
  final Resources resources;
  final Sinks sinks;
  private final FieldLayouts layouts;

  ReflectiveCapture capture() {
    return new ReflectiveCapture(layouts, gaps);
  }

  Restore(ClassLoader loader, Gaps gaps) throws ReflectiveOperationException {
    this.loader = loader;
    this.gaps = gaps;
    memory = new Memory();
    layouts = new FieldLayouts(gaps.unknown::added);
    resources = new Resources(this, gaps);
    sinks = new Sinks(gaps);
  }

  ClassLoader loader() {
    return loader;
  }

  /** What was missing from the state before. Meaningful once the replay read none of it. */
  Untouched untouched() {
    return untouched;
  }

  Lambdas lambdas() {
    return gaps.lambdas;
  }

  /** Which unsaved objects the replay ended with. */
  Unsaved unsaved(ReflectiveCapture outcome, ReflectiveCapture after) {
    return new Unsaved(outcome.unsaved(), after.unsaved(), doubt());
  }

  /** Which recorded lambdas the replay left alone. */
  UnreadLambdas unread(ReflectiveCapture outcome, ReflectiveCapture after) {
    return new UnreadLambdas(outcome.unreadLambdas(), after.unreadLambdas(), untouchedLambdas);
  }

  /** Why the restored state may behave otherwise than the recorded one, if it may. */
  Optional<String> doubt() {
    return Optional.ofNullable(doubt);
  }

  Class<?> type(String name) throws ClassNotFoundException {
    return switch (name) {
      case "void" -> void.class;
      case "boolean" -> boolean.class;
      case "byte" -> byte.class;
      case "char" -> char.class;
      case "short" -> short.class;
      case "int" -> int.class;
      case "long" -> long.class;
      case "double" -> double.class;
      case "float" -> float.class;
      default -> Class.forName(name, false, loader);
    };
  }

  void validate(Snapshot graph) throws ReflectiveOperationException {
    // What only lambdas lead to does not matter until one is made again.
    BitSet needed = lambdas().isPostponed() ? besideLambdas(graph) : new BitSet();
    if (!lambdas().isPostponed()) needed.set(0, graph.nodes().size());
    for (int i = needed.nextSetBit(0); i >= 0; i = needed.nextSetBit(i + 1)) {
      HeapNode node = graph.nodes().get(i);
      if (node instanceof HeapNode.Opaque || node instanceof HeapNode.Lambda) continue;
      try {
        if (node instanceof HeapNode.Instance instance) layout(instance);
        else if (node instanceof HeapNode.StaticConstant constant) constant(constant);
        else if (node instanceof HeapNode.ClassLiteral literal) type(literal.named());
        else type(node.type());
      } catch (InaccessibleObjectException closed) {
        // Restored as a gap, and compared without looking inside.
      }
    }
  }

  private static BitSet besideLambdas(Snapshot graph) {
    BitSet found = new BitSet();
    Deque<Value> pending = new ArrayDeque<>(graph.roots());
    graph.statics().forEach(field -> pending.add(field.value()));
    while (!pending.isEmpty()) {
      if (!(pending.remove() instanceof Value.Ref ref) || found.get(ref.node())) continue;
      found.set(ref.node());
      HeapNode node = graph.nodes().get(ref.node());
      if (!(node instanceof HeapNode.Lambda)) pending.addAll(Snapshot.references(node));
    }
    return found;
  }

  List<Field> layout(HeapNode.Instance instance) throws ReflectiveOperationException {
    Class<?> owner = type(instance.type());
    if (owner.isHidden()
        || owner.isArray()
        || owner.isEnum()
        || owner == String.class
        || owner == Class.class
        || ReflectiveCapture.hashed(owner))
      throw new IllegalArgumentException("Unsupported instance " + owner);
    return layouts.validate(owner, instance);
  }

  static boolean compatible(Class<?> type, Value value) {
    if (value instanceof Value.Primitive p)
      return type.isPrimitive() && type.getName().equalsIgnoreCase(p.type().name());
    return !type.isPrimitive();
  }

  /** Restores what a crossing answered. */
  Object[] outcome(Outcome outcome, String where) throws ReflectiveOperationException {
    Snapshot graph = CanonicalForm.of(Compare.state(outcome));
    return roots(
        graph, new Places(outcome, graph, where), List.of(), new Class<?>[0], new BitSet());
  }

  /** Restores a state for a property, which gets static fields as values and installs none. */
  Object[] values(Snapshot state, String where) throws ReflectiveOperationException {
    Snapshot graph = CanonicalForm.of(state);
    return roots(graph, new Places(graph, where), List.of(), new Class<?>[0], new BitSet());
  }

  /**
   * Restores the state before a call.
   *
   * @param writes whether the call may write to its outputs. A condition may not
   */
  Object[] before(Snapshot snapshot, List<Field> statics, Class<?>[] types, boolean writes)
      throws ReflectiveOperationException {
    Snapshot graph = CanonicalForm.of(snapshot);
    Places places = new Places(graph, "before");
    BitSet outputs = new BitSet();
    if (writes) outputs = new SinkPlaces(this, layouts, graph, places).find(statics, types);
    Object[] roots = roots(graph, places, statics, types, outputs);
    untouched = missing;
    untouchedLambdas = missingLambdas;
    gaps.statics.recorded(statics);
    return roots;
  }

  List<Field> staticFields(Snapshot snapshot) throws ReflectiveOperationException {
    List<Field> fields = new ArrayList<>();
    Set<Field> seen = new HashSet<>();
    for (var entry : snapshot.statics()) {
      Class<?> owner = type(entry.declaringClass());
      Field field = owner.getDeclaredField(entry.name());
      // Writing a platform field could leak state into the next replay.
      if (owner.getClassLoader() != loader
          || !Modifier.isStatic(field.getModifiers())
          || !compatible(field.getType(), entry.value())
          || !seen.add(field))
        throw new IllegalArgumentException("Unrestorable static field " + field);
      field.setAccessible(true);
      fields.add(field);
    }
    return fields;
  }

  private Object[] roots(
      Snapshot graph, Places places, List<Field> statics, Class<?>[] types, BitSet outputs)
      throws ReflectiveOperationException {
    if (statics.size() != graph.statics().size())
      throw new IllegalArgumentException("Unexpected static roots");
    // Complete every class initializer before installing any field, since one can mutate another.
    for (Field f : statics) Class.forName(f.getDeclaringClass().getName(), true, loader);
    List<HeapNode> nodes = graph.nodes();
    GapSpread spread = new GapSpread(nodes, outputs, this, layouts);
    Object[] objects = new Object[nodes.size()];
    BitSet bound =
        new FinalReferences(nodes, objects, spread, lambdas())
            .bind(statics, graph.statics(), loader, layouts);
    BitSet doubtful = new BitSet();
    BitSet boxes = Boxes.shared(nodes, doubtful);
    boxes.andNot(bound);
    boxes.stream().forEach(i -> objects[i] = Boxes.value(nodes.get(i)));
    bound.or(boxes);
    if (!doubtful.isEmpty())
      doubt =
          "Two boxes of one small number, and Java shares at most one: "
              + places.of(doubtful.nextSetBit(0));
    StandIns standIns = standIns(graph, statics, types, spread);
    List<String> shown = new ArrayList<>();
    int unknown = 0;
    List<String> lambdas = new ArrayList<>();
    int unmade = 0;
    // The program cannot come to the others without reading a gap.
    BitSet near = spread.near(graph);
    BitSet beyond = new BitSet();
    Gap far = new Gap.Unread(places.of(-1));
    // Many objects can lead to one gap, and paths through long lists are long.
    Map<Integer, Gap> named = new HashMap<>();
    Map<Integer, Gap> gapAt = new LinkedHashMap<>();
    for (int i = 0; i < nodes.size(); i++) {
      if (spread.source(i) == i && nodes.get(i) instanceof HeapNode.Lambda) {
        if (near.get(i) && unmade++ < Untouched.SHOWN) lambdas.add(places.of(i));
      } else if ((spread.source(i) == i || spread.isSink(i)) && unknown++ < Untouched.SHOWN)
        shown.add(places.of(i));
      if (!near.get(i)) {
        if (!bound.get(i) && !isShared(i, nodes, objects)) {
          // Only its identity counts, and that nobody changes it.
          objects[i] = new Object();
          beyond.set(i);
          gapAt.put(i, far);
        }
        continue;
      }
      if (spread.isSink(i)) {
        output(graph, i, places, objects);
        continue;
      }
      int source = spread.source(i) >= 0 ? spread.source(i) : spread.component(i);
      Gap gap =
          source < 0 ? null : named.computeIfAbsent(source, k -> new Gap.Unread(places.of(k)));
      if (gap != null) gapAt.put(i, gap);
      if (gap != null && spread.isGap(i)) {
        explain(nodes, spread.source(i), gap);
        if (!bound.get(i)) objects[i] = standIns.make(i, gap);
      } else if (!bound.get(i) && !(nodes.get(i) instanceof HeapNode.Lambda))
        objects[i] = allocate(nodes.get(i));
    }
    for (int i = near.nextSetBit(0); i >= 0; i = near.nextSetBit(i + 1))
      if (nodes.get(i) instanceof HeapNode.Lambda && !spread.isGap(i))
        make(i, nodes, objects, places, new HashSet<>());
    for (int i = 0; i < nodes.size(); i++) {
      HeapNode node = nodes.get(i);
      if (spread.isGap(i) || spread.isSink(i) || beyond.get(i)) continue;
      if (node instanceof HeapNode.Array array) {
        for (int j = 0; j < array.elements().size(); j++)
          Array.set(objects[i], j, resolve(array.elements().get(j), objects));
      } else if (node instanceof HeapNode.Instance instance) {
        List<Field> fields = layout(instance);
        // Never patch interned platform objects or overwrite a folded final field.
        // The before-state check verifies the fields we leave alone.
        if (bound.get(i) && objects[i].getClass().getClassLoader() != loader) continue;
        for (int j = 0; j < fields.size(); j++) {
          Field field = fields.get(j);
          if (!bound.get(i) || !Modifier.isFinal(field.getModifiers()))
            memory.set(objects[i], field, resolve(instance.fields().get(j).value(), objects));
        }
      }
    }
    for (int i = 0; i < statics.size(); i++)
      if (!Modifier.isFinal(statics.get(i).getModifiers()))
        statics.get(i).set(null, resolve(graph.statics().get(i).value(), objects));
    missing = new Untouched(unknown, shown);
    missingLambdas = new Untouched(unmade, lambdas);
    declare(nodes, objects, spread, gapAt, near, beyond);
    for (int i = near.nextSetBit(0); i >= 0; i = near.nextSetBit(i + 1))
      if (!spread.isGap(i)) {
        boolean constant = nodes.get(i) instanceof HeapNode.EnumConstant;
        if (constant || nodes.get(i) instanceof HeapNode.Instance)
          gaps.unknown.mark(objects[i], new Gap.Unread(places.of(i)), constant || bound.get(i));
      }
    var hashes = new UnknownHashes(nodes, objects, spread, gaps, places, layouts);
    // Keys must see populated fields. Nested containers usually occur later in BFS order.
    for (int i = nodes.size() - 1; i >= 0; i--) {
      if (spread.isGap(i) || spread.isSink(i) || !near.get(i)) continue;
      List<@Nullable Object> keys = List.of();
      if (nodes.get(i) instanceof HeapNode.Hashed hashed) {
        keys = resolve(hashed, objects, true);
        List<@Nullable Object> values = resolve(hashed, objects, false);
        if (hashes.needed(i, keys, values)) continue;
        fill(objects[i], Containers.build(objects[i].getClass(), keys, values));
      }
      if (!Canonical.keepsOrder(nodes.get(i), objects[i], keys))
        doubt = "Every JVM iterates this collection in an order of its own: " + places.of(i);
    }
    hashes.close(near);
    Object[] result = new Object[graph.roots().size()];
    for (int i = 0; i < result.length; i++) result[i] = resolve(graph.roots().get(i), objects);
    return result;
  }

  private void output(Snapshot graph, int id, Places places, Object[] objects)
      throws ReflectiveOperationException {
    HeapNode node = graph.nodes().get(id);
    Gap gap = new Gap.Unread(places.of(id));
    String path = Objects.requireNonNull(Sinks.path(places.of(id), graph));
    objects[id] = sinks.make(node, path, gap);
    gaps.add(
        objects[id],
        new Resources.Resource(
            type(node.type()), new Gaps.Known(node, Arrays.asList(objects), gap, id)));
    resources.held(node, objects[id]);
  }

  /** What a program can also get elsewhere, so that a copy would not be the same object. */
  private boolean isShared(int id, List<HeapNode> nodes, Object[] objects) {
    HeapNode node = nodes.get(id);
    if (!(node instanceof HeapNode.StaticConstant)
        && !(node instanceof HeapNode.EnumConstant)
        && !(node instanceof HeapNode.ClassLiteral)
        && !(node instanceof HeapNode.Text)) return false;
    try {
      objects[id] = allocate(node);
      return true;
    } catch (ReflectiveOperationException | RuntimeException missing) {
      // Then this version has none.
      return false;
    }
  }

  private void explain(List<HeapNode> nodes, int source, Gap gap) {
    if (!(nodes.get(source) instanceof HeapNode.Lambda lambda)) return;
    if (lambdas().isPostponed()) gaps.postpone(gap);
    else lambdas().refusal(lambda).ifPresent(reason -> gaps.explain(gap, reason));
  }

  /** Makes a lambda once the ones that it captured are made. Other objects need no contents yet. */
  private void make(
      int id, List<HeapNode> nodes, Object[] objects, Places places, Set<Integer> open)
      throws ReflectiveOperationException {
    HeapNode.Lambda lambda = (HeapNode.Lambda) nodes.get(id);
    // Already made, or the initialiser of a class made it.
    if (objects[id] == null) {
      if (!open.add(id)) throw new IllegalArgumentException("Lambdas that capture each other");
      List<@Nullable Object> captured = new ArrayList<>();
      for (Value value : lambda.captured()) {
        if (value instanceof Value.Ref ref && objects[ref.node()] == null)
          make(ref.node(), nodes, objects, places, open);
        captured.add(resolve(value, objects));
      }
      int alike = lambda.captured().isEmpty() ? Collections.frequency(nodes, lambda) : 1;
      Gap place = new Gap.Unread(places.of(id));
      objects[id] = lambdas().make(lambda, captured, alike, this, gaps, place);
    }
    lambdas()
        .restored(
            objects[id],
            new Gaps.Known(lambda, Arrays.asList(objects), new Gap.Unread(places.of(id)), id));
  }

  private StandIns standIns(Snapshot graph, List<Field> statics, Class<?>[] types, GapSpread spread)
      throws ReflectiveOperationException {
    StandIns standIns = new StandIns(this, memory, gaps, graph.nodes());
    for (int i = 0; i < types.length; i++) standIns.heldBy(types[i], graph.roots().get(i));
    for (int i = 0; i < statics.size(); i++)
      standIns.heldBy(statics.get(i).getType(), graph.statics().get(i).value());
    BitSet near = spread.near(graph);
    for (int i = near.nextSetBit(0); i >= 0; i = near.nextSetBit(i + 1)) {
      HeapNode node = graph.nodes().get(i);
      if (spread.isGap(i)) continue;
      if (node instanceof HeapNode.Lambda lambda) {
        List<Class<?>> taken = lambdas().captured(lambda, this);
        for (int j = 0; j < taken.size(); j++)
          standIns.heldBy(taken.get(j), lambda.captured().get(j));
      } else if (node instanceof HeapNode.Array array
          && !type(array.type()).getComponentType().isPrimitive())
        for (Value element : array.elements())
          standIns.heldBy(type(array.type()).getComponentType(), element);
      else if (node instanceof HeapNode.Instance instance) {
        List<Field> fields = layout(instance);
        for (int j = 0; j < fields.size(); j++)
          standIns.heldBy(fields.get(j).getType(), instance.fields().get(j).value());
      }
    }
    return standIns;
  }

  /** From here on, reading a gap ends the replay. Application code runs right after this. */
  private void declare(
      List<HeapNode> nodes,
      Object[] objects,
      GapSpread spread,
      Map<Integer, Gap> gapAt,
      BitSet near,
      BitSet beyond) {
    if (gapAt.isEmpty()) return;
    List<Object> all = Arrays.asList(objects);
    IdentityHashMap<Object, Gaps.Known> unread = new IdentityHashMap<>();
    IdentityHashMap<Object, Gap> holders = new IdentityHashMap<>();
    gapAt.forEach(
        (i, gap) -> {
          if (spread.isGap(i) || beyond.get(i)) {
            unread.put(objects[i], new Gaps.Known(nodes.get(i), all, gap, i));
            resources.held(nodes.get(i), objects[i]);
          } else if (near.get(i)) holders.put(objects[i], gap);
        });
    gaps.add(unread, holders);
  }

  /** Takes the contents from a new container, because this one may already be in use elsewhere. */
  private void fill(Object target, Object built) throws IllegalAccessException {
    for (Field field : layouts.fields(target.getClass())) field.set(target, field.get(built));
  }

  /** The keys or the values, in their recorded order. */
  private static List<@Nullable Object> resolve(
      HeapNode.Hashed hashed, Object[] objects, boolean isKeys) {
    List<@Nullable Object> all = new ArrayList<>();
    for (var entry : hashed.entries())
      all.add(resolve(isKeys ? entry.key() : entry.value(), objects));
    return all;
  }

  private static @Nullable Object resolve(Value value, Object[] objects) {
    if (value instanceof Value.Ref ref) return objects[ref.node()];
    if (value instanceof Value.Primitive primitive) return Scalars.decode(primitive);
    return null;
  }

  private Object constant(HeapNode.StaticConstant node) throws ReflectiveOperationException {
    Field field = type(node.declaringClass()).getDeclaredField(node.field());
    if (!Modifier.isStatic(field.getModifiers()) || !Modifier.isFinal(field.getModifiers()))
      throw new IllegalArgumentException("Changed constant " + field);
    field.setAccessible(true);
    Object value = field.get(null);
    if (value == null || !Canonical.type(value.getClass().getName()).equals(Canonical.type(node)))
      throw new IllegalArgumentException("Changed constant type " + field);
    if (!ConstantNames.identifies(field, value))
      throw new IllegalArgumentException("Missing mutable constant state " + field);
    return value;
  }

  private Object allocate(HeapNode node) throws ReflectiveOperationException {
    if (node instanceof HeapNode.StaticConstant c) return constant(c);
    if (node instanceof HeapNode.ClassLiteral c) return type(c.named());
    if (node instanceof HeapNode.Text t) return t.value();
    Class<?> owner = type(node.type());
    if (node instanceof HeapNode.EnumConstant e) {
      // getEnumConstants calls the instrumented values(), reading the synthetic $VALUES array.
      Field field = owner.getDeclaredField(e.constant());
      if (field.isEnumConstant()) {
        field.setAccessible(true);
        return field.get(null);
      }
    } else if (node instanceof HeapNode.Array a)
      return Array.newInstance(owner.getComponentType(), a.elements().size());
    else if (node instanceof HeapNode.Hashed) return memory.allocate(owner);
    else if (node instanceof HeapNode.Instance instance) {
      layout(instance);
      return memory.allocate(owner);
    }
    throw new IllegalArgumentException("Cannot restore " + owner);
  }
}
