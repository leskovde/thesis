package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import java.util.function.IntPredicate;
import net.jqwik.api.*;
import org.junit.jupiter.api.Test;

class SeparateSearchTest {
  private static Snapshot bits(int mask) {
    return new Snapshot(
        List.of(),
        List.of(
            new Value.Null(),
            number(mask & 1),
            number(mask & 2),
            number(mask & 4),
            number(mask & 8)));
  }

  private static int mask(Snapshot state) {
    return state.roots().stream()
        .filter(Value.Primitive.class::isInstance)
        .mapToInt(v -> (int) ((Value.Primitive) v).bits())
        .sum();
  }

  private static ContrastSearch.Result search(int budget, IntPredicate hit, int... donors) {
    var pool = Arrays.stream(donors).mapToObj(d -> call(d, bits(d), result(1))).toList();
    return ContrastSearch.find(
        call(0, bits(0), result(0)),
        pool,
        Judgement.outcome(result(1)::equals),
        call -> new Replay.Observed(result(hit.test(mask(call.before())) ? 1 : 0)),
        new Limits(budget, donors.length, 100, 71, Mode.SEPARATE));
  }

  private static Set<Integer> masks(ContrastSearch.Result result) {
    Set<Integer> masks = new TreeSet<>();
    for (var c : result.contrasts()) assertTrue(masks.add(mask(c.hit().before())));
    return masks;
  }

  @Test
  void hittingOnePlaceAtATimePreservesOverlappingCauses() {
    var found = search(40, n -> (n & 3) == 3 || (n & 5) == 5, 7);
    assertEquals(Set.of(3, 5), masks(found));
    assertEquals(Stop.DONOR_PLANS_FINISHED, found.stop());
    assertTrue(found.contrasts().stream().allMatch(Contrast::minimal));
  }

  @Test
  void fartherDonorAndNonmonotoneSubsetSurviveBlockedFullMiss() {
    var found = search(40, n -> (n & 1) != 0 || n == 10, 1, 15);
    assertEquals(Set.of(1, 10), masks(found));
    assertEquals(2, found.donors());
    var limited = search(2, n -> (n & 1) != 0 || n == 10, 1, 15);
    assertEquals(Set.of(1), masks(limited));
    assertEquals(Stop.REPLAY_LIMIT, limited.stop());
    assertEquals(2, limited.trials().size());
  }

  @Property(tries = 150)
  void separateMonotoneSupportsMatchBruteForce(@ForAll int truth) {
    IntPredicate hit =
        n -> {
          for (int i = 1; i <= 15; i++) if ((truth & (1 << i)) != 0 && (i & n) == i) return true;
          return n == 15;
        };
    Set<Integer> expected = new HashSet<>();
    for (int n = 1; n <= 15; n++) {
      if (!hit.test(n)) continue;
      boolean minimal = true;
      for (int i = 1; i < n; i++) if ((i & n) == i && hit.test(i)) minimal = false;
      if (minimal) expected.add(n);
    }
    var found = search(40, hit, 15);
    assertEquals(expected, masks(found));
    assertEquals(found, search(40, hit, 15));
    assertEquals(Stop.DONOR_PLANS_FINISHED, found.stop());
    assertTrue(found.contrasts().stream().allMatch(Contrast::minimal));
  }
}
