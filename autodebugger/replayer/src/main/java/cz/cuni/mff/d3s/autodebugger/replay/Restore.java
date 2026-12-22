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
  private @Nullable String doubt;
  private final Memory memory;
  final Resources resources;
  private final FieldLayouts layouts = new FieldLayouts();

  ReflectiveCapture capture() {
    return new ReflectiveCapture(layouts, gaps);
  }

  Restore(ClassLoader loader, Gaps gaps) throws ReflectiveOperationException {
    this.loader = loader;
    this.gaps = gaps;
    memory = new Memory();
    resources = new Resources(this, gaps);
  }

  ClassLoader loader() {
    return loader;
  }

  /** What was missing from the state before. Meaningful once the replay read none of it. */
  Untouched untouched() {
    return untouched;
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
    for (HeapNode node : graph.nodes()) {
      if (node instanceof HeapNode.Opaque) continue;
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
    return roots(graph, new Places(outcome, graph, where), List.of(), new Class<?>[0]);
  }

  /** Restores a state for a property, which gets static fields as values and installs none. */
  Object[] values(Snapshot state, String where) throws ReflectiveOperationException {
    Snapshot graph = CanonicalForm.of(state);
    return roots(graph, new Places(graph, where), List.of(), new Class<?>[0]);
  }

  /** Restores the state before a call. */
  Object[] before(Snapshot snapshot, List<Field> statics, Class<?>[] types)
      throws ReflectiveOperationException {
    Snapshot graph = CanonicalForm.of(snapshot);
    Object[] roots = roots(graph, new Places(graph, "before"), statics, types);
    untouched = missing;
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

  private Object[] roots(Snapshot graph, Places places, List<Field> statics, Class<?>[] types)
      throws ReflectiveOperationException {
    if (statics.size() != graph.statics().size())
      throw new IllegalArgumentException("Unexpected static roots");
    // Complete every class initializer before installing any field, since one can mutate another.
    for (Field f : statics) Class.forName(f.getDeclaringClass().getName(), true, loader);
    List<HeapNode> nodes = graph.nodes();
    GapSpread spread = new GapSpread(nodes, this, layouts);
    Object[] objects = new Object[nodes.size()];
    BitSet bound =
        new FinalReferences(nodes, objects, spread).bind(statics, graph.statics(), loader, layouts);
    int emptySlot = EmptySlot.find(graph);
    if (emptySlot >= 0) {
      objects[emptySlot] = EmptySlot.value();
      bound.set(emptySlot);
    }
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
    // Many objects can lead to one gap, and paths through long lists are long.
    Map<Integer, Gap> named = new HashMap<>();
    Map<Integer, Gap> gapAt = new LinkedHashMap<>();
    for (int i = 0; i < nodes.size(); i++) {
      if (spread.source(i) == i && unknown++ < Untouched.SHOWN) shown.add(places.of(i));
      int source = spread.source(i) >= 0 ? spread.source(i) : spread.component(i);
      Gap gap =
          source < 0 ? null : named.computeIfAbsent(source, k -> new Gap.Unread(places.of(k)));
      if (gap != null) gapAt.put(i, gap);
      if (gap != null && spread.isGap(i)) {
        if (!bound.get(i)) objects[i] = standIns.make(i, gap);
      } else if (!bound.get(i)) objects[i] = allocate(nodes.get(i));
    }
    for (int i = 0; i < nodes.size(); i++) {
      HeapNode node = nodes.get(i);
      if (spread.isGap(i)) continue;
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
    declare(graph, objects, spread, gapAt);
    // Keys must see populated fields. Nested containers usually occur later in BFS order.
    for (int i = nodes.size() - 1; i >= 0; i--) {
      if (spread.isGap(i)) continue;
      List<@Nullable Object> keys = List.of();
      if (nodes.get(i) instanceof HeapNode.Hashed hashed) keys = fill(objects[i], hashed, objects);
      if (!Canonical.keepsOrder(nodes.get(i), objects[i], keys))
        doubt = "Every JVM iterates this collection in an order of its own: " + places.of(i);
    }
    Object[] result = new Object[graph.roots().size()];
    for (int i = 0; i < result.length; i++) result[i] = resolve(graph.roots().get(i), objects);
    return result;
  }

  private StandIns standIns(Snapshot graph, List<Field> statics, Class<?>[] types, GapSpread spread)
      throws ReflectiveOperationException {
    StandIns standIns = new StandIns(this, memory, gaps, graph.nodes());
    for (int i = 0; i < types.length; i++) standIns.heldBy(types[i], graph.roots().get(i));
    for (int i = 0; i < statics.size(); i++)
      standIns.heldBy(statics.get(i).getType(), graph.statics().get(i).value());
    for (int i = 0; i < graph.nodes().size(); i++) {
      HeapNode node = graph.nodes().get(i);
      if (spread.isGap(i)) continue;
      if (node instanceof HeapNode.Array array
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
      Snapshot graph, Object[] objects, GapSpread spread, Map<Integer, Gap> gapAt) {
    if (gapAt.isEmpty()) return;
    List<Object> all = Arrays.asList(objects);
    IdentityHashMap<Object, Gaps.Known> unread = new IdentityHashMap<>();
    IdentityHashMap<Object, Gap> holders = new IdentityHashMap<>();
    BitSet near = spread.near(graph);
    gapAt.forEach(
        (i, gap) -> {
          if (spread.isGap(i)) {
            unread.put(objects[i], new Gaps.Known(graph.nodes().get(i), all, gap));
            resources.held(graph.nodes().get(i), objects[i]);
          } else if (near.get(i)) holders.put(objects[i], gap);
        });
    gaps.add(unread, holders);
  }

  /**
   * Takes the contents from a new container, because this one may already be in use elsewhere.
   *
   * @return the keys in their recorded order
   */
  private List<@Nullable Object> fill(Object target, HeapNode.Hashed hashed, Object[] objects)
      throws ReflectiveOperationException {
    List<@Nullable Object> keys = new ArrayList<>();
    List<@Nullable Object> values = new ArrayList<>();
    for (var entry : hashed.entries()) {
      keys.add(resolve(entry.key(), objects));
      values.add(resolve(entry.value(), objects));
    }
    Object built = Containers.build(target.getClass(), keys, values);
    for (Field field : layouts.fields(target.getClass())) field.set(target, field.get(built));
    return keys;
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
    if (value == null || !value.getClass().getName().equals(node.type()))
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
      for (Object v : owner.getEnumConstants())
        if (((Enum<?>) v).name().equals(e.constant())) return v;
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
