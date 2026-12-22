package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

final class Restore {
  private final ClassLoader loader;
  private final Memory memory;

  Restore(ClassLoader loader) throws ReflectiveOperationException {
    this.loader = loader;
    memory = new Memory();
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
      if (node instanceof HeapNode.Opaque opaque)
        throw new IllegalArgumentException("Opaque " + opaque);
      if (node instanceof HeapNode.Instance instance) layout(instance);
      else if (node instanceof HeapNode.StaticConstant constant) constant(constant);
      else if (node instanceof HeapNode.ClassLiteral literal) type(literal.named());
      else type(node.type());
    }
  }

  private List<Field> layout(HeapNode.Instance instance) throws ReflectiveOperationException {
    Class<?> owner = type(instance.type());
    if (owner.isHidden()
        || owner.isArray()
        || owner.isEnum()
        || owner == String.class
        || owner == Class.class
        || ReflectiveCapture.hashed(owner))
      throw new IllegalArgumentException("Unsupported instance " + owner);
    List<Field> fields = ReflectiveCapture.fields(owner);
    if (fields.size() != instance.fields().size())
      throw new IllegalArgumentException("Changed field count in " + owner);
    for (int i = 0; i < fields.size(); i++) {
      Field f = fields.get(i);
      HeapNode.Field expected = instance.fields().get(i);
      if (!f.getDeclaringClass().getName().equals(expected.declaringClass())
          || !f.getName().equals(expected.name())
          || !compatible(f.getType(), expected.value()))
        throw new IllegalArgumentException("Changed field layout at " + f);
    }
    return fields;
  }

  static boolean compatible(Class<?> type, Value value) {
    if (value instanceof Value.Primitive p)
      return type.isPrimitive() && type.getName().equalsIgnoreCase(p.type().name());
    return !type.isPrimitive();
  }

  Object[] roots(Snapshot snapshot) throws ReflectiveOperationException {
    return roots(snapshot, List.of());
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
          || Modifier.isFinal(field.getModifiers())
          || !compatible(field.getType(), entry.value())
          || !seen.add(field))
        throw new IllegalArgumentException("Unrestorable static field " + field);
      field.setAccessible(true);
      fields.add(field);
    }
    return fields;
  }

  Object[] roots(Snapshot snapshot, List<Field> statics) throws ReflectiveOperationException {
    if (statics.size() != snapshot.statics().size())
      throw new IllegalArgumentException("Unexpected static roots");
    // Complete every class initializer before installing any field, since one can mutate another.
    for (Field f : statics) Class.forName(f.getDeclaringClass().getName(), true, loader);
    Snapshot graph = CanonicalForm.of(snapshot);
    List<HeapNode> nodes = graph.nodes();
    Object[] objects = new Object[nodes.size()];
    for (int i = 0; i < nodes.size(); i++) objects[i] = allocate(nodes.get(i));
    for (int i = 0; i < nodes.size(); i++) {
      HeapNode node = nodes.get(i);
      if (node instanceof HeapNode.Array array) {
        for (int j = 0; j < array.elements().size(); j++)
          Array.set(objects[i], j, resolve(array.elements().get(j), objects));
      } else if (node instanceof HeapNode.Instance instance) {
        List<Field> fields = layout(instance);
        for (int j = 0; j < fields.size(); j++)
          memory.set(objects[i], fields.get(j), resolve(instance.fields().get(j).value(), objects));
      }
    }
    for (int i = 0; i < statics.size(); i++)
      statics.get(i).set(null, resolve(graph.statics().get(i).value(), objects));
    // Keys must see populated fields. Nested containers usually occur later in BFS order.
    for (int i = nodes.size() - 1; i >= 0; i--) {
      if (nodes.get(i) instanceof HeapNode.Hashed hashed) insert(objects[i], hashed, objects);
    }
    Object[] result = new Object[graph.roots().size()];
    for (int i = 0; i < result.length; i++) result[i] = resolve(graph.roots().get(i), objects);
    return result;
  }

  // Only fresh empty JDK containers allocated below reach here. No typed views escape.
  @SuppressWarnings("unchecked")
  private static void insert(Object target, HeapNode.Hashed hashed, Object[] objects) {
    for (var e : hashed.entries()) {
      Object key = resolve(e.key(), objects);
      if (target instanceof Map<?, ?>)
        ((Map<Object, Object>) target).put(key, resolve(e.value(), objects));
      else ((Set<Object>) target).add(key);
    }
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
    else if (node instanceof HeapNode.Hashed && ReflectiveCapture.hashed(owner))
      return owner.getConstructor().newInstance();
    else if (node instanceof HeapNode.Instance instance) {
      layout(instance);
      return memory.allocate(owner);
    }
    throw new IllegalArgumentException("Cannot restore " + owner);
  }
}
