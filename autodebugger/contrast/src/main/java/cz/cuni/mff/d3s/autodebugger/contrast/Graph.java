package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;

final class Graph {
  static final int STATICS = -2;
  static final int ROOTS = -1;

  private Graph() {}

  static String path(Snapshot.StaticField field) {
    return "static[" + field.declaringClass() + "::" + field.name() + "]";
  }

  static Snapshot.StaticField withValue(Snapshot.StaticField field, Value value) {
    return new Snapshot.StaticField(field.declaringClass(), field.name(), value);
  }

  // Sorted by the trace model. A missing field is distinct from a recorded null.
  static int compareFields(Snapshot a, int i, Snapshot b, int j) {
    if (i == a.statics().size()) return 1;
    if (j == b.statics().size()) return -1;
    Snapshot.StaticField x = a.statics().get(i);
    Snapshot.StaticField y = b.statics().get(j);
    int order = x.declaringClass().compareTo(y.declaringClass());
    return order != 0 ? order : x.name().compareTo(y.name());
  }

  static String root(int index) {
    return index == 0 ? "receiver" : "arg[" + (index - 1) + "]";
  }

  static String suffix(HeapNode node, int slot) {
    if (node instanceof HeapNode.Instance instance) {
      HeapNode.Field field = instance.fields().get(slot);
      return "."
          + (field.declaringClass().equals(instance.type()) ? "" : field.declaringClass() + "::")
          + field.name();
    }
    if (node instanceof HeapNode.Lambda) return ".arg$" + (slot + 1);
    if (node instanceof HeapNode.Hashed) {
      return "[" + (slot / 2) + "]" + (slot % 2 == 0 ? ".key" : ".value");
    }
    return "[" + slot + "]";
  }

  static List<Value> slots(Snapshot graph, int owner) {
    if (owner == STATICS) return graph.statics().stream().map(Snapshot.StaticField::value).toList();
    return owner == ROOTS ? graph.roots() : Snapshot.references(graph.nodes().get(owner));
  }

  static HeapNode rebuild(HeapNode node, List<Value> slots) {
    if (node instanceof HeapNode.Array array) return new HeapNode.Array(array.type(), slots);
    if (node instanceof HeapNode.Instance object) {
      List<HeapNode.Field> fields = new ArrayList<>();
      for (int i = 0; i < slots.size(); i++) {
        HeapNode.Field field = object.fields().get(i);
        fields.add(new HeapNode.Field(field.declaringClass(), field.name(), slots.get(i)));
      }
      return new HeapNode.Instance(object.type(), fields);
    }
    if (node instanceof HeapNode.Hashed map) {
      List<HeapNode.Entry> entries = new ArrayList<>();
      for (int i = 0; i < slots.size(); i += 2)
        entries.add(new HeapNode.Entry(slots.get(i), slots.get(i + 1)));
      return new HeapNode.Hashed(map.type(), entries);
    }
    if (node instanceof HeapNode.Lambda lambda)
      return new HeapNode.Lambda(
          lambda.createdIn(), lambda.interfaces(), lambda.implementation(), slots);
    return node;
  }

  static boolean compatible(HeapNode a, HeapNode b) {
    if (!a.type().equals(b.type()) || !a.getClass().equals(b.getClass())) return false;
    if (a instanceof HeapNode.Instance left && b instanceof HeapNode.Instance right) {
      if (left.fields().size() != right.fields().size()) return false;
      for (int i = 0; i < left.fields().size(); i++) {
        HeapNode.Field x = left.fields().get(i);
        HeapNode.Field y = right.fields().get(i);
        if (!x.name().equals(y.name()) || !x.declaringClass().equals(y.declaringClass()))
          return false;
      }
      return true;
    }
    if (a instanceof HeapNode.Lambda left && b instanceof HeapNode.Lambda right)
      return left.interfaces().equals(right.interfaces())
          && left.implementation().equals(right.implementation())
          && left.captured().size() == right.captured().size();
    return a instanceof HeapNode.Array
        || a instanceof HeapNode.Hashed
        || a instanceof HeapNode.Text
        || a.equals(b);
  }
}
