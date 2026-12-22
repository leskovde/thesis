package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

class NeighbourProperties {
  @Property(tries = 150)
  void inventedStatesAreRepeatableSingleEdits(@ForAll long seed) {
    Snapshot graph = DifferenceProperties.graph(new Random(seed));
    List<Value> roots = new ArrayList<>(graph.roots());
    roots.add(0, new Value.Null());
    CallRecord source = call(1, new Snapshot(graph.nodes(), roots, graph.statics()), result(0));
    List<Neighbours.Neighbour> neighbours = Neighbours.generate(source, List.of(), seed).toList();
    assertEquals(neighbours, Neighbours.generate(source, List.of(), seed).toList());
    for (Neighbours.Neighbour n : neighbours) {
      assertEquals(Origin.INVENTED, n.origin());
      assertEquals(List.of(n.edit()), Difference.between(source.before(), n.before()).edits());
    }
  }

  @Example
  void distantRecordingSuppliesAValueBeforeInventedBoundaries() {
    CallRecord source =
        call(
            1,
            new Snapshot(List.of(), List.of(new Value.Null(), number(10), number(0))),
            result(0));
    CallRecord far =
        call(
            2,
            new Snapshot(List.of(), List.of(new Value.Null(), number(11), number(500))),
            result(1));
    Replay replay =
        c -> new Replay.Observed(result(c.before().roots().get(1).equals(number(11)) ? 1 : 0));
    for (List<CallRecord> recording : List.of(List.of(far), List.<CallRecord>of())) {
      ContrastSearch.Result found =
          ContrastSearch.find(
              source,
              recording,
              Judgement.outcome(result(1)::equals),
              replay,
              new ContrastSearch.Limits(12, 1, 1, 3));
      assertEquals(ContrastSearch.Status.ONE_MINIMAL, found.status());
      ContrastSearch.Trial best = found.best().orElseThrow();
      assertEquals(recording.isEmpty() ? Origin.INVENTED : Origin.OBSERVED_VALUE, best.origin());
      assertEquals("arg[0]", best.edits().get(0).path());
      if (!recording.isEmpty()) assertEquals(2, found.trials().size());
    }
  }

  @Example
  void staticOnlyChangePreservesAliasAndUsesAQualifiedPath() {
    Value.Ref self = new Value.Ref(0);
    List<HeapNode> nodes = List.of(new HeapNode.Array("A", List.of(self)));
    List<Value> roots = List.of(new Value.Null(), self);
    Snapshot.StaticField alias = new Snapshot.StaticField("B", "value", self);
    Snapshot before =
        new Snapshot(
            nodes, roots, List.of(alias, new Snapshot.StaticField("A", "value", number(1))));
    Snapshot after =
        new Snapshot(
            nodes, roots, List.of(alias, new Snapshot.StaticField("A", "value", number(2))));
    Snapshot missing = new Snapshot(nodes, roots, List.of(alias));
    assertEquals(1, Donors.distance(before, after));
    assertEquals(1, Donors.distance(before, missing));
    CallRecord source = call(1, before, result(0));
    CallRecord donor = call(2, after, result(1));
    assertTrue(
        Donors.nearest(
                source,
                List.of(call(3, missing, result(1))),
                Judgement.outcome(result(1)::equals),
                1,
                10)
            .isEmpty());
    for (List<CallRecord> recording : List.of(List.of(donor), List.<CallRecord>of())) {
      Neighbours.Neighbour n =
          Neighbours.generate(source, recording, 3)
              .filter(candidate -> candidate.before().equals(after))
              .findFirst()
              .orElseThrow();
      assertEquals("static[A::value]", n.edit().path());
      assertEquals(recording.isEmpty() ? Origin.INVENTED : Origin.OBSERVED_VALUE, n.origin());
    }
  }
}
