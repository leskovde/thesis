package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Verdict;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

class SearchProperties {
  private static Snapshot cyclic(Random random) {
    Snapshot inner = DifferenceProperties.graph(random);
    List<HeapNode> nodes = new ArrayList<>(inner.nodes());
    Value.Ref self = new Value.Ref(nodes.size());
    List<Value> slots = new ArrayList<>(inner.roots());
    slots.add(self);
    slots.add(self);
    slots.add(number(random.nextInt()));
    nodes.add(new HeapNode.Array("A", slots));
    return new Snapshot(
        nodes,
        List.of(new Value.Null(), self),
        List.of(
            new Snapshot.StaticField("C", "current", self),
            new Snapshot.StaticField("C", "epoch", number(random.nextInt()))));
  }

  @Property(tries = 300)
  void removingAnyReportedEditLosesTheTarget(@ForAll long seed) {
    Random random = new Random(seed);
    Snapshot a = cyclic(random);
    Snapshot b = cyclic(random);
    long distance = Donors.distance(a, b);
    assertEquals(distance, Donors.distance(b, a));
    assertEquals(0, Donors.distance(a, CanonicalForm.of(a)));
    if (distance == 0) return;
    long threshold = random.nextLong(distance) + 1;
    CallRecord source = call(1, a, result(0));
    List<CallRecord> recording = List.of(call(2, b, result(1)));
    Replay replay =
        c -> new Replay.Observed(result(Donors.distance(a, c.before()) >= threshold ? 1 : 0));
    Limits limits = new Limits(10000, 1, Long.MAX_VALUE, seed);
    ContrastSearch.Result found =
        ContrastSearch.find(
            source, recording, Judgement.outcome(result(1)::equals), replay, limits);
    assertEquals(Status.ONE_MINIMAL, found.status());
    assertEquals(
        found,
        ContrastSearch.find(
            source, recording, Judgement.outcome(result(1)::equals), replay, limits));
    Difference plan = Difference.between(a, b);
    ContrastSearch.Trial best = found.best().orElseThrow();
    List<Integer> indices = best.edits().stream().map(plan.edits()::indexOf).toList();
    assertEquals(best.before(), plan.apply(indices));
    assertTrue(Donors.distance(a, best.before()) >= threshold);
    for (int i = 0; i < indices.size(); i++) {
      List<Integer> smaller = new ArrayList<>(indices);
      smaller.remove(i);
      assertTrue(Donors.distance(a, plan.apply(smaller)) < threshold);
    }
  }

  private static Snapshot pair(int x, int y) {
    return new Snapshot(List.of(), List.of(new Value.Null(), number(x), number(y)));
  }

  @Example
  void unknownAndUntestedDeletionsAreNotEvidence() {
    CallRecord source = call(1, pair(0, 0), result(0));
    CallRecord donor = call(2, pair(1, 1), result(1));
    Replay replay =
        c -> {
          if (c.before().equals(pair(1, 0))) return new Replay.NotComparable("changed crossing");
          return new Replay.Observed(result(c.before().equals(donor.before()) ? 1 : 0));
        };
    for (int budget = 1; budget <= 4; budget++) {
      ContrastSearch.Result found =
          ContrastSearch.find(
              source,
              List.of(donor),
              Judgement.outcome(result(1)::equals),
              replay,
              new Limits(budget, 1, 2, 0));
      assertEquals(budget, found.trials().size());
      assertEquals(budget == 1 ? Status.NO_HIT : Status.BEST_FOUND, found.status());
      if (budget >= 3) {
        assertEquals(Verdict.NOT_COMPARABLE, found.trials().get(2).verdict());
        assertEquals(new Replay.NotComparable("changed crossing"), found.trials().get(2).replay());
      }
    }
    assertEquals(
        Status.BASELINE_FAILED,
        ContrastSearch.find(
                source,
                List.of(donor),
                Judgement.outcome(result(1)::equals),
                c -> new Replay.Observed(result(2)),
                new Limits(4, 1, 2, 0))
            .status());
  }

  @Example
  void rankTenThousandByDistanceThenId() {
    CallRecord source = call(0, pair(0, 0), result(0));
    List<CallRecord> recording = new ArrayList<>();
    for (int i = 10000; i > 0; i--) recording.add(call(i, pair(i, i % 3), result(i % 2)));
    List<Donors.Ranked> nearest =
        Donors.nearest(source, recording, Judgement.outcome(result(1)::equals), 4, 1);
    assertEquals(List.of(3L, 9L, 15L, 21L), nearest.stream().map(r -> r.call().id()).toList());
  }

  @Example
  void aLaterDonorCanBeatAOneMinimalPair() {
    CallRecord source = call(1, pair(0, 0), result(0));
    CallRecord first = call(2, pair(1, 1), result(1));
    CallRecord second = call(3, pair(2, 2), result(1));
    Replay replay =
        changed -> {
          Snapshot s = changed.before();
          if (s.equals(second.before())) return new Replay.NotComparable("crossing mismatch");
          return new Replay.Observed(
              result(s.equals(first.before()) || s.equals(pair(2, 0)) ? 1 : 0));
        };
    ContrastSearch.Result found =
        ContrastSearch.find(
            source,
            List.of(second, first),
            Judgement.outcome(result(1)::equals),
            replay,
            new Limits(6, 2, 2, 0));
    assertEquals(Status.ONE_MINIMAL, found.status());
    assertEquals(pair(2, 0), found.best().orElseThrow().before());
    assertEquals(3L, found.best().orElseThrow().donorId().orElseThrow());
    assertEquals(
        List.of(
            Verdict.MISS,
            Verdict.HIT,
            Verdict.MISS,
            Verdict.MISS,
            Verdict.NOT_COMPARABLE,
            Verdict.HIT),
        found.trials().stream().map(ContrastSearch.Trial::verdict).toList());
  }
}
