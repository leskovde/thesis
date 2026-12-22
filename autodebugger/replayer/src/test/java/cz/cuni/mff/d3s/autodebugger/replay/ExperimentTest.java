package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy.*;
import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class ExperimentTest {
  @Test
  void actualOutcomesAndMutationsTravelTogether() throws Exception {
    CallRecord original = record("update", new int[] {2});
    CallRecord changed = record("update", new int[] {-1});
    CallRecord other = record("update", new int[] {10});
    try (var worker = worker(Set.of())) {
      assertEquals(
          new Observation.Observed(original.outcome(), original.after(), STRICT),
          worker.observe(original));
      assertEquals(
          new Observation.Observed(changed.outcome(), changed.after(), STRICT),
          worker.observe(new Neighbour(original, changed.before())));
      assertEquals(
          new Observation.Observed(other.outcome(), other.after(), MATCH_RECORDED),
          worker.observe(new Neighbour(original, other.before()), MATCH_RECORDED));
      assertEquals(new Verdict.Reproduced(), worker.replay(original));
    }
  }

  private static CallRecord order(String... items) throws Exception {
    return record("order", (Object) items);
  }

  private static CallRecord withPrices() throws Exception {
    CallRecord call = order("a", "bb", "ccc");
    List<Interaction> prices = new ArrayList<>();
    for (String item : List.of("a", "bb", "ccc")) {
      CallRecord price = record("price", item);
      // Recorder node numbers can include unreachable nodes. Matching must be canonical.
      Snapshot arguments =
          new Snapshot(
              List.of(new HeapNode.Text("garbage"), new HeapNode.Text(item)),
              List.of(new Value.Null(), new Value.Ref(1)));
      prices.add(
          new Interaction(price.method(), arguments, price.outcome(), price.after(), List.of()));
    }
    return change(call, call.method(), call.ambient(), prices, call.outcome(), call.after());
  }

  @Test
  void reorderingAndSkippingRequireOptIn() throws Exception {
    var original = withPrices();
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(original));
      for (CallRecord changed : List.of(order("ccc", "a", "bb"), order("a"), order())) {
        var neighbour = new Neighbour(original, changed.before());
        var failure = assertInstanceOf(Observation.NotComparable.class, worker.observe(neighbour));
        assertEquals(STRICT, failure.policy());
        assertEquals(
            new Observation.Observed(changed.outcome(), changed.after(), MATCH_RECORDED),
            worker.observe(neighbour, MATCH_RECORDED));
      }
      assertEquals(new Verdict.Reproduced(), worker.replay(original));
    }
  }

  @Test
  void missingAndExhaustedMatchesFailClosed() throws Exception {
    CallRecord original = withPrices();
    try (var worker = worker(Set.of())) {
      for (CallRecord changed : List.of(order("unknown"), order("bb", "bb"))) {
        var failure =
            assertInstanceOf(
                Observation.NotComparable.class,
                worker.observe(new Neighbour(original, changed.before()), MATCH_RECORDED));
        assertEquals(MATCH_RECORDED, failure.policy());
        assertTrue(failure.reason().contains("Unrecorded crossing"), failure.reason());
      }
    }
  }

  @Test
  void clockUsesRecordedOrderAndCannotBeReused() throws Exception {
    var original = record("digits", 3);
    var clock = new MethodRef("java.lang.System", "nanoTime", "()J");
    var args = new Snapshot(List.of(), List.of(new Value.Null()));
    List<Interaction> ticks = new ArrayList<>();
    for (long tick : List.of(4L, 2L, 7L))
      ticks.add(
          new Interaction(
              clock, args, ReflectiveCapture.returned(long.class, tick), args, List.of()));
    var recorded =
        change(
            original,
            original.method(),
            original.ambient(),
            ticks,
            ReflectiveCapture.returned(long.class, 427L),
            original.after());
    try (var worker = worker(Set.of())) {
      var shorter = record("digits", 2);
      assertEquals(
          new Observation.Observed(
              ReflectiveCapture.returned(long.class, 42L), shorter.after(), MATCH_RECORDED),
          worker.observe(new Neighbour(recorded, shorter.before()), MATCH_RECORDED));
      assertInstanceOf(
          Observation.NotComparable.class,
          worker.observe(new Neighbour(recorded, record("digits", 4).before()), MATCH_RECORDED));
      assertEquals(new Verdict.Reproduced(), worker.replay(recorded));
    }
  }
}
