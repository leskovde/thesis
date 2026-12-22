package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.stream.Collectors;

/** A value inside a snapshot, with shortcuts for reading it in tests. */
record View(Snapshot snapshot, Value value) {
  static View root(Snapshot snapshot, int index) {
    return new View(snapshot, snapshot.roots().get(index));
  }

  static View ofStatic(Snapshot snapshot, String owner, String name) {
    return snapshot.statics().stream()
        .filter(f -> f.declaringClass().equals(owner) && f.name().equals(name))
        .map(f -> new View(snapshot, f.value()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no static " + name + " in " + snapshot.statics()));
  }

  HeapNode node() {
    return snapshot.nodes().get(((Value.Ref) value).node());
  }

  View field(String name) {
    return ((HeapNode.Instance) node())
        .fields().stream()
            .filter(f -> f.name().equals(name))
            .map(f -> new View(snapshot, f.value()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no field " + name + " in " + node()));
  }

  View field(String owner, String name) {
    return ((HeapNode.Instance) node())
        .fields().stream()
            .filter(f -> f.name().equals(name) && f.declaringClass().equals(owner))
            .map(f -> new View(snapshot, f.value()))
            .findFirst()
            .orElseThrow();
  }

  View at(int index) {
    return new View(snapshot, ((HeapNode.Array) node()).elements().get(index));
  }

  boolean isNull() {
    return value instanceof Value.Null;
  }

  long bits() {
    return ((Value.Primitive) value).bits();
  }

  /** Strings as they are, primitives by their bits, arrays in brackets, containers as pairs. */
  String text() {
    if (value instanceof Value.Null) {
      return "null";
    }
    if (value instanceof Value.Primitive p) {
      return "" + p.bits();
    }
    if (node() instanceof HeapNode.Text text) {
      return text.value();
    }
    if (node() instanceof HeapNode.EnumConstant constant) {
      return constant.constant();
    }
    if (node() instanceof HeapNode.Array array) {
      return array.elements().stream()
          .map(e -> new View(snapshot, e).text())
          .collect(Collectors.joining(", ", "[", "]"));
    }
    if (node() instanceof HeapNode.Hashed hashed) {
      return hashed.entries().stream()
          .map(e -> new View(snapshot, e.key()).text() + "=" + new View(snapshot, e.value()).text())
          .collect(Collectors.joining(","));
    }
    if (node() instanceof HeapNode.Instance instance && instance.fields().size() == 1) {
      return new View(snapshot, instance.fields().get(0).value()).text();
    }
    return node().toString();
  }
}
