package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Verdict;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/** One donor. Cache only actual observations, including inconclusive ones, by edit subset. */
final class Minimizer {
  private final Map<List<Integer>, Verdict> known = new HashMap<>();
  private final Function<List<Integer>, Verdict> experiment;
  private int remaining;
  private final BooleanSupplier available;

  Minimizer(int budget, Function<List<Integer>, Verdict> experiment) {
    this(budget, experiment, () -> true);
  }

  Minimizer(int budget, Function<List<Integer>, Verdict> experiment, BooleanSupplier available) {
    this.available = available;
    this.remaining = budget;
    this.experiment = experiment;
    known.put(List.of(), Verdict.MISS); // Caller reproduced the unchanged source.
  }

  boolean hit(List<Integer> subset) {
    if (!known.containsKey(subset) && remaining > 0 && available.getAsBoolean()) {
      remaining--;
      known.put(subset, experiment.apply(subset));
    }
    return known.get(subset) == Verdict.HIT;
  }

  record Result(List<Integer> indices, boolean minimal) {}

  Result minimize(List<Integer> all) {
    List<Integer> current = all;
    boolean found = hit(all);
    int parts = 2;
    // A changed crossing can block the whole donor while a smaller subset still works.
    while (current.size() > 1 && remaining > 0 && available.getAsBoolean()) {
      List<Integer> smaller = reduce(current, parts);
      if (!smaller.isEmpty()) {
        found = true;
        current = smaller;
        parts = 2;
      } else if (parts == current.size()) break;
      else parts = (int) Math.min(current.size(), 2L * parts);
    }
    if (!found) return new Result(List.of(), false);
    for (int i = 0; i < current.size(); i++) {
      if (known.get(without(current, i, i + 1)) != Verdict.MISS) return new Result(current, false);
    }
    return new Result(current, true);
  }

  private List<Integer> reduce(List<Integer> current, int parts) {
    for (int pass = 0; pass < 2 && remaining > 0 && available.getAsBoolean(); pass++) {
      for (int part = 0; part < parts && remaining > 0 && available.getAsBoolean(); part++) {
        int start = (int) ((long) part * current.size() / parts);
        int end = (int) ((long) (part + 1) * current.size() / parts);
        List<Integer> candidate =
            pass == 0 ? List.copyOf(current.subList(start, end)) : without(current, start, end);
        if (hit(candidate)) return candidate;
      }
    }
    return List.of();
  }

  private static List<Integer> without(List<Integer> current, int start, int end) {
    List<Integer> result = new ArrayList<>(current.subList(0, start));
    result.addAll(current.subList(end, current.size()));
    return List.copyOf(result);
  }
}
