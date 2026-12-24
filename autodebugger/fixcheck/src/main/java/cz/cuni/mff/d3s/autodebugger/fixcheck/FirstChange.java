package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.contrast.Edit;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Change;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.replay.Writes;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Outcomes first, then the state at exit, then what was written. Use the same graph edits as the
 * contrast view.
 */
final class FirstChange {
  private FirstChange() {}

  static Change between(Observation.Observed old, Observation.Observed next, String path) {
    for (var written : Writes.differences(old.writes(), next.writes()))
      if (written.path().equals(path)) return new Change(path, written.before(), written.after());
    if (path.startsWith("after")) return graph("after/", old.after(), next.after());
    if (old.outcome() instanceof Outcome.Returned a && next.outcome() instanceof Outcome.Returned b)
      return graph("outcome/return", a.result(), b.result());
    if (old.outcome() instanceof Outcome.Threw a && next.outcome() instanceof Outcome.Threw b) {
      if (!a.type().equals(b.type())) return new Change("outcome/type", a.type(), b.type());
      return graph("outcome/throw", a.throwable(), b.throwable());
    }
    return new Change("outcome", kind(old.outcome()), kind(next.outcome()));
  }

  private static String kind(Outcome o) {
    return o instanceof Outcome.Threw t ? "threw " + t.type() : "returned";
  }

  private static Change graph(String prefix, Snapshot before, Snapshot after) {
    Difference diff = Difference.between(before, after);
    Edit edit = diff.edits().get(0);
    String suffix = edit.path();
    if (prefix.startsWith("outcome") && suffix.startsWith("receiver"))
      suffix = suffix.substring("receiver".length());
    if (edit instanceof Edit.Text text) return new Change(prefix + suffix, text.from(), text.to());
    var place = diff.place(0);
    return new Change(
        prefix + suffix, show(place.from(), diff.joint()), show(place.to(), diff.joint()));
  }

  private static String show(List<Value> values, Snapshot joint) {
    if (values.isEmpty()) return "<absent>";
    return values.stream().map(v -> show(v, joint)).collect(Collectors.joining(", "));
  }

  private static String show(Value value, Snapshot joint) {
    if (value instanceof Value.Null) return "null";
    if (value instanceof Value.Ref ref) {
      HeapNode node = joint.nodes().get(ref.node());
      if (node instanceof HeapNode.Text text) return text.value();
      if (node instanceof HeapNode.EnumConstant e) return e.type() + "." + e.constant();
      if (node instanceof HeapNode.Opaque unsaved)
        return node.type() + " (" + unsaved.reason() + ")";
      return node.type() + " #" + ref.node();
    }
    Value.Primitive p = (Value.Primitive) value;
    return switch (p.type()) {
      case BOOLEAN -> Boolean.toString(p.bits() != 0);
      case FLOAT -> Float.intBitsToFloat((int) p.bits()) + " (bits " + p.bits() + ")";
      case DOUBLE -> Double.longBitsToDouble(p.bits()) + " (bits " + p.bits() + ")";
      default -> Long.toString(p.bits());
    };
  }
}
