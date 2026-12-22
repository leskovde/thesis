package cz.cuni.mff.d3s.autodebugger.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.proofs.RandomSnapshots;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** The checker applies a plan's explicit edits exactly as the search applied the plan. */
class ExplicitEditsTest {
  @Test
  void searchAndCheckerReachTheSameStates() {
    Random random = new Random(71);
    RandomSnapshots snapshots = new RandomSnapshots(random);
    int edited = 0;
    for (int i = 0; i < 5_000; i++) {
      Snapshot source = snapshots.next();
      Difference plan = Difference.between(source, target(source, snapshots.next(), random));
      List<Integer> chosen = new ArrayList<>(plan.indices());
      chosen.removeIf(edit -> random.nextInt(3) == 0);
      List<Edit> edits = chosen.stream().map(index -> explicit(plan, index)).toList();
      State state = new State(plan.joint());
      assertTrue(state.fits(edits), () -> source + " " + edits);
      assertEquals(plan.apply(chosen), state.after(edits), () -> source + " " + edits);
      edited += edits.size();
    }
    assertTrue(edited > 5_000, "too few edits");
  }

  /** Two calls of one method have as many arguments and the same recorded static fields. */
  private static Snapshot target(Snapshot source, Snapshot other, Random random) {
    List<HeapNode> nodes = other.nodes();
    List<Value> roots = new ArrayList<>();
    for (int i = 0; i < source.roots().size(); i++) roots.add(value(nodes.size(), random));
    return new Snapshot(
        nodes,
        roots,
        source.statics().stream()
            .map(
                f ->
                    new Snapshot.StaticField(
                        f.declaringClass(), f.name(), value(nodes.size(), random)))
            .toList());
  }

  private static Value value(int size, Random random) {
    return size == 0 ? new Value.Null() : new Value.Ref(random.nextInt(size));
  }

  private static Edit explicit(Difference plan, int index) {
    Difference.Place place = plan.place(index);
    if (plan.edits().get(index) instanceof cz.cuni.mff.d3s.autodebugger.contrast.Edit.Text text)
      return new Edit.Text(place.owner(), text.from(), text.to());
    return new Edit.Splice(place.owner(), place.slot(), place.from(), place.to());
  }
}
