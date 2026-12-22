package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/**
 * Boxed numbers. Java promises that boxing a small number gives the same object every time, so a
 * number that the call boxes is often an object that the state already holds. A fresh copy would
 * not be that object.
 *
 * <p>Recordings do not say whether a box came from boxing or from a constructor, as {@code new
 * Integer(1)} does. Where that can matter, there is no verdict.
 */
final class Boxes {
  private static final Set<String> TYPES =
      Set.of(
          "java.lang.Boolean",
          "java.lang.Byte",
          "java.lang.Character",
          "java.lang.Short",
          "java.lang.Integer",
          "java.lang.Long",
          "java.lang.Float",
          "java.lang.Double");

  private Boxes() {}

  /**
   * The nodes of boxes that Java shares. At most one box of a value can be the shared one. If there
   * are two, nobody knows which, so neither is listed, and {@code doubtful} gets the second.
   */
  static BitSet shared(List<HeapNode> nodes, BitSet doubtful) {
    Map<HeapNode, Integer> seen = new HashMap<>();
    BitSet shared = new BitSet();
    for (int i = 0; i < nodes.size(); i++) {
      HeapNode node = nodes.get(i);
      if (!isShared(node)) continue;
      Integer other = seen.putIfAbsent(node, i);
      if (other == null) shared.set(i);
      else {
        shared.clear(other);
        doubtful.set(i);
      }
    }
    return shared;
  }

  static boolean isShared(HeapNode node) {
    if (!isBox(node)) return false;
    long value = content(node).bits();
    return switch (content(node).type()) {
      case BOOLEAN -> true;
      case CHAR -> value <= 127;
      case FLOAT, DOUBLE -> false;
      default -> -128 <= value && value <= 127;
    };
  }

  /** What boxing the same value gives. */
  static Object value(HeapNode node) {
    return Scalars.decode(content(node));
  }

  /**
   * The graph as if equal boxes and equal strings were one object. A literal is shared by all code
   * that has it, too, and a recording does not tell it from another string.
   */
  static Snapshot merged(Snapshot graph) {
    Map<HeapNode, Integer> first = new HashMap<>();
    int[] target = new int[graph.nodes().size()];
    for (int i = 0; i < target.length; i++) {
      HeapNode node = graph.nodes().get(i);
      Integer other = first.putIfAbsent(node, i);
      boolean isValue = isBox(node) || node instanceof HeapNode.Text;
      target[i] = other != null && isValue ? other : i;
    }
    List<HeapNode> nodes = new ArrayList<>();
    for (HeapNode node : graph.nodes())
      nodes.add(Canonical.holding(node, moved(Snapshot.references(node), target)));
    List<Snapshot.StaticField> statics = new ArrayList<>();
    for (var field : graph.statics())
      statics.add(
          new Snapshot.StaticField(
              field.declaringClass(), field.name(), moved(field.value(), target)));
    return new Snapshot(nodes, moved(graph.roots(), target), statics);
  }

  private static List<Value> moved(List<Value> values, int[] target) {
    return values.stream().map(value -> moved(value, target)).toList();
  }

  private static Value moved(Value value, int[] target) {
    return value instanceof Value.Ref ref ? new Value.Ref(target[ref.node()]) : value;
  }

  private static boolean isBox(HeapNode node) {
    return node instanceof HeapNode.Instance instance
        && TYPES.contains(node.type())
        && instance.fields().size() == 1
        && instance.fields().get(0).value() instanceof Value.Primitive;
  }

  private static Value.Primitive content(HeapNode box) {
    return (Value.Primitive) ((HeapNode.Instance) box).fields().get(0).value();
  }
}
