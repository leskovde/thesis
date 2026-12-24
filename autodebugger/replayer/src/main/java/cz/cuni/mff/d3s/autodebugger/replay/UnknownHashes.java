package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.Field;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Restores hash containers without reading added fields. If the hash of a key needs one, the keys
 * go into arbitrary buckets, and {@link UnknownFields} decides what the program may still do. JDK
 * objects that hold such a container are gaps, because nobody sees what they do with it.
 */
final class UnknownHashes {
  private final List<HeapNode> nodes;
  private final Object[] objects;
  private final GapSpread spread;
  private final Gaps gaps;
  private final Places places;
  private final FieldLayouts layouts;

  /** Containers in arbitrary order, and what is closed because the order cannot be hidden. */
  private final BitSet tables = new BitSet();

  private final BitSet closed = new BitSet();

  UnknownHashes(
      List<HeapNode> nodes,
      Object[] objects,
      GapSpread spread,
      Gaps gaps,
      Places places,
      FieldLayouts layouts) {
    this.nodes = nodes;
    this.objects = objects;
    this.spread = spread;
    this.gaps = gaps;
    this.places = places;
    this.layouts = layouts;
  }

  /** Whether this container cannot be filled as usual. Then it is done here. */
  boolean needed(int node, List<@Nullable Object> keys, List<@Nullable Object> values)
      throws ReflectiveOperationException {
    if (gaps.unknown.areNone()) return false;
    Object target = objects[node];
    List<Object> unknown = new ArrayList<>();
    for (Object key : keys) if (key != null && gaps.fails(key::hashCode)) unknown.add(key);
    // Keys with equal hashes are compared.
    if (unknown.isEmpty() && !gaps.fails(() -> Containers.build(target.getClass(), keys, values)))
      return false;
    Object built =
        unknown.size() == keys.size() ? Containers.arrange(target.getClass(), keys, values) : null;
    if (built == null) {
      closed.set(node);
      return true;
    }
    for (Field field : layouts.fields(target.getClass())) field.set(target, field.get(built));
    gaps.unknown.table(target, unknown, new Gap.Unread(places.of(node)));
    tables.set(node);
    return true;
  }

  /** Closes the JDK objects that hold these containers, or the hash of such a key. */
  void close(BitSet near) throws ReflectiveOperationException {
    if (gaps.unknown.areNone()) return;
    Map<Integer, List<Integer>> readers = new HashMap<>();
    Deque<Integer> pending = new ArrayDeque<>();
    for (int i = near.nextSetBit(0); i >= 0; i = near.nextSetBit(i + 1)) {
      if (spread.isGap(i)) continue;
      HeapNode node = nodes.get(i);
      List<Value> held = Snapshot.references(node);
      for (int j = 0; j < held.size(); j++)
        if (held.get(j) instanceof Value.Ref ref && spread.isReadByJdk(node, j))
          readers.computeIfAbsent(ref.node(), k -> new ArrayList<>()).add(i);
      if (node instanceof HeapNode.Instance instance && keepsHash(instance)) closed.set(i);
    }
    closed.stream().forEach(pending::add);
    tables.stream().forEach(pending::add);
    BitSet seen = new BitSet();
    IdentityHashMap<Object, Gap> holders = new IdentityHashMap<>();
    while (!pending.isEmpty()) {
      int node = pending.remove();
      if (seen.get(node)) continue;
      seen.set(node);
      pending.addAll(readers.getOrDefault(node, List.of()));
      if (tables.get(node)) continue;
      if (nodes.get(node) instanceof HeapNode.Array)
        holders.put(objects[node], new Gap.Unread(places.of(node)));
      else closed.set(node);
    }
    IdentityHashMap<Object, Gaps.Known> unread = new IdentityHashMap<>();
    List<Object> all = Arrays.asList(objects);
    for (int i = closed.nextSetBit(0); i >= 0; i = closed.nextSetBit(i + 1)) {
      Gap place = new Gap.Unread(places.of(i));
      gaps.explain(place, "its hashes depend on fields that this version added");
      unread.put(objects[i], new Gaps.Known(nodes.get(i), all, place, i));
    }
    gaps.add(unread, holders);
  }

  /** An entry of a hash table that was saved field by field, with the hash of the old version. */
  private boolean keepsHash(HeapNode.Instance entry) {
    boolean hasHash = false;
    Object key = null;
    for (HeapNode.Field field : entry.fields()) {
      if (!Catalogue.isPlatform(field.declaringClass().replace('.', '/'))) continue;
      if (field.name().equals("hash")) hasHash = true;
      if (field.name().equals("key") && field.value() instanceof Value.Ref ref)
        key = objects[ref.node()];
    }
    return hasHash && key != null && gaps.fails(key::hashCode);
  }
}
