package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

public final class Donors {
  private Donors() {}

  public record Ranked(CallRecord call, long distance) {}

  private static final Comparator<Ranked> ORDER =
      Comparator.comparingLong(Ranked::distance).thenComparingLong(r -> r.call().id());

  /**
   * One session, unique call ids. Bounded top-k heap, one canonical traversal per eligible call.
   */
  public static List<Ranked> nearest(
      CallRecord source,
      Iterable<CallRecord> recording,
      Judgement target,
      int limit,
      long maxDistance) {
    if (limit < 0 || maxDistance < 0) throw new IllegalArgumentException("negative donor limit");
    if (limit == 0) return List.of();
    Snapshot base = CanonicalForm.of(source.before());
    PriorityQueue<Ranked> heap = new PriorityQueue<>(ORDER.reversed());
    for (CallRecord call : recording) {
      if (call.id() == source.id()
          || !source.method().equals(call.method())
          || !complete(call)
          || !sameCoverage(base, call.before())
          || target.judge(call.before(), call.outcome()) != ContrastSearch.Verdict.HIT) continue;
      long d = canonicalDistance(base, CanonicalForm.of(call.before()));
      if (d > maxDistance || d == 0) continue;
      heap.add(new Ranked(call, d));
      if (heap.size() > limit) heap.remove();
    }
    return heap.stream().sorted(ORDER).toList();
  }

  // Adding or removing a recorded entry point changes what was captured.
  private static boolean sameCoverage(Snapshot a, Snapshot b) {
    if (a.statics().size() != b.statics().size()) return false;
    for (int i = 0; i < a.statics().size(); i++)
      if (Graph.compareFields(a, i, b, i) != 0) return false;
    return true;
  }

  static boolean complete(CallRecord call) {
    return call.isComplete()
        && complete(call.outcome())
        && call.interactions().stream()
            .allMatch(
                i -> i.arguments().isComplete() && i.after().isComplete() && complete(i.outcome()));
  }

  static boolean complete(Outcome outcome) {
    if (outcome instanceof Outcome.Returned r) return r.result().isComplete();
    return outcome instanceof Outcome.Threw t && t.throwable().isComplete();
  }

  /**
   * Hamming distance on padded canonical roots, node headers and ordered slots. Heuristic: changing
   * one edge can renumber a whole subtree.
   */
  public static long distance(Snapshot a, Snapshot b) {
    return canonicalDistance(CanonicalForm.of(a), CanonicalForm.of(b));
  }

  private static long canonicalDistance(Snapshot a, Snapshot b) {
    long d = mismatches(a.roots(), b.roots());
    int left = 0;
    int right = 0;
    while (left < a.statics().size() || right < b.statics().size()) {
      int order = Graph.compareFields(a, left, b, right);
      if (order != 0 || !a.statics().get(left).equals(b.statics().get(right))) d++;
      if (order <= 0) left++;
      if (order >= 0) right++;
    }
    for (int i = 0; i < Math.max(a.nodes().size(), b.nodes().size()); i++) {
      if (i >= a.nodes().size()) d += 1L + Snapshot.references(b.nodes().get(i)).size();
      else if (i >= b.nodes().size()) d += 1L + Snapshot.references(a.nodes().get(i)).size();
      else {
        HeapNode x = a.nodes().get(i);
        HeapNode y = b.nodes().get(i);
        if (!Graph.compatible(x, y) || (x instanceof HeapNode.Text && !x.equals(y))) d++;
        d += mismatches(Snapshot.references(x), Snapshot.references(y));
      }
    }
    return d;
  }

  private static int mismatches(List<?> a, List<?> b) {
    int d = Math.abs(a.size() - b.size());
    for (int i = 0; i < Math.min(a.size(), b.size()); i++) if (!a.get(i).equals(b.get(i))) d++;
    return d;
  }
}
