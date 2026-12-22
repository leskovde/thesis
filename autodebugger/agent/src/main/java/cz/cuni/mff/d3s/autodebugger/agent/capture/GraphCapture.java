package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Copies everything reachable from some roots. Breadth first with an explicit queue, so depth never
 * matters. One instance makes one copy.
 */
public final class GraphCapture {
  private final Shapes shapes;
  private final int budget;

  private final ObjectIndex seen = new ObjectIndex();
  private final ObjectIndex constantOf = new ObjectIndex();
  private final ObjectIndex registered = new ObjectIndex();
  private final List<Slot> constants = new ArrayList<>();

  /** Objects by node index; a node that is still null is waiting to be expanded. */
  private final List<@Nullable Object> objects = new ArrayList<>();

  private final List<RawGraph.@Nullable Node> nodes = new ArrayList<>();
  private int[] parents = new int[16];
  private int[] positions = new int[16];

  private final List<String> rootNames = new ArrayList<>();
  private final List<Value> roots = new ArrayList<>();
  private final List<Snapshot.StaticField> statics = new ArrayList<>();
  private final List<RawGraph.Gap> gaps = new ArrayList<>();

  /** Node indices in the order of discovery. */
  private int[] order = new int[16];

  private int found;

  /** Where numbers are taken from, if this copies the state of the same receiver again. */
  private @Nullable Earlier earlier;

  private @Nullable Earlier previous;

  /** How many objects have the number that they had before. */
  private int kept;

  /** Nodes plus elements copied so far. */
  private long used;

  private int firstOver = -1;
  private int over;

  /**
   * @param budget how many objects, array elements and container entries may be copied; beyond it,
   *     objects are present but opaque, and the gap is declared
   */
  public GraphCapture(Shapes shapes, int budget) {
    this.shapes = shapes;
    this.budget = budget;
    for (Constant constant : WELL_KNOWN) {
      Object value = constant.slot.reference(null);
      if (value != null) {
        constantOf.putIfAbsent(value, constants.size());
        constants.add(constant.slot);
      }
    }
  }

  private record Constant(Slot slot) {}

  /** Shared JDK objects that are not constants of any class met on the way to them. */
  private static final List<Constant> WELL_KNOWN =
      List.of(
          constant("java.lang.System", "out"),
          constant("java.lang.System", "err"),
          constant("java.lang.System", "in"),
          constant("java.nio.file.FileSystems$DefaultFileSystemHolder", "defaultFileSystem"),
          // Fills the second slot of List.of(x) and Set.of(x), which know it by identity.
          constant("java.util.ImmutableCollections", "EMPTY"));

  private static Constant constant(String owner, String field) {
    try {
      return new Constant(Memory.slot(Class.forName(owner, true, null).getDeclaredField(field)));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("unknown JDK layout: " + owner + "." + field, e);
    }
  }

  /** How the JVM iterates {@code Set.of} and {@code Map.of}; the same for its whole life. */
  public static TraceEvent.ImmutableOrder immutableOrder() {
    return HashedContents.immutableOrder();
  }

  /** Makes the static-final fields of a class known, so that objects they hold keep identity. */
  public GraphCapture knowing(Class<?> type) {
    register(shapes.of(type));
    return this;
  }

  /** Adds a root; {@code kind} is the first character of its descriptor. */
  public GraphCapture root(String name, char kind, @Nullable Object value) {
    if (kind == 'L' || kind == '[' || value == null) {
      roots.add(RawGraph.reference(discover(value, -1, rootNames.size())));
    } else {
      roots.add(Bits.of(kind, value));
    }
    rootNames.add(name);
    return this;
  }

  /**
   * Adds a static field that code of {@code context} reads. False if there is nothing to add,
   * because its class has no state yet.
   */
  public boolean staticRoot(StaticRead read, Class<?> context) {
    Slot slot = read.resolve(context, shapes);
    if (slot == null) {
      return false;
    }
    if (!slot.isReference()) {
      addStatic(slot, Bits.value(slot.kind(), slot.bits(null)));
      return true;
    }
    Object value = slot.reference(null);
    if (value instanceof Enum<?> constant && constant.getDeclaringClass() == slot.owner()) {
      return true;
    }
    addStatic(slot, RawGraph.reference(discover(value, -1, rootNames.size())));
    rootNames.add("static " + slot.owner().getName() + "." + slot.name());
    return true;
  }

  /**
   * Shares nodes with an earlier copy where the contents are the same. Must come before any root.
   *
   * @param receiver the object that will be the first root
   */
  public GraphCapture following(@Nullable Earlier copy, @Nullable Object receiver) {
    previous = copy;
    if (copy != null && copy.startsWith(receiver)) {
      earlier = copy;
      seen.expect(copy.graph.size());
      for (int i = copy.graph.size(); i > 0; i--) {
        objects.add(null);
        nodes.add(null);
      }
    }
    return this;
  }

  /** Copies everything reachable, for {@link #following} later. */
  public Earlier finishForSharing() {
    RawGraph graph = finish();
    if (earlier != null && kept == found && found == earlier.graph.size()) {
      return new Earlier(graph, earlier);
    }
    int[] hashes = new int[found];
    for (int i = 0; i < found; i++) {
      hashes[i] = System.identityHashCode(objects.get(i));
    }
    return new Earlier(graph, hashes);
  }

  /** Copies everything reachable and returns it. */
  public RawGraph finish() {
    for (int i = 0; i < found; i++) {
      int index = order[i];
      if (nodes.get(index) == null) {
        nodes.set(index, expand(index, Objects.requireNonNull(objects.get(index))));
      }
    }
    fillHoles();
    if (over > 0) {
      gaps.add(
          new RawGraph.Gap(
              Loss.Kind.SIZE_LIMIT,
              firstOver,
              over + " object(s) beyond the budget of " + budget + ", this is the first"));
    }
    return new RawGraph(
        rootNames.toArray(new String[0]),
        roots.toArray(new Value[0]),
        statics,
        nodes.toArray(new RawGraph.Node[0]),
        parents,
        positions,
        gaps,
        previous == null ? null : previous.graph);
  }

  /** Moves the last nodes to the numbers whose earlier objects were not met again. */
  private void fillHoles() {
    if (found == nodes.size()) {
      return;
    }
    int[] moved = new int[nodes.size()];
    int hole = 0;
    for (int from = found; from < nodes.size(); from++) {
      if (objects.get(from) != null) {
        while (objects.get(hole) != null) {
          hole++;
        }
        moved[from] = hole;
        objects.set(hole, objects.get(from));
        nodes.set(hole, nodes.get(from));
        parents[hole] = parents[from];
        positions[hole] = positions[from];
      }
    }
    nodes.subList(found, nodes.size()).clear();
    objects.subList(found, objects.size()).clear();
    for (int i = 0; i < found; i++) {
      Objects.requireNonNull(nodes.get(i)).renumber(moved, found);
      parents[i] = renumbered(parents[i], moved, found);
    }
    roots.replaceAll(value -> renumbered(value, moved, found));
    statics.replaceAll(
        field ->
            new Snapshot.StaticField(
                field.declaringClass(), field.name(), renumbered(field.value(), moved, found)));
    gaps.replaceAll(
        gap -> new RawGraph.Gap(gap.kind(), renumbered(gap.node(), moved, found), gap.detail()));
    if (over > 0) {
      firstOver = renumbered(firstOver, moved, found);
    }
  }

  static int renumbered(int node, int[] moved, int size) {
    return node < size ? node : moved[node];
  }

  private static Value renumbered(Value value, int[] moved, int size) {
    return value instanceof Value.Ref ref
        ? new Value.Ref(renumbered(ref.node(), moved, size))
        : value;
  }

  private int discover(@Nullable Object object, int parent, int position) {
    if (object == null) {
      return -1;
    }
    int known = seen.get(object);
    if (known >= 0) {
      return known;
    }
    Shape shape = shapes.of(object.getClass());
    register(shape);
    int index = number(object);
    if (index >= parents.length) {
      int length = Math.max(index + 1, parents.length * 2);
      parents = Arrays.copyOf(parents, length);
      positions = Arrays.copyOf(positions, length);
    }
    if (found == order.length) {
      order = Arrays.copyOf(order, found * 2);
    }
    order[found++] = index;
    parents[index] = parent;
    positions[index] = position;
    seen.putIfAbsent(object, index);
    objects.set(index, object);
    nodes.set(index, leaf(shape, object, index));
    return index;
  }

  /** A free number, if possible the one that the object had before. */
  private int number(Object object) {
    if (earlier != null) {
      int before = earlier.numberOf(System.identityHashCode(object));
      if (before >= 0 && objects.get(before) == null) {
        kept++;
        return before;
      }
    }
    objects.add(null);
    nodes.add(null);
    return objects.size() - 1;
  }

  /** The finished node, or null when the object has contents to copy. */
  private RawGraph.@Nullable Node leaf(Shape shape, Object object, int index) {
    switch (shape.kind) {
      case TEXT -> {
        used++;
        return new RawGraph.Leaf(new HeapNode.Text((String) object));
      }
      case CLASS -> {
        return new RawGraph.Leaf(new HeapNode.ClassLiteral(((Class<?>) object).getName()));
      }
      case ENUM -> {
        if (shape.caveat != null) {
          gaps.add(new RawGraph.Gap(shape.lossKind, index, shape.caveat));
        }
        Enum<?> constant = (Enum<?>) object;
        return new RawGraph.Leaf(
            new HeapNode.EnumConstant(constant.getDeclaringClass().getName(), constant.name()));
      }
      default -> {
        // The remaining kinds have contents or identity.
      }
    }
    int constant = constantOf.get(object);
    if (constant >= 0) {
      Slot slot = constants.get(constant);
      String live = Shape.isPlatform(slot.owner()) ? liveConstant(shape, slot, object) : null;
      if (live != null) {
        gaps.add(new RawGraph.Gap(Loss.Kind.UNSUPPORTED_OBJECT, index, live));
        return new RawGraph.Leaf(new HeapNode.Opaque(shape.name, live));
      }
      if (Shape.isPlatform(slot.owner()) || shape.isNamedByConstant || isEmptyArray(object)) {
        return new RawGraph.Leaf(
            new HeapNode.StaticConstant(shape.name, slot.owner().getName(), slot.name()));
      }
      // The field gives the identity, but the program can change the contents: keep both.
      addStatic(slot, new Value.Ref(index));
    }
    if (shape.isStream && endsInHandle(object, new ArrayList<>())) {
      // Nothing can use such a stream without the file or socket, and its buffers are large.
      gaps.add(new RawGraph.Gap(Loss.Kind.UNSUPPORTED_OBJECT, index, Shape.HANDLE));
      return new RawGraph.Resource(shape.name, shapes.resources.of(object));
    }
    if (shape.kind == Shape.Kind.OPAQUE) {
      gaps.add(new RawGraph.Gap(shape.lossKind, index, shape.reason));
      return shape.reason.equals(Shape.HANDLE)
          ? new RawGraph.Resource(shape.name, shapes.resources.of(object))
          : new RawGraph.Leaf(new HeapNode.Opaque(shape.name, shape.reason));
    }
    used += 1L + length(object);
    if (used > budget) {
      return overBudget(shape, index);
    }
    if (shape.caveat != null) {
      gaps.add(new RawGraph.Gap(shape.lossKind, index, shape.caveat));
    }
    return null;
  }

  /** Follows the streams that a JDK stream wraps. The console does not count. */
  private boolean endsInHandle(Object stream, List<Object> visited) {
    for (Object seenBefore : visited) {
      if (seenBefore == stream) {
        return false;
      }
    }
    visited.add(stream);
    for (Slot slot : shapes.of(stream.getClass()).fields) {
      Object next = slot.isReference() ? slot.reference(stream) : null;
      if (next == null || next == FileDescriptor.out || next == FileDescriptor.err) {
        continue;
      }
      Shape shape = shapes.of(next.getClass());
      if (shape.reason.equals(Shape.HANDLE) || (shape.isStream && endsInHandle(next, visited))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Why the name of a JDK constant does not tell its state, or null. All constants of {@code
   * java.base} on 17 and 21 were listed to find these. For the other live ones the name is enough:
   *
   * <ul>
   *   <li>{@code Runtime} has no fields, and what it reports about the machine is a crossing.
   *   <li>{@code ThreadLocalRandom} keeps its seed in the thread, and every draw is a crossing.
   *   <li>The JDK's default {@code FileSystem} does not change; the files are behind crossings.
   *   <li>{@code FileDescriptor}s of the standard streams are only used through crossings.
   *   <li>What was printed to the console, or is still buffered, cannot be read back.
   *   <li>Other non-final fields are caches, such as the text of {@code BigDecimal.TEN}.
   * </ul>
   */
  private static @Nullable String liveConstant(Shape shape, Slot slot, Object object) {
    if (shape.isMachinery) {
      return "shared by the whole JVM, with state of its own";
    }
    if (slot.owner() == System.class) {
      if (slot.name().equals("in")) {
        return "standard input that was read ahead is not recorded";
      }
      return isConsole(object) ? null : "System." + slot.name() + " was replaced by the program";
    }
    // E.g. a default file system from java.nio.file.spi.DefaultFileSystemProvider.
    return shape.isPlatform || shape.isNamedByConstant
        ? null
        : "an application object held by the JDK";
  }

  private static final Slot WRAPPED = field(FilterOutputStream.class, "out");
  private static final Slot DESCRIPTOR = field(FileOutputStream.class, "fd");

  /** Whether everything between the stream and the process's own output belongs to the JDK. */
  private static boolean isConsole(@Nullable Object stream) {
    Object at = stream;
    while (at instanceof FilterOutputStream && Shape.isPlatform(at.getClass())) {
      at = WRAPPED.reference(at);
    }
    if (at == null || at.getClass() != FileOutputStream.class) {
      return false;
    }
    Object descriptor = DESCRIPTOR.reference(at);
    return descriptor == FileDescriptor.out || descriptor == FileDescriptor.err;
  }

  private static Slot field(Class<?> owner, String name) {
    try {
      return Memory.slot(owner.getDeclaredField(name));
    } catch (NoSuchFieldException e) {
      throw new IllegalStateException("unknown JDK layout: " + owner + "." + name, e);
    }
  }

  private RawGraph.Node overBudget(Shape shape, int index) {
    if (over++ == 0) {
      firstOver = index;
    }
    return new RawGraph.Leaf(new HeapNode.Opaque(shape.name, "beyond the snapshot budget"));
  }

  private RawGraph.Node expand(int index, Object object) {
    Shape shape = shapes.of(object.getClass());
    switch (shape.kind) {
      case PRIMITIVE_ARRAY -> {
        RawGraph.Primitives known = earlier == null ? null : earlier.graph.primitives(index);
        // Comparing first saves the copy; most arrays are the bytes or digits of some value.
        return known != null && known.holds(object) ? known : new RawGraph.Primitives(copy(object));
      }
      case REFERENCE_ARRAY -> {
        @Nullable Object[] array = (@Nullable Object[]) object;
        return new RawGraph.References(shape.name, discoverAll(Arrays.asList(array), index));
      }
      case HASHED -> {
        long room = Math.max(0, budget - used);
        List<@Nullable Object> pairs = new ArrayList<>();
        try {
          HashedContents.read(object, pairs, room);
        } catch (HashedContents.TooMany e) {
          return overBudget(shape, index);
        } catch (RuntimeException e) {
          // Another thread is changing the container right now.
          gaps.add(new RawGraph.Gap(Loss.Kind.RECORDER_ERROR, index, "changed while copied: " + e));
          return new RawGraph.Leaf(new HeapNode.Opaque(shape.name, "changed while copied"));
        }
        used += pairs.size() / 2;
        if (HashedContents.isAccessOrdered(object)) {
          gaps.add(new RawGraph.Gap(shape.lossKind, index, "saved without being access-ordered"));
        }
        return new RawGraph.Entries(shape.name, discoverAll(pairs, index));
      }
      default -> {
        Slot[] slots = shape.fields;
        long[] values = new long[slots.length];
        for (int i = 0; i < slots.length; i++) {
          Slot slot = slots[i];
          values[i] =
              slot.isReference() ? discover(slot.reference(object), index, i) : slot.bits(object);
        }
        return new RawGraph.Fields(shape, values);
      }
    }
  }

  private int[] discoverAll(List<@Nullable Object> children, int parent) {
    int[] found = new int[children.size()];
    for (int i = 0; i < found.length; i++) {
      found[i] = discover(children.get(i), parent, i);
    }
    return found;
  }

  private void register(Shape shape) {
    if (shape.constants.length == 0 || registered.get(shape) >= 0) {
      return;
    }
    registered.putIfAbsent(shape, 0);
    for (Slot slot : shape.constants) {
      Object value = slot.reference(null);
      if (value != null) {
        constantOf.putIfAbsent(value, constants.size());
        constants.add(slot);
      }
    }
  }

  private void addStatic(Slot slot, Value value) {
    Snapshot.StaticField field =
        new Snapshot.StaticField(slot.owner().getName(), slot.name(), value);
    for (Snapshot.StaticField present : statics) {
      if (present.name().equals(field.name())
          && present.declaringClass().equals(field.declaringClass())) {
        return;
      }
    }
    statics.add(field);
  }

  private static boolean isEmptyArray(Object object) {
    return object.getClass().isArray() && length(object) == 0;
  }

  private static int length(Object object) {
    return object.getClass().isArray() ? java.lang.reflect.Array.getLength(object) : 0;
  }

  private static Object copy(Object array) {
    if (array instanceof byte[] a) {
      return a.clone();
    } else if (array instanceof int[] a) {
      return a.clone();
    } else if (array instanceof char[] a) {
      return a.clone();
    } else if (array instanceof long[] a) {
      return a.clone();
    } else if (array instanceof double[] a) {
      return a.clone();
    } else if (array instanceof boolean[] a) {
      return a.clone();
    } else if (array instanceof float[] a) {
      return a.clone();
    }
    return ((short[]) array).clone();
  }
}
