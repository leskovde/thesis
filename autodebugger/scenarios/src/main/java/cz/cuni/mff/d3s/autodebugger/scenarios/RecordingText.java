package cz.cuni.mff.d3s.autodebugger.scenarios;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Renders a recording in the canonical text of the ground truth, so that the two can be compared
 * exactly. It covers the value shapes the chosen methods use; snapshots must be acyclic.
 */
public final class RecordingText {
  private RecordingText() {}

  public static GroundTruthCall of(CallRecord call, long sequence) {
    return new GroundTruthCall(
        sequence,
        call.threadName(),
        call.threadId(),
        call.method(),
        arguments(call.before()),
        arguments(call.after()),
        outcome(call));
  }

  /** The roots after the receiver. */
  private static String arguments(Snapshot snapshot) {
    return snapshot.roots().stream()
        .skip(1)
        .map(value -> value(snapshot, value))
        .collect(Collectors.joining(",", "[", "]"));
  }

  private static String outcome(CallRecord call) {
    if (call.outcome() instanceof Outcome.Returned returned) {
      Snapshot result = returned.result();
      return result.roots().isEmpty()
          ? "returned"
          : "returned " + value(result, result.roots().get(0));
    }
    if (call.outcome() instanceof Outcome.Threw threw) {
      return thrown(threw.throwable());
    }
    return "unfinished";
  }

  private static String thrown(Snapshot snapshot) {
    StringBuilder text = new StringBuilder("threw ");
    Value next = snapshot.roots().get(0);
    Value previous = null;
    while (next instanceof Value.Ref ref && !next.equals(previous)) {
      if (!(snapshot.nodes().get(ref.node()) instanceof HeapNode.Instance throwable)) {
        throw new IllegalArgumentException("not a throwable: " + snapshot.nodes().get(ref.node()));
      }
      if (previous != null) {
        text.append(" caused by ");
      }
      // the same rule as the ground truth's: a library's message need not be in the field
      boolean known =
          throwable.type().startsWith("java.") || throwable.type().startsWith("org.example.");
      text.append(throwable.type())
          .append('(')
          .append(known ? value(snapshot, field(throwable, "detailMessage")) : "_")
          .append(')');
      previous = next;
      // a throwable without a cause refers to itself
      next = field(throwable, "cause");
    }
    return text.toString();
  }

  private static String value(Snapshot snapshot, Value value) {
    if (value instanceof Value.Primitive primitive) {
      return primitive(primitive);
    }
    if (!(value instanceof Value.Ref ref)) {
      return "null";
    }
    HeapNode node = snapshot.nodes().get(ref.node());
    if (node instanceof HeapNode.Text text) {
      return quote(text.value());
    }
    if (node instanceof HeapNode.EnumConstant constant) {
      return constant.type() + "." + constant.constant();
    }
    if (node instanceof HeapNode.Array array) {
      return sequence(snapshot, array.elements());
    }
    if (node instanceof HeapNode.Hashed hashed) {
      return hashed.entries().stream()
          .map(entry -> value(snapshot, entry.key()) + "=" + value(snapshot, entry.value()))
          .collect(Collectors.joining(",", "{", "}"));
    }
    if (node instanceof HeapNode.Instance instance) {
      return instance(snapshot, instance);
    }
    throw new IllegalArgumentException("no ground-truth text for " + node);
  }

  private static String instance(Snapshot snapshot, HeapNode.Instance instance) {
    if (instance.type().equals("java.util.ArrayList")) {
      Value.Primitive size = (Value.Primitive) field(instance, "size");
      Value.Ref elements = (Value.Ref) field(instance, "elementData");
      HeapNode.Array array = (HeapNode.Array) snapshot.nodes().get(elements.node());
      return sequence(snapshot, array.elements().subList(0, (int) size.bits()));
    }
    if (instance.type().startsWith("java.lang.") && instance.fields().size() == 1) {
      HeapNode.Field only = instance.fields().get(0);
      if (only.name().equals("value") && only.value() instanceof Value.Primitive boxed) {
        return primitive(boxed);
      }
    }
    return instance.fields().stream()
        .sorted(Comparator.comparing(HeapNode.Field::name))
        .map(field -> field.name() + "=" + value(snapshot, field.value()))
        .collect(Collectors.joining(",", instance.type() + "{", "}"));
  }

  private static String sequence(Snapshot snapshot, List<Value> elements) {
    return elements.stream()
        .map(element -> value(snapshot, element))
        .collect(Collectors.joining(",", "[", "]"));
  }

  private static Value field(HeapNode.Instance instance, String name) {
    @Nullable Value found =
        instance.fields().stream()
            .filter(field -> field.name().equals(name))
            .map(HeapNode.Field::value)
            .findFirst()
            .orElse(null);
    if (found == null) {
      throw new IllegalArgumentException(instance.type() + " has no field " + name);
    }
    return found;
  }

  private static String primitive(Value.Primitive value) {
    long bits = value.bits();
    return switch (value.type()) {
      case BOOLEAN -> Boolean.toString(bits != 0);
      case BYTE, SHORT, INT, LONG -> Long.toString(bits);
      case CHAR -> Character.toString((char) bits);
      case FLOAT -> Float.toString(Float.intBitsToFloat((int) bits));
      case DOUBLE -> Double.toString(Double.longBitsToDouble(bits));
    };
  }

  private static String quote(String string) {
    return '"'
        + string
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
        + '"';
  }
}
