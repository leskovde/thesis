package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.Optional;

/**
 * An edit in a Difference. Paths name source slots (donor positions for inserts). References use
 * the plan's joint numbering: canonical source nodes, then imported nodes.
 */
public sealed interface Edit {
  String path();

  record Primitive(String path, Value.Primitive from, Value.Primitive to) implements Edit {}

  record Text(String path, String from, String to) implements Edit {}

  /** A change in the set of fields recorded. */
  record StaticField(
      String path, String declaringClass, String name, Optional<Value> from, Optional<Value> to)
      implements Edit {}

  enum Action {
    CLEAR,
    SET,
    RETARGET,
    REPLACE_SUBGRAPH
  }

  record Reference(String path, Action action, Value from, Value to) implements Edit {}

  /** Absent from means insertion, absent to means removal. Also used for root list resizing. */
  record Element(String path, Optional<Value> from, Optional<Value> to) implements Edit {}

  record Entry(String path, Optional<HeapNode.Entry> from, Optional<HeapNode.Entry> to)
      implements Edit {}
}
