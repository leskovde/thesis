package cz.cuni.mff.d3s.autodebugger.proofs;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Writes snapshots as the numbers the model works with, and reads them back. Whatever the model
 * treats as opaque (class names, field names, text, bits) is numbered by first use, so equal things
 * get equal numbers and nothing is lost.
 */
final class Notation {
  private static final Value NOTHING = new Value.Null();

  private final Numbering<HeapNode> headers = new Numbering<>();
  private final Numbering<Value> primitives = new Numbering<>();
  private final Numbering<Snapshot.StaticField> names = new Numbering<>();

  String write(Snapshot snapshot) {
    List<Integer> out = new ArrayList<>();
    out.add(snapshot.nodes().size());
    for (HeapNode node : snapshot.nodes()) {
      out.add(headers.number(header(node)));
      write(Snapshot.references(node), out);
    }
    write(snapshot.roots(), out);
    out.add(snapshot.statics().size());
    for (Snapshot.StaticField field : snapshot.statics()) {
      out.add(
          names.number(new Snapshot.StaticField(field.declaringClass(), field.name(), NOTHING)));
      write(field.value(), out);
    }
    return out.stream().map(String::valueOf).collect(Collectors.joining(" "));
  }

  private void write(List<Value> values, List<Integer> out) {
    out.add(values.size());
    values.forEach(value -> write(value, out));
  }

  private void write(Value value, List<Integer> out) {
    if (value instanceof Value.Null) {
      out.add(0);
    } else if (value instanceof Value.Ref ref) {
      out.addAll(List.of(2, ref.node()));
    } else {
      out.addAll(List.of(1, primitives.number(value)));
    }
  }

  /** The node without its values; for containers, its class alone. */
  private static HeapNode header(HeapNode node) {
    if (node instanceof HeapNode.Instance instance) {
      return new HeapNode.Instance(
          instance.type(),
          instance.fields().stream()
              .map(field -> new HeapNode.Field(field.declaringClass(), field.name(), NOTHING))
              .toList());
    }
    if (node instanceof HeapNode.Array array) {
      return new HeapNode.Array(array.type(), List.of());
    }
    if (node instanceof HeapNode.Hashed hashed) {
      return new HeapNode.Hashed(hashed.type(), List.of());
    }
    return node;
  }

  Snapshot read(String line) {
    int[] numbers = Stream.of(line.split(" ", -1)).mapToInt(Integer::parseInt).toArray();
    Reader in = new Reader(numbers);
    List<HeapNode> nodes = new ArrayList<>();
    for (int left = in.next(); left > 0; left--) {
      nodes.add(withValues(headers.thing(in.next()), readValues(in)));
    }
    List<Value> roots = readValues(in);
    List<Snapshot.StaticField> statics = new ArrayList<>();
    for (int left = in.next(); left > 0; left--) {
      Snapshot.StaticField name = names.thing(in.next());
      statics.add(new Snapshot.StaticField(name.declaringClass(), name.name(), readValue(in)));
    }
    return new Snapshot(nodes, roots, statics);
  }

  private List<Value> readValues(Reader in) {
    List<Value> values = new ArrayList<>();
    for (int left = in.next(); left > 0; left--) {
      values.add(readValue(in));
    }
    return values;
  }

  private Value readValue(Reader in) {
    return switch (in.next()) {
      case 0 -> NOTHING;
      case 1 -> primitives.thing(in.next());
      default -> new Value.Ref(in.next());
    };
  }

  private static HeapNode withValues(HeapNode header, List<Value> values) {
    if (header instanceof HeapNode.Instance instance) {
      List<HeapNode.Field> fields = new ArrayList<>();
      for (int i = 0; i < values.size(); i++) {
        HeapNode.Field field = instance.fields().get(i);
        fields.add(new HeapNode.Field(field.declaringClass(), field.name(), values.get(i)));
      }
      return new HeapNode.Instance(instance.type(), fields);
    }
    if (header instanceof HeapNode.Array array) {
      return new HeapNode.Array(array.type(), values);
    }
    if (header instanceof HeapNode.Hashed hashed) {
      List<HeapNode.Entry> entries = new ArrayList<>();
      for (int i = 0; i < values.size(); i += 2) {
        entries.add(new HeapNode.Entry(values.get(i), values.get(i + 1)));
      }
      return new HeapNode.Hashed(hashed.type(), entries);
    }
    return header;
  }

  private static final class Reader {
    private final int[] numbers;
    private int at;

    Reader(int[] numbers) {
      this.numbers = numbers;
    }

    int next() {
      return numbers[at++];
    }
  }

  private static final class Numbering<T> {
    private final Map<T, Integer> numbers = new HashMap<>();
    private final List<T> things = new ArrayList<>();

    int number(T thing) {
      return numbers.computeIfAbsent(
          thing,
          added -> {
            things.add(added);
            return things.size() - 1;
          });
    }

    T thing(int number) {
      return things.get(number);
    }
  }
}
