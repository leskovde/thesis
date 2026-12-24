package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** One breadth-first walk per snapshot. Root declarations distinguish primitives from boxes. */
public class ReflectiveCapture {
  private final IdentityHashMap<Object, Integer> ids = new IdentityHashMap<>();
  private final List<Object> objects = new ArrayList<>();
  private final IdentityHashMap<Object, HeapNode> constants = new IdentityHashMap<>();
  private final ConstantNames names = new ConstantNames();
  private final Map<Field, Snapshot.StaticField> held = new LinkedHashMap<>();

  ReflectiveCapture knowing(Class<?> owner) throws IllegalAccessException {
    names.scan(owner);
    return this;
  }

  private final FieldLayouts layouts;
  private final @Nullable Gaps gaps;
  private int unsupported = -1;
  private final List<Integer> unread = new ArrayList<>();
  private final Set<AddedField> added = new TreeSet<>();
  private final Map<Integer, String> unsaved = new HashMap<>();

  ReflectiveCapture() {
    this(new FieldLayouts(), null);
  }

  ReflectiveCapture(FieldLayouts layouts, @Nullable Gaps gaps) {
    this.layouts = layouts;
    this.gaps = gaps;
  }

  /** The first object that is no recorded gap and still cannot be captured, or -1. */
  int unsupported() {
    return unsupported;
  }

  /** The nodes of recorded lambdas that the replay has not read. */
  List<Integer> unreadLambdas() {
    return unread;
  }

  /** The nodes of unsaved objects that nobody numbered, and where they come from. */
  Map<Integer, String> unsaved() {
    return unsaved;
  }

  /** Fields that this version added to captured objects. Their values are left out. */
  Set<AddedField> added() {
    return added;
  }

  Object object(int node) {
    return objects.get(node);
  }

  public static Snapshot snapshot(Class<?>[] types, @Nullable Object[] roots)
      throws IllegalAccessException {
    return new ReflectiveCapture().capture(types, roots);
  }

  Snapshot capture(Class<?>[] types, Object[] roots) throws IllegalAccessException {
    return capture(types, roots, List.of());
  }

  Snapshot capture(Class<?>[] types, Object[] roots, List<Field> statics)
      throws IllegalAccessException {
    if (types.length != roots.length) throw new IllegalArgumentException("Wrong root count");

    List<Value> values = new ArrayList<>();
    for (int i = 0; i < types.length; i++) values.add(value(types[i], roots[i]));
    for (Field f : statics) hold(f, value(f.getType(), f.get(null)));
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < objects.size(); i++) {
      Gaps.Known known = gaps == null ? null : gaps.known(objects.get(i));
      HeapNode node = known == null ? null : again(known);
      if (known != null && node instanceof HeapNode.Opaque && Resources.identity(node).isEmpty())
        unsaved.put(i, Unsaved.place(known.gap(), known.number()));
      if (node == null) {
        node = node(objects.get(i));
        if (unsupported < 0 && node instanceof HeapNode.Opaque) unsupported = i;
      } else if (node instanceof HeapNode.Lambda && gaps != null && gaps.isUnread(objects.get(i)))
        unread.add(i);
      nodes.add(node);
    }
    return new Snapshot(nodes, values, List.copyOf(held.values()));
  }

  public static Outcome returned(Class<?> type, @Nullable Object result)
      throws IllegalAccessException {
    return new ReflectiveCapture().result(type, result);
  }

  Outcome result(Class<?> type, @Nullable Object result) throws IllegalAccessException {
    return new Outcome.Returned(
        type == void.class
            ? new Snapshot(List.of(), List.of())
            : capture(new Class<?>[] {type}, new Object[] {result}));
  }

  public static Outcome threw(Throwable cause) throws IllegalAccessException {
    return new ReflectiveCapture().failure(cause);
  }

  Outcome failure(Throwable cause) throws IllegalAccessException {
    return new Outcome.Threw(
        cause.getClass().getName(),
        capture(new Class<?>[] {Throwable.class}, new Object[] {cause}));
  }

  private Value value(Class<?> type, @Nullable Object object) throws IllegalAccessException {
    if (object == null) return new Value.Null();
    if (type.isPrimitive()) return Scalars.encode(type, object);
    Integer id = ids.get(object);
    if (id == null) {
      if (objects.size() >= 200000) throw new IllegalArgumentException("Snapshot too large");
      id = objects.size();
      ids.put(object, id);
      objects.add(object);
      // Decide on first discovery, before another root can introduce a new name.
      Field field = names.lookup(object);
      if (field != null) {
        if (ConstantNames.identifies(field, object))
          constants.put(
              object,
              new HeapNode.StaticConstant(
                  object.getClass().getName(),
                  field.getDeclaringClass().getName(),
                  field.getName()));
        else if (Catalogue.isPlatform(field.getDeclaringClass()))
          constants.put(
              object,
              new HeapNode.Opaque(object.getClass().getName(), "Mutable constant " + field));
        else hold(field, new Value.Ref(id));
      }
    }
    return new Value.Ref(id);
  }

  private void hold(Field field, Value value) {
    held.putIfAbsent(
        field,
        new Snapshot.StaticField(field.getDeclaringClass().getName(), field.getName(), value));
  }

  static boolean hashed(Class<?> type) {
    return Canonical.immutable(type.getName())
        || type == HashMap.class
        || type == LinkedHashMap.class
        || type == HashSet.class
        || type == LinkedHashSet.class
        || type == java.util.concurrent.ConcurrentHashMap.class;
  }

  /** An unread gap still is what was recorded. Its stand-in has no content to look at. */
  private HeapNode again(Gaps.Known known) throws IllegalAccessException {
    List<Value> held = new ArrayList<>();
    for (Value value : Snapshot.references(known.node()))
      held.add(
          value instanceof Value.Ref ref
              ? value(Object.class, known.objects().get(ref.node()))
              : value);
    return Canonical.holding(known.node(), held);
  }

  /** The lambda without what it captured, or null if nobody knows what it calls. */
  HeapNode.@Nullable Lambda describe(Object object) {
    if (gaps == null) return null;
    HeapNode.Lambda lambda = gaps.lambdas.describe(object);
    if (lambda != null && layouts.fields(object.getClass()).isEmpty()) gaps.notUnread(lambda);
    return lambda;
  }

  private HeapNode node(Object o) throws IllegalAccessException {
    Class<?> type = o.getClass();
    String name = type.getName();
    if (o instanceof String text) return new HeapNode.Text(text);
    if (o instanceof Class<?> literal) return new HeapNode.ClassLiteral(literal.getName());
    if (o instanceof Enum<?> e) {
      if (gaps != null)
        for (Field field : gaps.unknown.added(e.getDeclaringClass()))
          added.add(UnknownFields.name(field));
      return new HeapNode.EnumConstant(e.getDeclaringClass().getName(), e.name());
    }
    HeapNode constant = constants.get(o);
    if (constant != null) return constant;
    HeapNode.Lambda lambda = type.isHidden() ? describe(o) : null;
    if (lambda != null) {
      List<Value> captured = new ArrayList<>();
      for (Field f : layouts.fields(type)) captured.add(value(f.getType(), f.get(o)));
      return Canonical.holding(lambda, captured);
    }
    if (type.isHidden()
        || o instanceof Thread
        || o instanceof ClassLoader
        || o instanceof java.io.FileDescriptor
        || o instanceof java.lang.ref.Reference<?>
        || o instanceof Member
        || o instanceof java.util.concurrent.ForkJoinPool
        || o instanceof java.net.Socket) return new HeapNode.Opaque(name, "Unsupported object");
    if (type.isArray()) {
      List<Value> elements = new ArrayList<>();
      for (int i = 0; i < Array.getLength(o); i++)
        elements.add(value(type.getComponentType(), Array.get(o, i)));
      return new HeapNode.Array(name, elements);
    }
    if (hashed(type)) {
      List<HeapNode.Entry> entries = new ArrayList<>();
      if (o instanceof Map<?, ?> map) {
        for (var e : map.entrySet())
          entries.add(
              new HeapNode.Entry(
                  value(Object.class, e.getKey()), value(Object.class, e.getValue())));
      } else {
        for (Object key : (Set<?>) o)
          entries.add(new HeapNode.Entry(value(Object.class, key), new Value.Null()));
      }
      return new HeapNode.Hashed(name, entries);
    }
    added.addAll(layouts.added(type));
    List<HeapNode.Field> result = new ArrayList<>();
    for (Field f : layouts.fields(type))
      result.add(
          new HeapNode.Field(
              f.getDeclaringClass().getName(), f.getName(), value(f.getType(), f.get(o))));
    return new HeapNode.Instance(name, result);
  }
}
