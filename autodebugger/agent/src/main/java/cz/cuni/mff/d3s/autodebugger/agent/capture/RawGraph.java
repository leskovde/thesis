package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A copied object graph in a compact form that is quick to make on the application's thread. It
 * shares nothing mutable with the application, so {@link #toSnapshot} can run later, elsewhere.
 */
public final class RawGraph {
  /**
   * A node; in every form, a reference is a node index and -1 stands for null. Its contents never
   * change, so graphs of similar states share nodes.
   */
  abstract static sealed class Node {
    /** Made once by the writer's thread, so that shared nodes are also shared in the trace. */
    private @Nullable HeapNode built;

    /** Whether the contents are equal, so that either node can stand for the other. */
    abstract boolean isSame(Node other);

    /** Rough size in memory. */
    abstract long bytes();

    abstract HeapNode build();

    /** Replaces references to moved nodes; only before the graph is finished. */
    void renumber(int[] moved, int size) {}

    HeapNode toModel(CallResources resources) {
      HeapNode known = built;
      if (known == null) {
        known = build();
        built = known;
      }
      return known;
    }
  }

  /** Field values in the order of the shape's fields: bits, or a node index. */
  static final class Fields extends Node {
    final Shape shape;
    final long[] values;

    Fields(Shape shape, long[] values) {
      this.shape = shape;
      this.values = values;
    }

    @Override
    boolean isSame(Node other) {
      return other instanceof Fields that
          && shape == that.shape
          && Arrays.equals(values, that.values);
    }

    @Override
    void renumber(int[] moved, int size) {
      for (int i = 0; i < values.length; i++) {
        if (shape.fields[i].isReference()) {
          values[i] = GraphCapture.renumbered((int) values[i], moved, size);
        }
      }
    }

    @Override
    long bytes() {
      return 48 + 8L * values.length;
    }

    @Override
    HeapNode build() {
      Slot[] slots = shape.fields;
      List<HeapNode.Field> fields = new ArrayList<>(slots.length);
      for (int i = 0; i < slots.length; i++) {
        Slot slot = slots[i];
        long bits = values[i];
        Value value = slot.isReference() ? reference((int) bits) : Bits.value(slot.kind(), bits);
        fields.add(new HeapNode.Field(slot.owner().getName(), slot.name(), value));
      }
      HeapNode.Lambda lambda = shape.lambda;
      return lambda == null
          ? new HeapNode.Instance(shape.name, fields)
          : new HeapNode.Lambda(
              lambda.createdIn(),
              lambda.interfaces(),
              lambda.implementation(),
              fields.stream().map(HeapNode.Field::value).toList());
    }
  }

  /** A private copy of a primitive array. */
  static final class Primitives extends Node {
    final Object array;

    Primitives(Object array) {
      this.array = array;
    }

    @Override
    boolean isSame(Node other) {
      return other instanceof Primitives that && (this == that || holds(that.array));
    }

    boolean holds(Object other) {
      return array.getClass() == other.getClass()
          && Array.getLength(array) == Array.getLength(other)
          // Compares doubles by their bits, unlike a loop with ==.
          && Arrays.deepEquals(new Object[] {array}, new Object[] {other});
    }

    @Override
    long bytes() {
      int width =
          switch (array.getClass().getName().charAt(1)) {
            case 'J', 'D' -> 8;
            case 'I', 'F' -> 4;
            case 'C', 'S' -> 2;
            default -> 1;
          };
      return 48 + (long) width * Array.getLength(array);
    }

    @Override
    HeapNode build() {
      char kind = array.getClass().getName().charAt(1);
      int length = Array.getLength(array);
      List<Value> elements = new ArrayList<>(length);
      for (int i = 0; i < length; i++) {
        elements.add(Bits.of(kind, Array.get(array, i)));
      }
      return new HeapNode.Array(array.getClass().getName(), elements);
    }
  }

  static final class References extends Node {
    final String type;
    final int[] elements;

    References(String type, int[] elements) {
      this.type = type;
      this.elements = elements;
    }

    @Override
    boolean isSame(Node other) {
      return other instanceof References that
          && type.equals(that.type)
          && Arrays.equals(elements, that.elements);
    }

    @Override
    void renumber(int[] moved, int size) {
      renumberAll(elements, moved, size);
    }

    @Override
    long bytes() {
      return 48 + 4L * elements.length;
    }

    @Override
    HeapNode build() {
      List<Value> values = new ArrayList<>(elements.length);
      for (int element : elements) {
        values.add(reference(element));
      }
      return new HeapNode.Array(type, values);
    }
  }

  /** Keys and values, alternating. */
  static final class Entries extends Node {
    final String type;
    final int[] pairs;

    Entries(String type, int[] pairs) {
      this.type = type;
      this.pairs = pairs;
    }

    @Override
    boolean isSame(Node other) {
      return other instanceof Entries that
          && type.equals(that.type)
          && Arrays.equals(pairs, that.pairs);
    }

    @Override
    void renumber(int[] moved, int size) {
      renumberAll(pairs, moved, size);
    }

    @Override
    long bytes() {
      return 48 + 4L * pairs.length;
    }

    @Override
    HeapNode build() {
      List<HeapNode.Entry> entries = new ArrayList<>(pairs.length / 2);
      for (int i = 0; i < pairs.length; i += 2) {
        entries.add(new HeapNode.Entry(reference(pairs[i]), reference(pairs[i + 1])));
      }
      return new HeapNode.Hashed(type, entries);
    }
  }

  static final class Leaf extends Node {
    final HeapNode node;

    Leaf(HeapNode node) {
      this.node = node;
    }

    @Override
    boolean isSame(Node other) {
      return other instanceof Leaf that && node.equals(that.node);
    }

    @Override
    long bytes() {
      // The text itself belongs to the application, but may be kept alive only by this.
      return 48 + (node instanceof HeapNode.Text text ? 2L * text.value().length() : 0);
    }

    @Override
    HeapNode build() {
      return node;
    }
  }

  /** Something outside the heap: only which one it is. Always comes with a gap. */
  static final class Resource extends Node {
    final String type;
    final long number;
    private HeapNode.@Nullable Opaque latest;

    /**
     * @param number the same for the same object throughout the session
     */
    Resource(String type, long number) {
      this.type = type;
      this.number = number;
    }

    @Override
    boolean isSame(Node other) {
      return other instanceof Resource that && number == that.number;
    }

    @Override
    long bytes() {
      return 48;
    }

    /** Depends on the record, because each one has numbers of its own. */
    @Override
    HeapNode toModel(CallResources resources) {
      String reason = "resource " + resources.number(number) + " outside the heap";
      HeapNode.Opaque known = latest;
      if (known == null || !known.reason().equals(reason)) {
        known = new HeapNode.Opaque(type, reason);
        latest = known;
      }
      return known;
    }

    @Override
    HeapNode build() {
      throw new IllegalStateException("needs the resources of a record");
    }
  }

  record Gap(Loss.Kind kind, int node, String detail) {}

  private final String[] rootNames;
  private final Value[] roots;
  private final List<Snapshot.StaticField> statics;
  private final Node[] nodes;
  private final int[] parents;
  private final int[] positions;
  private final List<Gap> gaps;
  private final long bytes;

  RawGraph(
      String[] rootNames,
      Value[] roots,
      List<Snapshot.StaticField> statics,
      Node[] nodes,
      int[] parents,
      int[] positions,
      List<Gap> gaps,
      @Nullable RawGraph previous) {
    this.rootNames = rootNames;
    this.roots = roots;
    this.statics = statics;
    this.gaps = gaps;
    long added = 0;
    int same = 0;
    Node[] earlier = previous == null ? new Node[0] : previous.nodes;
    for (int i = 0; i < nodes.length; i++) {
      // Numbers match as well when the objects are the same or were discovered in the same order.
      if (i < earlier.length && nodes[i].isSame(earlier[i])) {
        nodes[i] = earlier[i];
        same++;
      } else {
        added += nodes[i].bytes();
      }
    }
    boolean isUnchanged = same == nodes.length && same == earlier.length;
    this.nodes = isUnchanged ? earlier : nodes;
    // Only needed to say where a gap is.
    this.parents = gaps.isEmpty() ? new int[0] : Arrays.copyOf(parents, nodes.length);
    this.positions = gaps.isEmpty() ? new int[0] : Arrays.copyOf(positions, nodes.length);
    this.bytes = 200 + added + (isUnchanged ? 0 : 4L * nodes.length) + 8L * this.parents.length;
  }

  int size() {
    return nodes.length;
  }

  /** The primitive array with this number, or null when it stands for something else. */
  @Nullable Primitives primitives(int node) {
    return node < nodes.length && nodes[node] instanceof Primitives array ? array : null;
  }

  /** Rough size in memory without what is shared with the previous graph. */
  public long bytes() {
    return bytes;
  }

  /**
   * Builds the immutable model form; losses are reported under {@code where}.
   *
   * @param resources shared by everything in one call record
   */
  public Snapshot toSnapshot(String where, List<Loss> losses, CallResources resources) {
    for (Gap gap : gaps) {
      // In the order of discovery. That of the nodes depends on earlier copies.
      if (nodes[gap.node] instanceof Resource resource) {
        resources.number(resource.number);
      }
    }
    List<HeapNode> built = new ArrayList<>(nodes.length);
    for (Node node : nodes) {
      built.add(node.toModel(resources));
    }
    for (Gap gap : gaps) {
      losses.add(new Loss(gap.kind, where + "/" + path(gap.node), gap.detail));
    }
    return new Snapshot(built, List.of(roots), statics);
  }

  private static void renumberAll(int[] references, int[] moved, int size) {
    for (int i = 0; i < references.length; i++) {
      references[i] = GraphCapture.renumbered(references[i], moved, size);
    }
  }

  static Value reference(int node) {
    return node < 0 ? new Value.Null() : new Value.Ref(node);
  }

  private String path(int node) {
    StringBuilder path = new StringBuilder();
    int at = node;
    // Every node was discovered from an earlier one, so this ends at a root.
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
