package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.evidence.Rules.Seen;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Writes evidence in the terms of the proven model. The static fields become one more argument, an
 * object that holds them, placed after the call's own objects. What the model treats as opaque is
 * numbered by first use. Label 0 is reserved for objects that could not be saved.
 */
final class ModelNotation {
  private final Map<Object, Integer> numbers = new HashMap<>();
  private final Map<Long, CallRecord> calls = new HashMap<>();

  ModelNotation(List<CallRecord> calls) {
    calls.forEach(call -> this.calls.put(call.id(), call));
  }

  String write(Claim stated, List<Seen> trials) {
    Claim claim = stated instanceof Claim.WithGaps declared ? declared.claim() : stated;
    Stream<String> forms =
        claim instanceof Claim.Reverses c
            ? trials.stream().map(t -> reverses(c, behaviour(t))).distinct()
            : Stream.of(simple(claim));
    return "{\"gaps\":%s,\"claims\":[%s],\"trials\":%s}"
        .formatted(
            claim != stated, forms.collect(Collectors.joining(",")), list(trials, this::trial));
  }

  private String simple(Claim claim) {
    if (claim instanceof Claim.Reproduces c)
      return node("Reproduces", "v", c.version(), "k", call(c.call()));
    if (claim instanceof Claim.Flips c)
      return node("Flips", "v", c.version(), "c", change(c.change()));
    if (claim instanceof Claim.FlipsMinimally c)
      return node("FlipsMinimally", "v", c.version(), "c", change(c.change()));
    Claim.ChangesExactly c = (Claim.ChangesExactly) claim;
    return node(
        "ChangesExactly",
        "old",
        c.from(),
        "new",
        c.to(),
        "calls",
        list(c.calls(), this::call),
        "marks",
        list(c.calls(), id -> String.valueOf(c.changed().contains(id))));
  }

  private String reverses(Claim.Reverses claim, String behaviour) {
    Change change = claim.change();
    return node(
        "Reverses",
        "v",
        claim.version(),
        "k",
        call(change.call()),
        "e",
        edit(change.edits().get(0), change),
        "other",
        call(claim.other()),
        "b",
        behaviour);
  }

  private String trial(Seen trial) {
    return node(
        "Trial",
        "v",
        trial.version(),
        "call",
        call(trial.call()),
        "state",
        graph(trial.state()),
        "seen",
        behaviour(trial),
        "class",
        node(
            switch (trial.verdict()) {
              case HIT -> "Hit";
              case MISS -> "Miss";
              case NOT_COMPARABLE -> "Unclear";
            }));
  }

  private String behaviour(Seen trial) {
    return node(
        "Behaviour",
        "crossings",
        crossings(trial.call()),
        "end",
        end(trial.behaviour().outcome()),
        "after",
        graph(trial.behaviour().after()));
  }

  private String call(long id) {
    CallRecord call = Objects.requireNonNull(calls.get(id));
    Behaviour recorded = Behaviour.recorded(call);
    return node(
        "Record",
        "method",
        number(call.method()),
        "before",
        graph(CanonicalForm.of(call.before())),
        "crossings",
        crossings(id),
        "end",
        end(recorded.outcome()),
        "after",
        graph(recorded.after()));
  }

  /** One crossing that carries the call's identity, which the model does not have. */
  private String crossings(long id) {
    String nothing = node("Graph", "nodes", "[]", "roots", "[]");
    String reply = node("Reply", "ok", "true", "code", 0, "data", "[]");
    return "[" + node("Crossing", "op", number(id), "sent", nothing, "reply", reply) + "]";
  }

  private String end(Outcome outcome) {
    if (outcome instanceof Outcome.Returned r) return node("Gave", "result", plain(r.result()));
    if (outcome instanceof Outcome.Threw t) return node("Raised", "thrown", plain(t.throwable()));
    return node("CutShort");
  }

  private String change(Change change) {
    int own = own(change);
    List<HeapNode> nodes = change.joint().nodes();
    return node(
        "Change",
        "call",
        call(change.call()),
        "imported",
        list(nodes.subList(own, nodes.size()), n -> object(n, own)),
        "edits",
        list(change.edits(), e -> edit(e, change)));
  }

  private int own(Change change) {
    return CanonicalForm.of(Objects.requireNonNull(calls.get(change.call())).before())
        .nodes()
        .size();
  }

  private String edit(Edit edit, Change change) {
    if (edit instanceof Edit.Text text)
      return node(
          "Relabel",
          "owner",
          text.owner().toString(),
          "was",
          number(new HeapNode.Text(text.old())),
          "now",
          number(new HeapNode.Text(text.now())));
    Edit.Splice splice = (Edit.Splice) edit;
    int own = own(change);
    return node(
        "Splice",
        "owner",
        splice.owner().toString(),
        "at",
        splice.at(),
        "old",
        list(splice.old(), v -> value(v, own)),
        "new",
        list(splice.now(), v -> value(v, own)));
  }

  private String plain(Snapshot snapshot) {
    int size = snapshot.nodes().size();
    return node(
        "Graph",
        "nodes",
        list(snapshot.nodes(), n -> object(n, size)),
        "roots",
        list(snapshot.roots(), v -> value(v, size)));
  }

  private String graph(Snapshot snapshot) {
    int size = snapshot.nodes().size();
    List<Snapshot.StaticField> statics = snapshot.statics();
    String holder =
        node(
            "Node",
            "label",
            number(statics.stream().map(f -> f.declaringClass() + "::" + f.name()).toList()),
            "values",
            list(statics, f -> value(f.value(), size)));
    return node(
        "Graph",
        "nodes",
        join(snapshot.nodes().stream().map(n -> object(n, size)), holder),
        "roots",
        join(snapshot.roots().stream().map(v -> value(v, size)), node("Ref", "node", size)));
  }

  private String object(HeapNode object, int own) {
    int label = object instanceof HeapNode.Opaque ? 0 : number(State.header(object));
    return node(
        "Node", "label", label, "values", list(Snapshot.references(object), v -> value(v, own)));
  }

  /** Imported objects follow the holder of the static fields. */
  private String value(Value value, int own) {
    if (value instanceof Value.Ref ref)
      return node("Ref", "node", ref.node() < own ? ref.node() : ref.node() + 1);
    return value instanceof Value.Null ? node("Null") : node("Prim", "code", number(value));
  }

  private int number(Object thing) {
    return numbers.computeIfAbsent(thing, added -> numbers.size() + 1);
  }

  private static <T> String list(List<T> items, Function<T, String> write) {
    return items.stream().map(write).collect(Collectors.joining(",", "[", "]"));
  }

  private static String join(Stream<String> items, String last) {
    return Stream.concat(items, Stream.of(last)).collect(Collectors.joining(",", "[", "]"));
  }

  private static String node(String constructor, Object... fields) {
    return IntStream.range(0, fields.length / 2)
        .mapToObj(i -> ",\"" + fields[2 * i] + "\":" + fields[2 * i + 1])
        .collect(Collectors.joining("", "{\"$\":\"" + constructor + "\"", "}"));
  }
}
