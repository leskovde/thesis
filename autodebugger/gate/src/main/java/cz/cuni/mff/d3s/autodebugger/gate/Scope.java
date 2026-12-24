package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.replay.Writes;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/** Remove only the named edges, then compare everything still reachable, including aliases. */
public record Scope(List<String> paths) {
  public Scope {
    paths = paths.stream().distinct().sorted().toList();
    if (paths.isEmpty())
      throw new IllegalArgumentException("A permission must name what may change");
    for (String path : paths)
      if (path.length() > 512
          || !path.matches(
              "outcome|(?:outcome/(?:return|throw)|(?:after|writes)/(?:receiver|arg\\[[0-9]+\\]|static\\[[^\\]]+::[^\\]]+\\]))(?:\\.[\\p{javaJavaIdentifierPart}]+|\\[[0-9]+\\])*"))
        throw new IllegalArgumentException("Unsupported permission path " + path);
  }

  public boolean sameElsewhere(Outcome old, Snapshot left, Outcome proposed, Snapshot right) {
    if (!left.equals(right) && !project(left, "after/").equals(project(right, "after/")))
      return false;
    if (paths.contains("outcome") || old.equals(proposed)) return true;
    if (old instanceof Outcome.Returned a && proposed instanceof Outcome.Returned b)
      return project(a.result(), "outcome/return").equals(project(b.result(), "outcome/return"));
    if (old instanceof Outcome.Threw a && proposed instanceof Outcome.Threw b)
      return a.type().equals(b.type())
          && project(a.throwable(), "outcome/throw")
              .equals(project(b.throwable(), "outcome/throw"));
    return false;
  }

  /** An output can only be named as a whole. */
  public boolean sameWritesElsewhere(Writes old, Writes proposed) {
    return Writes.differences(old, proposed).stream().allMatch(d -> paths.contains(d.path()));
  }

  private Snapshot project(Snapshot source, String prefix) {
    var nodes = new ArrayList<>(source.nodes());
    var roots = new ArrayList<>(source.roots());
    var statics = new ArrayList<>(source.statics());
    int[] references = new int[nodes.size()];
    for (var r : roots) count(r, references);
    for (var s : statics) count(s.value(), references);
    for (var n : nodes) for (var v : Snapshot.references(n)) count(v, references);
    for (int i = 0; i < roots.size(); i++) {
      String path =
          prefix.equals("after/")
              ? prefix + (i == 0 ? "receiver" : "arg[" + (i - 1) + "]")
              : prefix;
      roots.set(i, mask(nodes, references, roots.get(i), path));
    }
    for (int i = 0; i < statics.size(); i++) {
      var s = statics.get(i);
      String path = prefix + "static[" + s.declaringClass() + "::" + s.name() + "]";
      statics.set(
          i,
          new Snapshot.StaticField(
              s.declaringClass(), s.name(), mask(nodes, references, s.value(), path)));
    }
    return CanonicalForm.of(new Snapshot(nodes, roots, statics));
  }

  private static void count(Value value, int[] refs) {
    if (value instanceof Value.Ref ref) refs[ref.node()]++;
  }

  private Value mask(List<HeapNode> nodes, int[] refs, Value value, String path) {
    if (paths.contains(path)) return new Value.Null();
    if (!(value instanceof Value.Ref ref)
        || paths.stream().noneMatch(p -> p.startsWith(path + ".") || p.startsWith(path + "[")))
      return value;
    // Masking a field of an aliased object would also hide the change through another path.
    if (refs[ref.node()] != 1) return value;
    HeapNode node = nodes.get(ref.node());
    if (node instanceof HeapNode.Instance obj) {
      Set<String> names = new HashSet<>();
      for (var field : obj.fields()) if (!names.add(field.name())) return value;
      List<HeapNode.Field> fields = new ArrayList<>();
      for (var field : obj.fields())
        fields.add(
            new HeapNode.Field(
                field.declaringClass(),
                field.name(),
                mask(nodes, refs, field.value(), path + "." + field.name())));
      nodes.set(ref.node(), new HeapNode.Instance(obj.type(), fields));
    } else if (node instanceof HeapNode.Array array) {
      List<Value> elements = new ArrayList<>();
      for (int i = 0; i < array.elements().size(); i++)
        elements.add(mask(nodes, refs, array.elements().get(i), path + "[" + i + "]"));
      nodes.set(ref.node(), new HeapNode.Array(array.type(), elements));
    }
    return value;
  }
}
