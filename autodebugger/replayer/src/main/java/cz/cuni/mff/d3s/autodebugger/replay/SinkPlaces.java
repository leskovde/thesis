package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.*;
import java.util.*;

/** Finds the outputs in a state before that a stand-in can replace. The others stay gaps. */
final class SinkPlaces {
  private final Restore restore;
  private final FieldLayouts layouts;
  private final Snapshot graph;
  private final Places places;
  private final BitSet found = new BitSet();

  SinkPlaces(Restore restore, FieldLayouts layouts, Snapshot graph, Places places) {
    this.restore = restore;
    this.layouts = layouts;
    this.graph = graph;
    this.places = places;
  }

  BitSet find(List<Field> statics, Class<?>[] types) throws ReflectiveOperationException {
    Map<String, Integer> named = new HashMap<>();
    BitSet nameless = new BitSet();
    for (int i = 0; i < graph.nodes().size(); i++) {
      if (Sinks.kind(graph.nodes().get(i)) == null) continue;
      found.set(i);
      String path = Sinks.path(places.of(i), graph);
      Integer other = path == null ? Integer.valueOf(i) : named.putIfAbsent(path, i);
      // Fields that shadow each other share a path.
      if (other != null) {
        nameless.set(i);
        nameless.set(other);
      }
    }
    found.andNot(nameless);
    if (found.isEmpty()) return found;
    for (int i = 0; i < types.length; i++) held(types[i], graph.roots().get(i));
    for (int i = 0; i < statics.size(); i++)
      held(statics.get(i).getType(), graph.statics().get(i).value());
    for (HeapNode node : graph.nodes()) check(node);
    madeByInitializers(statics);
    return found;
  }

  private void held(Class<?> place, Value value) {
    if (!(value instanceof Value.Ref ref) || !found.get(ref.node())) return;
    Class<?> kind = Sinks.kind(graph.nodes().get(ref.node()));
    if (kind == null || !place.isAssignableFrom(kind)) found.clear(ref.node());
  }

  private void check(HeapNode node) {
    try {
      if (node instanceof HeapNode.Hashed hashed) {
        // Its hash code is not known, and the container asks for it.
        for (var entry : hashed.entries()) held(void.class, entry.key());
      } else if (node instanceof HeapNode.Array array) {
        Class<?> component = restore.type(array.type()).getComponentType();
        for (Value element : array.elements()) held(component, element);
      } else if (node instanceof HeapNode.Instance instance) {
        List<Field> fields = restore.layout(instance);
        for (int i = 0; i < fields.size(); i++)
          held(fields.get(i).getType(), instance.fields().get(i).value());
      } else if (node instanceof HeapNode.Lambda lambda && !restore.lambdas().isPostponed()) {
        List<Class<?>> taken = restore.lambdas().captured(lambda, restore);
        for (int i = 0; i < lambda.captured().size(); i++)
          held(i < taken.size() ? taken.get(i) : void.class, lambda.captured().get(i));
      }
    } catch (ReflectiveOperationException | RuntimeException impossible) {
      // The holder is a gap itself, or the replay does not come to it, or fails to restore it.
    }
  }

  /** What an initialiser made is used as it is, so no stand-in can take its place. */
  private void madeByInitializers(List<Field> statics) throws ReflectiveOperationException {
    Deque<Value> pending = new ArrayDeque<>();
    for (int i = 0; i < statics.size(); i++)
      if (Modifier.isFinal(statics.get(i).getModifiers()))
        pending.add(graph.statics().get(i).value());
    BitSet seen = new BitSet();
    while (!pending.isEmpty()) {
      if (!(pending.remove() instanceof Value.Ref ref) || seen.get(ref.node())) continue;
      seen.set(ref.node());
      found.clear(ref.node());
      HeapNode node = graph.nodes().get(ref.node());
      if (node instanceof HeapNode.Lambda) pending.addAll(Snapshot.references(node));
      if (!(node instanceof HeapNode.Instance instance)
          || Catalogue.isPlatform(restore.type(node.type()))) continue;
      List<Field> fields = layouts.fields(restore.type(instance.type()));
      for (int i = 0; i < fields.size(); i++)
        if (Modifier.isFinal(fields.get(i).getModifiers()))
          pending.add(instance.fields().get(i).value());
    }
  }
}
