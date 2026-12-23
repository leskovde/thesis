package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** A lambda and a number. Only the number may be changed by an experiment. */
class LambdaEditsTest {
  private static Snapshot state(String method, int captured, int number) {
    var lambda =
        new HeapNode.Lambda(
            "shop.Order",
            List.of("java.util.function.IntSupplier"),
            new MethodRef("shop.Order", method, "(I)I"),
            List.of(number(captured)));
    return new Snapshot(List.of(lambda), List.of(new Value.Ref(0), number(number)));
  }

  @Test
  void aDifferenceInsideALambdaIsDescribed() {
    Snapshot from = state("lambda$a$0", 1, 5);
    Snapshot to = state("lambda$a$0", 2, 5);
    Difference plan = Difference.between(from, to);
    assertEquals(1, plan.edits().size());
    assertTrue(plan.edits().get(0).path().endsWith(".arg$1"), plan.edits()::toString);
    assertTrue(plan.editsLambda());
    assertEquals(to, plan.apply(plan.indices()));
    // Other code is another object.
    Snapshot other = state("lambda$b$1", 1, 5);
    plan = Difference.between(from, other);
    assertFalse(plan.editsLambda());
    assertEquals(other, plan.apply(plan.indices()));
  }

  @Test
  void noNeighbourChangesWhatALambdaCaptured() {
    CallRecord source = call(0, state("lambda$a$0", 1, 5), result(0));
    CallRecord donor = call(1, state("lambda$a$0", 2, 6), result(1));
    var neighbours = Neighbours.generate(source, List.of(source, donor), 71).toList();
    assertFalse(neighbours.isEmpty());
    for (var neighbour : neighbours)
      for (HeapNode node : neighbour.before().nodes())
        assertEquals(source.before().nodes().get(0), node);
  }

  @ParameterizedTest
  @EnumSource(Mode.class)
  void aDonorThatNeedsSuchAnEditIsLeftOut(Mode mode) {
    CallRecord source = call(0, state("lambda$a$0", 1, 5), result(0));
    CallRecord inside = call(1, state("lambda$a$0", 2, 6), result(1));
    CallRecord beside = call(2, state("lambda$a$0", 1, 9), result(1));
    for (var donors : List.of(List.of(inside), List.of(inside, beside))) {
      var found =
          ContrastSearch.find(
              source,
              donors,
              Judgement.outcome(result(1)::equals),
              call ->
                  new Replay.Observed(
                      result(call.before().roots().get(1).equals(number(5)) ? 0 : 1)),
              new Limits(40, 2, 100, 71, mode));
      for (Trial trial : found.trials())
        for (HeapNode node : trial.before().nodes())
          assertEquals(source.before().nodes().get(0), node);
      assertEquals(donors.contains(beside), found.best().isPresent());
    }
  }
}
