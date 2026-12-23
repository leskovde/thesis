package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;

/** Applies edits to a snapshot. Every place is looked up in the unedited one. */
final class State {
  private static final int ROOTS = -1;
  private static final int STATICS = -2;
  private static final int NOWHERE = -3;
  private static final Value BLANK = new Value.Null();

  private final Snapshot base;

  State(Snapshot base) {
    this.base = base;
  }

  /** Later edits are written first, so that they do not move the slots of earlier ones. */
  Snapshot after(List<Edit> edits) {
    List<HeapNode> nodes = new ArrayList<>(base.nodes());
    List<Value> roots = new ArrayList<>(base.roots());
    List<Value> statics = new ArrayList<>(slots(STATICS));
    for (int i = edits.size() - 1; i >= 0; i--) {
      Edit edit = edits.get(i);
      int owner = owner(edit.owner());
      if (edit instanceof Edit.Splice splice) {
        if (owner == ROOTS) write(roots, splice);
        else if (owner == STATICS) write(statics, splice);
        else {
          List<Value> values = new ArrayList<>(Snapshot.references(nodes.get(owner)));
          write(values, splice);
          nodes.set(owner, withValues(nodes.get(owner), values));
        }
      } else {
        nodes.set(owner, new HeapNode.Text(((Edit.Text) edit).now()));
      }
    }
    List<Snapshot.StaticField> fields = new ArrayList<>();
    for (int i = 0; i < statics.size(); i++)
      fields.add(named(base.statics().get(i), statics.get(i)));
    return CanonicalForm.of(new Snapshot(nodes, roots, fields));
  }

  private static void write(List<Value> values, Edit.Splice splice) {
    List<Value> replaced = values.subList(splice.at(), splice.at() + splice.old().size());
    replaced.clear();
    replaced.addAll(splice.now());
  }

  /** Every edit replaces what is there by something else, in ascending order. */
  boolean fits(List<Edit> edits) {
    for (int i = 0; i < edits.size(); i++) {
      Edit edit = edits.get(i);
      int owner = owner(edit.owner());
      if (owner == NOWHERE || !fits(owner, edit)) return false;
      for (Edit later : edits.subList(i + 1, edits.size()))
        if (owner(later.owner()) == owner && start(later) < end(edit)) return false;
    }
    return true;
  }

  private boolean fits(int owner, Edit edit) {
    if (edit instanceof Edit.Text text) {
      return owner >= 0
          && base.nodes().get(owner).equals(new HeapNode.Text(text.old()))
          && !text.now().equals(text.old());
    }
    Edit.Splice splice = (Edit.Splice) edit;
    List<Value> values = slots(owner);
    return splice.at() >= 0
        && splice.old().size() <= values.size() - splice.at()
        && values.subList(splice.at(), end(edit)).equals(splice.old())
        && !splice.old().equals(splice.now())
        && (owner != ROOTS || splice.old().size() == splice.now().size())
        && splice.now().stream()
            .allMatch(v -> !(v instanceof Value.Ref ref) || ref.node() < base.nodes().size());
  }

  /** Whether an edit changes what a lambda captured. Nobody has said yet what that would mean. */
  boolean changesLambda(List<Edit> edits) {
    return edits.stream()
        .map(edit -> owner(edit.owner()))
        .anyMatch(owner -> owner >= 0 && base.nodes().get(owner) instanceof HeapNode.Lambda);
  }

  /** The model has no types. This refuses edits that no Java object could take. */
  boolean keepsShapes(List<Edit> edits) {
    return edits.stream()
        .allMatch(edit -> !(edit instanceof Edit.Splice s) || keepsShape(owner(edit.owner()), s));
  }

  /** Only arrays and maps can grow, maps by whole entries, and a slot keeps its primitive type. */
  private boolean keepsShape(int owner, Edit.Splice splice) {
    List<Value> old = splice.old();
    List<Value> now = splice.now();
    HeapNode node = owner >= 0 ? base.nodes().get(owner) : null;
    if (node instanceof HeapNode.Hashed)
      return splice.at() % 2 == 0 && old.size() % 2 == 0 && now.size() % 2 == 0;
    if (old.size() != now.size()) return node instanceof HeapNode.Array;
    for (int i = 0; i < old.size(); i++)
      if (!kind(old.get(i)).equals(kind(now.get(i)))) return false;
    return true;
  }

  private static String kind(Value value) {
    return value instanceof Value.Primitive number ? number.type().name() : "reference";
  }

  private static int start(Edit edit) {
    return edit instanceof Edit.Splice splice ? splice.at() : 0;
  }

  private static int end(Edit edit) {
    return edit instanceof Edit.Splice splice ? splice.at() + splice.old().size() : 1;
  }

  private int owner(List<Integer> path) {
    int owner = ROOTS;
    for (int slot : path) {
      if (owner == ROOTS && slot == base.roots().size()) {
        owner = STATICS;
      } else {
        List<Value> values = slots(owner);
        if (slot < 0 || slot >= values.size() || !(values.get(slot) instanceof Value.Ref ref))
          return NOWHERE;
        owner = ref.node();
      }
    }
    return owner;
  }

  private List<Value> slots(int owner) {
    if (owner == ROOTS) return base.roots();
    if (owner == STATICS) return base.statics().stream().map(Snapshot.StaticField::value).toList();
    return Snapshot.references(base.nodes().get(owner));
  }

  /** The types of the objects on a path, with their field names. */
  List<Object> way(List<Integer> path) {
    List<Object> types = new ArrayList<>();
    for (int i = 1; i <= path.size(); i++) {
      int owner = owner(path.subList(0, i));
      if (owner >= 0) types.add(header(base.nodes().get(owner)));
      else if (owner == STATICS)
        types.add(base.statics().stream().map(f -> named(f, BLANK)).toList());
      else types.add("nowhere");
    }
    return types;
  }

  private static Snapshot.StaticField named(Snapshot.StaticField field, Value value) {
    return new Snapshot.StaticField(field.declaringClass(), field.name(), value);
  }

  /** A node without its values. */
  static HeapNode header(HeapNode node) {
    if (node instanceof HeapNode.Array || node instanceof HeapNode.Hashed)
      return withValues(node, List.of());
    return withValues(node, Snapshot.references(node).stream().map(v -> BLANK).toList());
  }

  private static HeapNode withValues(HeapNode node, List<Value> values) {
    if (node instanceof HeapNode.Array array) return new HeapNode.Array(array.type(), values);
    if (node instanceof HeapNode.Instance object) {
      List<HeapNode.Field> fields = new ArrayList<>();
      for (int i = 0; i < values.size(); i++) {
        HeapNode.Field field = object.fields().get(i);
        fields.add(new HeapNode.Field(field.declaringClass(), field.name(), values.get(i)));
      }
      return new HeapNode.Instance(object.type(), fields);
    }
    if (node instanceof HeapNode.Hashed map) {
      List<HeapNode.Entry> entries = new ArrayList<>();
      for (int i = 0; i < values.size(); i += 2)
        entries.add(new HeapNode.Entry(values.get(i), values.get(i + 1)));
      return new HeapNode.Hashed(map.type(), entries);
    }
    if (node instanceof HeapNode.Lambda lambda)
      return new HeapNode.Lambda(
          lambda.createdIn(), lambda.interfaces(), lambda.implementation(), values);
    return node;
  }
}
