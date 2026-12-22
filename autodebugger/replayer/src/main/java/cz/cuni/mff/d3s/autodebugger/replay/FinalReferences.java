package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Bind recorded identities to the values installed by class initialization, without rebinding
 * finals.
 */
final class FinalReferences {
  private final List<HeapNode> nodes;
  private final Object[] objects;
  private final GapSpread spread;
  private final Lambdas lambdas;
  private final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
  private final Queue<Integer> pending = new ArrayDeque<>();
  private final BitSet bound = new BitSet();

  FinalReferences(List<HeapNode> nodes, Object[] objects, GapSpread spread, Lambdas lambdas) {
    this.lambdas = lambdas;
    this.nodes = nodes;
    this.spread = spread;
    this.objects = objects;
  }

  BitSet bind(
      List<Field> statics,
      List<Snapshot.StaticField> recorded,
      ClassLoader loader,
      FieldLayouts layouts)
      throws IllegalAccessException {
    for (int i = 0; i < statics.size(); i++) {
      Field field = statics.get(i);
      // A wrong primitive shows when the rebuilt state is compared.
      if (Modifier.isFinal(field.getModifiers()) && !field.getType().isPrimitive())
        bind(field, null, recorded.get(i).value());
    }
    // A singleton's final members may themselves be mutable and shared, including cycles.
    while (!pending.isEmpty()) {
      int id = pending.remove();
      Object object = objects[id];
      if (spread.isGap(id)
          || object.getClass().getClassLoader() != loader
          || !(nodes.get(id) instanceof HeapNode.Instance
              || nodes.get(id) instanceof HeapNode.Lambda)) continue;
      List<Value> values = Snapshot.references(nodes.get(id));
      List<Field> fields = layouts.fields(object.getClass());
      for (int i = 0; i < fields.size(); i++) {
        Field field = fields.get(i);
        if (Modifier.isFinal(field.getModifiers()) && !field.getType().isPrimitive())
          bind(field, object, values.get(i));
      }
    }
    return bound;
  }

  private void bind(Field field, @Nullable Object receiver, Value value)
      throws IllegalAccessException {
    Object actual = field.get(receiver);
    if (actual == null && value instanceof Value.Null) return;
    if (actual == null || !(value instanceof Value.Ref ref))
      throw new IllegalArgumentException("Changed final reference " + field);
    int id = ref.node();
    HeapNode node = nodes.get(id);
    // Whatever the initialiser made can stand for a gap: only its identity will be used.
    if (!spread.isGap(id) && !fits(actual, node))
      throw new IllegalArgumentException("Changed final object " + field);
    if (bound.get(id) && objects[id] == actual) return;
    if (bound.get(id) || !seen.add(actual))
      throw new IllegalArgumentException("Changed final alias " + field);
    objects[id] = actual;
    bound.set(id);
    pending.add(id);
  }

  private boolean fits(Object actual, HeapNode node) {
    if (node instanceof HeapNode.Lambda lambda) {
      HeapNode.Lambda found = lambdas.describe(actual);
      return found != null
          && Canonical.holding(found, lambda.captured()).equals(lambda)
          && actual.getClass().getDeclaredFields().length == lambda.captured().size();
    }
    return actual.getClass().getName().equals(node.type())
        && (!(node instanceof HeapNode.Array array)
            || array.elements().size() == Array.getLength(actual));
  }
}
