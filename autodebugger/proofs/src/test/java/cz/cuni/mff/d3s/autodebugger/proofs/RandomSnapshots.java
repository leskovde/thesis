package cz.cuni.mff.d3s.autodebugger.proofs;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Random snapshots of 0 to 24 nodes of every kind, with sharing, cycles, self-references, garbage
 * and static fields. The share of references varies, so some graphs are dense and others sparse.
 */
public final class RandomSnapshots {
  private static final List<String> TYPES = List.of("a.A", "a.B", "a.C$D");
  private static final long[] BITS = {
    0,
    1,
    -1,
    Long.MIN_VALUE,
    Double.doubleToRawLongBits(-0.0),
    Double.doubleToRawLongBits(Double.NaN)
  };

  private final Random random;

  public RandomSnapshots(Random random) {
    this.random = random;
  }

  public Snapshot next() {
    int size = random.nextInt(25);
    double density = 0.2 + 0.8 * random.nextDouble();
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < size; i++) {
      nodes.add(node(size, density));
    }
    List<Snapshot.StaticField> statics = new ArrayList<>();
    for (int i = random.nextInt(4); i > 0; i--) {
      statics.add(new Snapshot.StaticField(type(), "s" + i, value(size, density)));
    }
    return new Snapshot(nodes, values(random.nextInt(4), size, density), statics);
  }

  private HeapNode node(int size, double density) {
    String type = type();
    return switch (random.nextInt(12)) {
      case 0 -> new HeapNode.Text(random.nextBoolean() ? "" : "text");
      case 1 -> new HeapNode.EnumConstant(type, "ONE");
      case 2 -> new HeapNode.ClassLiteral(type);
      case 3 -> new HeapNode.StaticConstant(type, type(), "EMPTY");
      case 4 -> new HeapNode.Opaque(type, "a socket");
      case 5, 6 -> new HeapNode.Array("[" + type, values(random.nextInt(5), size, density));
      case 7, 8 -> {
        List<HeapNode.Entry> entries = new ArrayList<>();
        for (int i = random.nextInt(3); i > 0; i--) {
          entries.add(new HeapNode.Entry(value(size, density), value(size, density)));
        }
        yield new HeapNode.Hashed(type, entries);
      }
      default -> {
        List<HeapNode.Field> fields = new ArrayList<>();
        for (int i = random.nextInt(4); i > 0; i--) {
          fields.add(new HeapNode.Field(type(), "f" + i, value(size, density)));
        }
        yield new HeapNode.Instance(type, fields);
      }
    };
  }

  private List<Value> values(int count, int size, double density) {
    List<Value> values = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      values.add(value(size, density));
    }
    return values;
  }

  private Value value(int size, double density) {
    if (size > 0 && random.nextDouble() < density) {
      return new Value.Ref(random.nextInt(size));
    }
    if (random.nextInt(3) == 0) {
      return new Value.Null();
    }
    PrimitiveType[] types = PrimitiveType.values();
    return new Value.Primitive(
        types[random.nextInt(types.length)], BITS[random.nextInt(BITS.length)]);
  }

  private String type() {
    return TYPES.get(random.nextInt(TYPES.size()));
  }
}
