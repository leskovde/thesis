package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** One breadth-first walk per snapshot. Root declarations distinguish primitives from boxes. */
public final class ReflectiveCapture {
  private final IdentityHashMap<Object, Integer> ids = new IdentityHashMap<>();
  private final List<Object> objects = new ArrayList<>();
  private final IdentityHashMap<Object, HeapNode.StaticConstant> constants =
      new IdentityHashMap<>();
  private final Set<Class<?>> scanned = new HashSet<>();

  ReflectiveCapture() {}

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
    List<Snapshot.StaticField> held = new ArrayList<>();
    for (Field f : statics)
      held.add(
          new Snapshot.StaticField(
              f.getDeclaringClass().getName(), f.getName(), value(f.getType(), f.get(null))));
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < objects.size(); i++) nodes.add(node(objects.get(i)));
    return new Snapshot(nodes, values, held);
  }

  public static Outcome returned(Class<?> type, @Nullable Object result)
      throws IllegalAccessException {
    return new Outcome.Returned(
        type == void.class
            ? new Snapshot(List.of(), List.of())
            : snapshot(new Class<?>[] {type}, new Object[] {result}));
  }

  public static Outcome threw(Throwable cause) throws IllegalAccessException {
    return new Outcome.Threw(
        cause.getClass().getName(),
        snapshot(new Class<?>[] {Throwable.class}, new Object[] {cause}));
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
      scan(object.getClass());
    }
    return new Value.Ref(id);
  }

  // Only inspect classes of existing instances, to avoid initialising unrelated classes.
  private void scan(Class<?> type) throws IllegalAccessException {
    for (Class<?> c = type; c != null && scanned.add(c); c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        int m = f.getModifiers();
        if (!Modifier.isStatic(m)
            || !Modifier.isFinal(m)
            || f.getType().isPrimitive()
            || !f.trySetAccessible()) continue;
        Object v = f.get(null);
        if (v != null
            && !(v instanceof String
                || v instanceof Number
                || v instanceof Boolean
                || v instanceof Character
                || v instanceof Class<?>
                || v instanceof Enum<?>))
          constants.putIfAbsent(
              v, new HeapNode.StaticConstant(v.getClass().getName(), c.getName(), f.getName()));
      }
    }
  }

  static List<Field> fields(Class<?> type) {
    List<Field> fields = new ArrayList<>();
    for (Class<?> c = type; c != null; c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        if (Modifier.isStatic(f.getModifiers())) continue;
        if (c == Throwable.class
            && Set.of("stackTrace", "backtrace", "depth").contains(f.getName())) continue;
        f.setAccessible(true);
        fields.add(f);
      }
    }
    fields.sort(
        Comparator.comparing((Field f) -> f.getDeclaringClass().getName())
            .thenComparing(Field::getName));
    return fields;
  }

  static boolean hashed(Class<?> type) {
    return type == HashMap.class
        || type == LinkedHashMap.class
        || type == HashSet.class
        || type == LinkedHashSet.class
        || type == java.util.concurrent.ConcurrentHashMap.class;
  }

  private HeapNode node(Object o) throws IllegalAccessException {
    Class<?> type = o.getClass();
    String name = type.getName();
    if (o instanceof String text) return new HeapNode.Text(text);
    if (o instanceof Class<?> literal) return new HeapNode.ClassLiteral(literal.getName());
    if (o instanceof Enum<?> e)
      return new HeapNode.EnumConstant(e.getDeclaringClass().getName(), e.name());
    HeapNode.StaticConstant constant = constants.get(o);
    if (constant != null) return constant;
    if (type.isHidden()
        || o instanceof Thread
        || o instanceof ClassLoader
        || o instanceof java.io.FileDescriptor
        || o instanceof java.lang.ref.Reference<?>
        || o instanceof Member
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
    List<HeapNode.Field> result = new ArrayList<>();
    for (Field f : fields(type))
      result.add(
          new HeapNode.Field(
              f.getDeclaringClass().getName(), f.getName(), value(f.getType(), f.get(o))));
    return new HeapNode.Instance(name, result);
  }
}
