package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.stream.Stream;

/** One intervention per neighbour. An observed value does not imply a reachable combination. */
public final class Neighbours {
  public record Neighbour(Origin origin, OptionalLong donorId, Edit edit, Snapshot before) {}

  private record Observed(CallRecord call, int index, Edit edit) {}

  private record Mutation(int owner, int slot, List<Value> replacement, String text, int rank) {}

  private Neighbours() {}

  /**
   * Prefer observed scalar edits, then other observed slots. Break ties with the seed. For invented
   * values try adjacent numbers and short string edits before boundaries and nulls.
   */
  public static Stream<Neighbour> generate(
      CallRecord source, Iterable<CallRecord> recording, long seed) {
    Snapshot base = CanonicalForm.of(source.before());
    Random random = new Random(seed);
    List<Observed> seen = new ArrayList<>();
    Map<Edit, Observed> observed = new LinkedHashMap<>();
    for (CallRecord call : recording) {
      if (call.id() == source.id()
          || !call.method().equals(source.method())
          || !Donors.complete(call)) continue;
      Difference plan = Difference.between(base, call.before());
      for (int i = 0; i < plan.edits().size(); i++) {
        Edit edit = plan.edits().get(i);
        // Changing recording coverage is not a state intervention.
        if (edit instanceof Edit.StaticField || plan.editsLambda(plan.sites().get(i).owner()))
          continue;
        Observed observation = new Observed(call, i, edit);
        // Equal reference numbers in different plans can name different imports.
        if (importsNode(edit, base.nodes().size())) seen.add(observation);
        else observed.putIfAbsent(edit, observation);
      }
    }
    seen.addAll(observed.values());
    Collections.shuffle(seen, random);
    seen.sort(Comparator.comparingInt(o -> rank(o.edit())));
    Stream<Neighbour> recorded =
        seen.stream()
            .map(
                o -> {
                  Difference plan = Difference.between(base, o.call().before());
                  return new Neighbour(
                      Origin.OBSERVED_VALUE,
                      OptionalLong.of(o.call().id()),
                      o.edit(),
                      plan.apply(List.of(o.index())));
                });
    List<Mutation> choices = invent(base);
    Collections.shuffle(choices, random);
    choices.sort(Comparator.comparingInt(Mutation::rank));
    Stream<Neighbour> invented =
        choices.stream().map(m -> apply(base, m)).filter(n -> !observed.containsKey(n.edit()));
    return Stream.concat(recorded, invented);
  }

  private static boolean importsNode(Edit edit, int size) {
    if (edit instanceof Edit.Reference r) return imported(r.to(), size);
    if (edit instanceof Edit.Element e) return e.to().filter(v -> imported(v, size)).isPresent();
    if (edit instanceof Edit.Entry e)
      return e.to().filter(v -> imported(v.key(), size) || imported(v.value(), size)).isPresent();
    return false;
  }

  private static boolean imported(Value v, int size) {
    return v instanceof Value.Ref r && r.node() >= size;
  }

  private static int rank(Edit edit) {
    if (edit instanceof Edit.Primitive x)
      return Math.abs((double) x.to().bits() - x.from().bits()) <= 1 ? 0 : 1;
    if (edit instanceof Edit.Text) return 1;
    if (edit instanceof Edit.Element e
        && e.to().orElse(new Value.Null()) instanceof Value.Primitive) return 1;
    return 2;
  }

  private static List<Mutation> invent(Snapshot base) {
    List<Mutation> choices = new ArrayList<>();
    for (int owner = Graph.STATICS; owner < base.nodes().size(); owner++) {
      if (owner >= 0 && base.nodes().get(owner) instanceof HeapNode.Lambda) continue;
      List<Value> slots = Graph.slots(base, owner);
      for (int i = 0; i < slots.size(); i++) {
        Value old = slots.get(i);
        if (old instanceof Value.Primitive p) {
          List<Value> next = numbers(p);
          for (int k = 0; k < next.size(); k++) {
            Value v = next.get(k);
            if (!v.equals(old) && next.indexOf(v) == k)
              choices.add(new Mutation(owner, i, List.of(v), "", k < 2 ? 0 : 1));
          }
        } else if (old instanceof Value.Ref && !(owner == Graph.ROOTS && i == 0)) {
          choices.add(new Mutation(owner, i, List.of(new Value.Null()), "", 2));
        }
      }
      if (owner < 0) continue;
      HeapNode node = base.nodes().get(owner);
      if (node instanceof HeapNode.Text text) {
        String value = text.value();
        String shorter =
            value.isEmpty()
                ? "a"
                : value.substring(0, value.offsetByCodePoints(value.length(), -1));
        choices.add(new Mutation(owner, -1, List.of(), shorter, 0));
        if (!shorter.isEmpty() && !value.isEmpty())
          choices.add(new Mutation(owner, -1, List.of(), "", 1));
      }
      if (slots.isEmpty() && node instanceof HeapNode.Array array) {
        choices.add(new Mutation(owner, 0, List.of(defaultElement(array.type())), "", 1));
      }
      if (!slots.isEmpty() && (node instanceof HeapNode.Array || node instanceof HeapNode.Hashed)) {
        choices.add(
            new Mutation(
                owner, slots.size() - (node instanceof HeapNode.Array ? 1 : 2), List.of(), "", 1));
      }
    }
    return choices;
  }

  private static Value defaultElement(String type) {
    return switch (type) {
      case "[I" -> new Value.Primitive(PrimitiveType.INT, 0);
      case "[J" -> new Value.Primitive(PrimitiveType.LONG, 0);
      case "[C" -> new Value.Primitive(PrimitiveType.CHAR, 0);
      case "[B" -> new Value.Primitive(PrimitiveType.BYTE, 0);
      case "[S" -> new Value.Primitive(PrimitiveType.SHORT, 0);
      case "[Z" -> new Value.Primitive(PrimitiveType.BOOLEAN, 0);
      case "[F" -> new Value.Primitive(PrimitiveType.FLOAT, 0);
      case "[D" -> new Value.Primitive(PrimitiveType.DOUBLE, 0);
      default -> new Value.Null();
    };
  }

  private static List<Value> numbers(Value.Primitive p) {
    long n = p.bits();
    long[] values =
        switch (p.type()) {
          case BOOLEAN -> new long[] {n == 0 ? 1 : 0};
          case BYTE -> new long[] {(byte) (n - 1), (byte) (n + 1), 0, 1, -1};
          case SHORT -> new long[] {(short) (n - 1), (short) (n + 1), 0, 1, -1};
          case CHAR -> new long[] {(char) (n - 1), (char) (n + 1), 0, ' '};
          case INT -> new long[] {(int) (n - 1), (int) (n + 1), 0, 1, -1};
          case LONG -> new long[] {n - 1, n + 1, 0, 1, -1};
          case FLOAT -> {
            float f = Float.intBitsToFloat((int) n);
            yield new long[] {
              Float.floatToIntBits(Math.nextDown(f)),
              Float.floatToIntBits(Math.nextUp(f)),
              0,
              Float.floatToIntBits(1)
            };
          }
          case DOUBLE -> {
            double d = Double.longBitsToDouble(n);
            yield new long[] {
              Double.doubleToLongBits(Math.nextDown(d)),
              Double.doubleToLongBits(Math.nextUp(d)),
              0,
              Double.doubleToLongBits(1)
            };
          }
        };
    List<Value> result = new ArrayList<>();
    for (long v : values) result.add(new Value.Primitive(p.type(), v));
    return result;
  }

  private static Neighbour apply(Snapshot base, Mutation m) {
    List<HeapNode> nodes = new ArrayList<>(base.nodes());
    List<Value> roots = base.roots();
    List<Snapshot.StaticField> statics = new ArrayList<>(base.statics());
    if (m.slot() < 0) nodes.set(m.owner(), new HeapNode.Text(m.text()));
    else {
      List<Value> slots = new ArrayList<>(Graph.slots(base, m.owner()));
      if (m.replacement().isEmpty()) slots.subList(m.slot(), slots.size()).clear();
      else if (slots.isEmpty()) slots.addAll(m.replacement());
      else slots.set(m.slot(), m.replacement().get(0));
      if (m.owner() == Graph.ROOTS) roots = slots;
      else if (m.owner() == Graph.STATICS)
        statics.set(m.slot(), Graph.withValue(statics.get(m.slot()), slots.get(m.slot())));
      else nodes.set(m.owner(), Graph.rebuild(nodes.get(m.owner()), slots));
    }
    Snapshot changed = CanonicalForm.of(new Snapshot(nodes, roots, statics));
    Difference plan = Difference.between(base, changed);
    return new Neighbour(Origin.INVENTED, OptionalLong.empty(), plan.edits().get(0), changed);
  }
}
