package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * An ordered edit plan. One-to-one matching starts at corresponding roots and expands breadth
 * first. A split imports a fresh node, a merge redirects an edge. Unmatched donor nodes are
 * allocated together, including cycles, with links back to matched source objects. Selecting any
 * edge imports its reachable dependencies atomically. Edits to unreachable nodes have no effect.
 */
public final class Difference {
  private record Patch(
      int owner, List<Integer> path, int offset, int removed, List<Value> added, Edit edit) {}

  /**
   * Where an edit applies, without reference to this class: the slots that lead from an entry point
   * to the changed object (none for the entry points themselves, and the one after the last root
   * for the static fields), then the values from this slot on, before and after.
   */
  public record Place(List<Integer> owner, int slot, List<Value> from, List<Value> to) {}

  private final Snapshot base;
  private final List<Patch> patches;
  private final List<Edit> edits;

  private Difference(Snapshot base, List<Patch> patches) {
    this.base = base;
    this.patches = List.copyOf(patches);
    this.edits = patches.stream().map(Patch::edit).toList();
  }

  public static Difference between(Snapshot source, Snapshot donor) {
    return new Builder(CanonicalForm.of(source), CanonicalForm.of(donor)).build();
  }

  public List<Edit> edits() {
    return edits;
  }

  /** The canonical source followed by the objects that edits refer to. */
  public Snapshot joint() {
    return base;
  }

  // Canonical source node and original slot, independent of which alias led to it.
  // Distinguish several insertions at one boundary by their donor position.
  record Site(int owner, int slot, int insertion) {}

  List<Site> sites() {
    List<Site> result = new ArrayList<>();
    int ordinal = 0;
    for (Patch p : patches) {
      if (p.removed() == 0 && !(p.edit() instanceof Edit.Text)) {
        if (!result.isEmpty()) {
          Site previous = result.get(result.size() - 1);
          if (previous.owner() != p.owner() || previous.slot() != p.offset()) ordinal = 0;
        }
        ordinal++;
      } else ordinal = 0;
      result.add(new Site(p.owner(), p.offset(), ordinal));
    }
    return List.copyOf(result);
  }

  public Place place(int index) {
    Patch patch = patches.get(index);
    List<Value> slots = Graph.slots(base, patch.owner());
    return new Place(
        patch.path(),
        patch.offset(),
        slots.subList(patch.offset(), patch.offset() + patch.removed()),
        patch.added());
  }

  /**
   * Whether an edit would change what a lambda captured. That describes a difference, but no
   * experiment may do it: the code that made the lambda never captured such a value.
   */
  boolean editsLambda() {
    return patches.stream().anyMatch(patch -> editsLambda(patch.owner()));
  }

  boolean editsLambda(int owner) {
    return owner >= 0 && base.nodes().get(owner) instanceof HeapNode.Lambda;
  }

  public List<Integer> indices() {
    return IntStream.range(0, edits.size()).boxed().toList();
  }

  /** Edits that only make sense together, because they change parts of one JDK object. */
  public List<List<Integer>> units() {
    Internals internals = new Internals(base);
    Map<Integer, List<Integer>> units = new LinkedHashMap<>();
    for (int i = 0; i < patches.size(); i++) {
      int part = internals.of(patches.get(i).owner());
      // An edit elsewhere is a unit of its own, under a number that no part has.
      units.computeIfAbsent(part < 0 ? -1 - i : part, k -> new ArrayList<>()).add(i);
    }
    return List.copyOf(units.values());
  }

  /** False if a JDK object would be changed in part, which gives a state that cannot exist. */
  boolean keepsObjectsWhole(Collection<Integer> indices) {
    Set<Integer> selected = new HashSet<>(indices);
    return units().stream()
        .allMatch(unit -> selected.containsAll(unit) || Collections.disjoint(selected, unit));
  }

  /** Indices refer to edits(), independent of selection order and any earlier insertion/removal. */
  public Snapshot apply(Collection<Integer> indices) {
    BitSet selected = new BitSet();
    for (int index : indices) {
      if (index < 0 || index >= patches.size())
        throw new IllegalArgumentException("unknown edit " + index);
      selected.set(index);
    }
    List<HeapNode> nodes = new ArrayList<>(base.nodes());
    List<Value> roots = base.roots();
    List<Snapshot.StaticField> statics = new ArrayList<>(base.statics());
    int shift = 0;
    int next = selected.nextSetBit(0);
    while (next >= 0) {
      Patch first = patches.get(next);
      int owner = first.owner();
      if (owner == Graph.STATICS) {
        int at = first.offset() + shift;
        if (first.edit() instanceof Edit.StaticField field) {
          if (field.to().isPresent()) {
            statics.add(
                at,
                new Snapshot.StaticField(field.declaringClass(), field.name(), field.to().get()));
            shift++;
          } else {
            statics.remove(at);
            shift--;
          }
        } else statics.set(at, Graph.withValue(statics.get(at), first.added().get(0)));
        next = selected.nextSetBit(next + 1);
        continue;
      }
      if (first.edit() instanceof Edit.Text text) {
        nodes.set(owner, new HeapNode.Text(text.to()));
        next = selected.nextSetBit(next + 1);
        continue;
      }
      List<Value> old = Graph.slots(base, owner);
      List<Value> changed = new ArrayList<>();
      int cursor = 0;
      do {
        Patch patch = patches.get(next);
        changed.addAll(old.subList(cursor, patch.offset()));
        changed.addAll(patch.added());
        cursor = patch.offset() + patch.removed();
        next = selected.nextSetBit(next + 1);
      } while (next >= 0 && patches.get(next).owner() == owner);
      changed.addAll(old.subList(cursor, old.size()));
      if (owner == Graph.ROOTS) roots = changed;
      else nodes.set(owner, Graph.rebuild(nodes.get(owner), changed));
    }
    return CanonicalForm.of(new Snapshot(nodes, roots, statics));
  }

  // Keep the traversal tree linear in depth. Render a path only when emitting an edit.
  private record Pair(int source, int donor, int parent, int slot, String step) {}

  private static final class Builder {
    private final Snapshot a;
    private final Snapshot b;
    private final int[] target;
    private final BitSet used = new BitSet();
    private final List<Pair> queue = new ArrayList<>();
    private final List<Patch> patches = new ArrayList<>();

    Builder(Snapshot a, Snapshot b) {
      this.a = a;
      this.b = b;
      target = new int[b.nodes().size()];
      Arrays.fill(target, -1);
      queue.add(new Pair(Graph.ROOTS, Graph.ROOTS, -1, -1, ""));
      queue.add(new Pair(Graph.STATICS, Graph.STATICS, -1, a.roots().size(), ""));
    }

    Difference build() {
      // Finish the bijection before emitting even the first edge: another path can match its
      // target.
      for (int i = 0; i < queue.size(); i++) walk(i, true);
      int fresh = a.nodes().size();
      for (int i = 0; i < target.length; i++) if (target[i] < 0) target[i] = fresh++;
      List<HeapNode> nodes = new ArrayList<>(a.nodes());
      for (int i = 0; i < target.length; i++) {
        if (target[i] >= a.nodes().size()) {
          HeapNode node = b.nodes().get(i);
          nodes.add(Graph.rebuild(node, translate(Snapshot.references(node))));
        }
      }
      for (int i = 0; i < queue.size(); i++) walk(i, false);
      return new Difference(new Snapshot(nodes, a.roots(), a.statics()), patches);
    }

    private List<Value> translate(List<Value> slots) {
      return slots.stream()
          .map(v -> v instanceof Value.Ref ref ? new Value.Ref(target[ref.node()]) : v)
          .toList();
    }

    private String path(Pair pair) {
      ArrayDeque<String> steps = new ArrayDeque<>();
      for (Pair p = pair; p.parent() >= 0; p = queue.get(p.parent())) steps.addFirst(p.step());
      return String.join("", steps);
    }

    private List<Integer> slots(Pair pair) {
      ArrayDeque<Integer> slots = new ArrayDeque<>();
      for (Pair p = pair; ; p = queue.get(p.parent())) {
        if (p.slot() >= 0) slots.addFirst(p.slot());
        if (p.parent() < 0) return List.copyOf(slots);
      }
    }

    private String step(int owner, int slot) {
      if (owner == Graph.STATICS) return Graph.path(a.statics().get(slot));
      return owner == Graph.ROOTS ? Graph.root(slot) : Graph.suffix(a.nodes().get(owner), slot);
    }

    private void match(Value from, Value to, int parent, int slot) {
      if (from instanceof Value.Ref x
          && to instanceof Value.Ref y
          && !used.get(x.node())
          && target[y.node()] < 0
          && Graph.compatible(a.nodes().get(x.node()), b.nodes().get(y.node()))) {
        used.set(x.node());
        target[y.node()] = x.node();
        queue.add(
            new Pair(x.node(), y.node(), parent, slot, step(queue.get(parent).source(), slot)));
      }
    }

    private void walkStatics(int index, boolean matching) {
      int i = 0;
      int j = 0;
      while (i < a.statics().size() || j < b.statics().size()) {
        int order = Graph.compareFields(a, i, b, j);
        if (matching) {
          if (order == 0) match(a.statics().get(i).value(), b.statics().get(j).value(), index, i);
        } else {
          Snapshot.StaticField field = order > 0 ? b.statics().get(j) : a.statics().get(i);
          List<Value> from = order > 0 ? List.of() : List.of(a.statics().get(i).value());
          List<Value> to = order < 0 ? List.of() : translate(List.of(b.statics().get(j).value()));
          if (!from.equals(to)) {
            String location = Graph.path(field);
            Edit edit =
                order == 0
                    ? valueEdit(location, from.get(0), to.get(0))
                    : new Edit.StaticField(
                        location,
                        field.declaringClass(),
                        field.name(),
                        from.stream().findFirst(),
                        to.stream().findFirst());
            patches.add(
                new Patch(Graph.STATICS, slots(queue.get(index)), i, from.size(), to, edit));
          }
        }
        if (order <= 0) i++;
        if (order >= 0) j++;
      }
    }

    private void walk(int index, boolean matching) {
      Pair pair = queue.get(index);
      int owner = pair.source();
      if (owner == Graph.STATICS) {
        walkStatics(index, matching);
        return;
      }
      if (owner != Graph.ROOTS
          && a.nodes().get(owner) instanceof HeapNode.Text x
          && b.nodes().get(pair.donor()) instanceof HeapNode.Text y) {
        if (!matching && !x.equals(y))
          patches.add(
              new Patch(
                  owner,
                  slots(pair),
                  0,
                  0,
                  List.of(),
                  new Edit.Text(path(pair), x.value(), y.value())));
        return;
      }
      List<Value> left = Graph.slots(a, owner);
      List<Value> right = Graph.slots(b, pair.donor());
      int width = owner != Graph.ROOTS && a.nodes().get(owner) instanceof HeapNode.Hashed ? 2 : 1;
      int common = Math.min(left.size(), right.size());
      // Preserve an equal suffix across a middle insertion or deletion. Other changes align by
      // position.
      int cut = common;
      if (left.size() != right.size()) {
        while (cut > 0
            && left.subList(left.size() - common + cut - width, left.size() - common + cut)
                .equals(
                    right.subList(
                        right.size() - common + cut - width, right.size() - common + cut)))
          cut -= width;
      }
      int i = 0;
      int j = 0;
      while (i < left.size() || j < right.size()) {
        boolean insert = i == cut && j < cut + right.size() - common;
        boolean remove = j == cut && i < cut + left.size() - common;
        List<Value> from = insert ? List.of() : left.subList(i, i + width);
        List<Value> to = remove ? List.of() : right.subList(j, j + width);
        if (matching) {
          if (!insert && !remove) {
            for (int k = 0; k < width; k++) match(from.get(k), to.get(k), index, i + k);
          }
        } else {
          List<Value> added = translate(to);
          if (!from.equals(added)) {
            Edit edit = describe(pair, insert ? j : i, from, added);
            patches.add(new Patch(owner, slots(pair), i, from.size(), added, edit));
          }
        }
        i += from.size();
        j += to.size();
      }
    }

    private Edit describe(Pair pair, int slot, List<Value> from, List<Value> added) {
      int owner = pair.source();
      if (owner != Graph.ROOTS && a.nodes().get(owner) instanceof HeapNode.Hashed)
        return new Edit.Entry(path(pair) + "[" + (slot / 2) + "]", entry(from), entry(added));
      String location = path(pair) + step(owner, slot);
      if (from.isEmpty()
          || added.isEmpty()
          || (owner != Graph.ROOTS && a.nodes().get(owner) instanceof HeapNode.Array))
        return new Edit.Element(location, from.stream().findFirst(), added.stream().findFirst());
      return valueEdit(location, from.get(0), added.get(0));
    }

    private static Optional<HeapNode.Entry> entry(List<Value> slots) {
      return slots.isEmpty()
          ? Optional.empty()
          : Optional.of(new HeapNode.Entry(slots.get(0), slots.get(1)));
    }

    private Edit valueEdit(String path, Value from, Value to) {
      if (from instanceof Value.Primitive x && to instanceof Value.Primitive y)
        return new Edit.Primitive(path, x, y);
      Edit.Action action = Edit.Action.REPLACE_SUBGRAPH;
      if (to instanceof Value.Null) action = Edit.Action.CLEAR;
      else if (from instanceof Value.Null) action = Edit.Action.SET;
      else if (to instanceof Value.Ref ref && ref.node() < a.nodes().size())
        action = Edit.Action.RETARGET;
      return new Edit.Reference(path, action, from, to);
    }
  }
}
