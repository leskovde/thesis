package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import java.util.function.IntFunction;
import org.jspecify.annotations.Nullable;

final class Compare {
  private Compare() {}

  static Snapshot state(Outcome outcome) {
    if (outcome instanceof Outcome.Returned r) return r.result();
    if (outcome instanceof Outcome.Threw t) return t.throwable();
    throw new IllegalArgumentException("Unfinished outcome");
  }

  static Verdict judge(CallRecord expected, Observation.Observed observed) {
    Outcome actual = observed.outcome();
    Snapshot after = observed.after();
    var other = otherEnd(expected.outcome(), actual);
    if (other.isPresent()) return other.get();
    Snapshot result = state(expected.outcome());
    Snapshot seen = state(actual);
    boolean sameResult = Canonical.equivalent(result, seen);
    if (sameResult && Canonical.equivalent(expected.after(), after))
      return new Verdict.Reproduced(observed.gaps());
    // The call cannot have changed what only an unread lambda leads to. Another thread can.
    UnreadLambdas unread = observed.unread();
    var results = UnreadLambdas.without(result, seen, unread.outcome());
    var states = UnreadLambdas.without(expected.after(), after, unread.after());
    result = results.expected();
    seen = results.actual();
    sameResult = Canonical.equivalent(result, seen);
    if (sameResult && Canonical.equivalent(states.expected(), states.actual()))
      return new Verdict.Reproduced(observed.gaps().and(unread.lambdas()));
    return difference(expected.outcome(), results, states);
  }

  /** The same, but another thread's changes behind unread lambdas count too. */
  static Verdict entirely(CallRecord expected, Observation.Observed observed) {
    var other = otherEnd(expected.outcome(), observed.outcome());
    if (other.isPresent()) return other.get();
    var results = new UnreadLambdas.Pair(state(expected.outcome()), state(observed.outcome()));
    var states = new UnreadLambdas.Pair(expected.after(), observed.after());
    if (Canonical.equivalent(results.expected(), results.actual())
        && Canonical.equivalent(states.expected(), states.actual()))
      return new Verdict.Reproduced(observed.gaps());
    return difference(expected.outcome(), results, states);
  }

  /**
   * Compares two versions that started from one recorded state. No other thread is there to blame,
   * so nothing is left out: what unread lambdas captured, and which unsaved object is where.
   */
  static Verdict versions(Observation.Observed old, Observation.Observed next) {
    Observation.Observed left = old.named();
    Observation.Observed right = next.named();
    var other = otherEnd(left.outcome(), right.outcome());
    if (other.isPresent()) return other.get();
    var results = new UnreadLambdas.Pair(state(left.outcome()), state(right.outcome()));
    var states = new UnreadLambdas.Pair(left.after(), right.after());
    if (Canonical.equivalent(results.expected(), results.actual())
        && Canonical.equivalent(states.expected(), states.actual())
        && old.writes().equals(next.writes())) return new Verdict.Reproduced(right.gaps());
    // Each replay may have picked its own lambda or unsaved object from a set.
    var doubt = old.unsaved().doubt().or(() -> next.unsaved().doubt());
    if (doubt.isPresent()) return new Verdict.NotComparable(doubt.get());
    if (Canonical.equivalent(results.expected(), results.actual())
        && Canonical.equivalent(states.expected(), states.actual()))
      return Writes.compare(old.writes(), next.writes()).orElseThrow();
    return difference(left.outcome(), results, states);
  }

  private static Optional<Verdict> otherEnd(Outcome expected, Outcome actual) {
    if (actual.getClass() != expected.getClass())
      return Optional.of(new Verdict.Diverged("outcome"));
    if (actual instanceof Outcome.Threw a
        && expected instanceof Outcome.Threw e
        && !a.type().equals(e.type())) return Optional.of(new Verdict.Diverged("outcome/type"));
    return Optional.empty();
  }

  private static Verdict difference(
      Outcome outcome, UnreadLambdas.Pair results, UnreadLambdas.Pair states) {
    String path = outcome instanceof Outcome.Threw ? "outcome/throw" : "outcome/return";
    Snapshot result = results.expected();
    Snapshot seen = results.actual();
    Snapshot after = states.actual();
    // First look for a difference that is more than the identity of a boxed number or a string.
    Snapshot values = Boxes.merged(result);
    if (!Canonical.equivalent(values, Boxes.merged(seen)))
      return verdict(
          difference(path, values, Boxes.merged(seen)),
          node -> new Places(outcome, Canonical.of(values), "outcome").of(node));
    Snapshot state = Boxes.merged(states.expected());
    if (!Canonical.equivalent(state, Boxes.merged(after)))
      return verdict(
          difference("after", state, Boxes.merged(after)),
          node -> new Places(Canonical.of(state), "after").of(node));
    Difference identity =
        Canonical.equivalent(result, seen)
            ? difference("after", states.expected(), after)
            : difference(path, result, seen);
    return new Verdict.NotComparable(
        "Equal but for the identity of a boxed number or a string, which recordings do not explain: "
            + identity.path());
  }

  /**
   * The first difference.
   *
   * @param gap a node of the canonical expected graph, when one side has an object there and the
   *     other an unsaved one of the same type: that may be no difference at all. Otherwise -1
   */
  record Difference(String path, int gap) {}

  private static Verdict verdict(Difference difference, IntFunction<String> place) {
    if (difference.gap < 0) return new Verdict.Diverged(difference.path);
    Gap gap = new Gap.Unread(place.apply(difference.gap));
    return new Verdict.NotComparable(
        "Saved only in the recording or only in the replay: " + gap.path(), Optional.of(gap));
  }

  private record Path(@Nullable Path parent, String segment) {
    String render() {
      Deque<String> parts = new ArrayDeque<>();
      for (Path p = this; p != null; p = p.parent) parts.push(p.segment);
      return String.join("", parts);
    }
  }

  private record Pair(Path path, Value left, Value right) {}

  /** False for two lambdas with different code. */
  private static boolean sameLambda(HeapNode a, HeapNode b) {
    return !(a instanceof HeapNode.Lambda x && b instanceof HeapNode.Lambda y)
        || (x.interfaces().equals(y.interfaces()) && x.implementation().equals(y.implementation()));
  }

  // Walk in canonical discovery order. A reference number mismatch includes changes in aliasing.
  static Difference difference(String prefix, Snapshot expected, Snapshot observed) {
    Snapshot left = Canonical.of(expected);
    Snapshot right = Canonical.of(observed);
    if (left.roots().size() != right.roots().size()) return new Difference(prefix + "/roots", -1);
    Queue<Pair> queue = new ArrayDeque<>();
    for (int i = 0; i < left.roots().size(); i++) {
      String root =
          prefix.equals("after")
              ? i == 0 ? "after/receiver" : "after/arg[" + (i - 1) + "]"
              : prefix;
      queue.add(new Pair(new Path(null, root), left.roots().get(i), right.roots().get(i)));
    }
    if (left.statics().size() != right.statics().size())
      return new Difference(prefix + "/statics", -1);
    for (int i = 0; i < left.statics().size(); i++) {
      var a = left.statics().get(i);
      var b = right.statics().get(i);
      String path = prefix + "/static " + a.declaringClass() + "." + a.name();
      if (!a.declaringClass().equals(b.declaringClass()) || !a.name().equals(b.name()))
        return new Difference(path, -1);
      queue.add(new Pair(new Path(null, path), a.value(), b.value()));
    }
    BitSet seen = new BitSet();
    while (!queue.isEmpty()) {
      Pair p = queue.remove();
      if (!p.left.equals(p.right)) return new Difference(p.path.render(), -1);
      if (!(p.left instanceof Value.Ref ref) || seen.get(ref.node())) continue;
      seen.set(ref.node());
      HeapNode a = left.nodes().get(ref.node());
      HeapNode b = right.nodes().get(ref.node());
      if (a instanceof HeapNode.Opaque != b instanceof HeapNode.Opaque
          && Canonical.type(a).equals(Canonical.type(b)))
        return new Difference(p.path.render(), ref.node());
      if (a.getClass() != b.getClass()
          || !a.type().equals(b.type())
          || (!a.equals(b) && Snapshot.references(a).isEmpty())
          || !sameLambda(a, b)) return new Difference(p.path.render(), -1);
      List<Value> av = Snapshot.references(a);
      List<Value> bv = Snapshot.references(b);
      if (av.size() != bv.size()) return new Difference(p.path.render() + ".length", -1);
      for (int i = 0; i < av.size(); i++) {
        String edge = "[" + i + "]";
        if (a instanceof HeapNode.Instance instance) edge = "." + instance.fields().get(i).name();
        if (a instanceof HeapNode.Lambda) edge = ".arg$" + (i + 1);
        if (a instanceof HeapNode.Hashed)
          edge = "[" + (i / 2) + "]" + (i % 2 == 0 ? ".key" : ".value");
        queue.add(new Pair(new Path(p.path, edge), av.get(i), bv.get(i)));
      }
    }
    return new Difference(prefix, -1);
  }
}
