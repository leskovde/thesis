package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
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
    CallRecord source = call(1, new Snapshot(graph.nodes(), roots), result(0));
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
}
