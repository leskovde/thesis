package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;

/**
 * A copied object graph in a compact form that is quick to make on the application's thread. It
 * shares nothing mutable with the application, so {@link #toSnapshot} can run later, elsewhere.
 */
public final class RawGraph {
  /** A node; in every form, a reference is a node index and -1 stands for null. */
  sealed interface Node {}

  /** Field values in the order of the shape's fields: bits, or a node index. */
  static final class Fields implements Node {
    final Shape shape;
    final long[] values;

    Fields(Shape shape, long[] values) {
      this.shape = shape;
      this.values = values;
    }
  }

  /** A private copy of a primitive array. */
  record Primitives(Object array) implements Node {}

  static final class References implements Node {
    final String type;
    final int[] elements;

    References(String type, int[] elements) {
      this.type = type;
      this.elements = elements;
    }
  }

  /** Keys and values, alternating. */
  static final class Entries implements Node {
    final String type;
    final int[] pairs;

    Entries(String type, int[] pairs) {
      this.type = type;
      this.pairs = pairs;
    }
  }

  record Leaf(HeapNode node) implements Node {}

  record Gap(Loss.Kind kind, int node, String detail) {}

  private final String[] rootNames;
  private final Value[] roots;
  private final List<Snapshot.StaticField> statics;
  private final Node[] nodes;
  private final int[] parents;
  private final int[] positions;
  private final List<Gap> gaps;

  RawGraph(
      String[] rootNames,
      Value[] roots,
      List<Snapshot.StaticField> statics,
      Node[] nodes,
      int[] parents,
      int[] positions,
      List<Gap> gaps) {
    this.rootNames = rootNames;
    this.roots = roots;
    this.statics = statics;
    this.nodes = nodes;
    this.parents = parents;
    this.positions = positions;
    this.gaps = gaps;
  }

  /** Rough size, for bounding the memory held by waiting records. */
  public int weight() {
    int weight = 8 + nodes.length * 4;
    for (Node node : nodes) {
      if (node instanceof Fields fields) {
        weight += fields.values.length;
      } else if (node instanceof Primitives primitives) {
        weight += Array.getLength(primitives.array);
      } else if (node instanceof References references) {
        weight += references.elements.length;
      } else if (node instanceof Entries entries) {
        weight += entries.pairs.length;
      } else if (node instanceof Leaf leaf && leaf.node instanceof HeapNode.Text text) {
        weight += text.value().length() / 8;
      }
    }
    return weight;
  }

  /** Builds the immutable model form; losses are reported under {@code where}. */
  public Snapshot toSnapshot(String where, List<Loss> losses) {
    List<HeapNode> built = new ArrayList<>(nodes.length);
    for (Node node : nodes) {
      built.add(build(node));
    }
    for (Gap gap : gaps) {
      losses.add(new Loss(gap.kind, where + "/" + path(gap.node), gap.detail));
    }
    return new Snapshot(built, List.of(roots), statics);
  }

  private static HeapNode build(Node node) {
    if (node instanceof Fields object) {
      Slot[] slots = object.shape.fields;
      List<HeapNode.Field> fields = new ArrayList<>(slots.length);
      for (int i = 0; i < slots.length; i++) {
        Slot slot = slots[i];
        long bits = object.values[i];
        Value value = slot.isReference() ? reference((int) bits) : Bits.value(slot.kind(), bits);
        fields.add(new HeapNode.Field(slot.owner().getName(), slot.name(), value));
      }
      return new HeapNode.Instance(object.shape.name, fields);
    }
    if (node instanceof Primitives primitives) {
      Object array = primitives.array;
      char kind = array.getClass().getName().charAt(1);
      int length = Array.getLength(array);
      List<Value> elements = new ArrayList<>(length);
      for (int i = 0; i < length; i++) {
        elements.add(Bits.of(kind, Array.get(array, i)));
      }
      return new HeapNode.Array(array.getClass().getName(), elements);
    }
    if (node instanceof References references) {
      List<Value> elements = new ArrayList<>(references.elements.length);
      for (int element : references.elements) {
        elements.add(reference(element));
      }
      return new HeapNode.Array(references.type, elements);
    }
    if (node instanceof Entries entries) {
      List<HeapNode.Entry> pairs = new ArrayList<>(entries.pairs.length / 2);
      for (int i = 0; i < entries.pairs.length; i += 2) {
        pairs.add(new HeapNode.Entry(reference(entries.pairs[i]), reference(entries.pairs[i + 1])));
      }
      return new HeapNode.Hashed(entries.type, pairs);
    }
    return ((Leaf) node).node;
  }

  static Value reference(int node) {
    return node < 0 ? new Value.Null() : new Value.Ref(node);
  }

  private String path(int node) {
    StringBuilder path = new StringBuilder();
    int at = node;
    // Parents are always discovered earlier, so this ends at a root.
    while (parents[at] >= 0) {
      path.insert(0, step(nodes[parents[at]], positions[at]));
      at = parents[at];
    }
    return path.insert(0, rootNames[positions[at]]).toString();
  }

  private static String step(Node parent, int position) {
    if (parent instanceof Fields fields) {
      return "." + fields.shape.fields[position].name();
    }
    if (parent instanceof Entries) {
      return (position % 2 == 0 ? ".key[" : ".value[") + position / 2 + "]";
    }
    return "[" + position + "]";
  }
}
