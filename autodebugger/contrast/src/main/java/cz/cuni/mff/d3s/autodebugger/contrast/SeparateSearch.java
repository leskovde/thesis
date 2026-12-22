package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.*;
import cz.cuni.mff.d3s.autodebugger.contrast.Difference.Site;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;

/** Enumerate separate sets of edited source slots. All donor plans share one replay budget. */
final class SeparateSearch {
  interface Run {
    Trial measure(Origin origin, OptionalLong donor, List<Edit> edits, Snapshot state);
  }

  interface Refuse {
    Trial impossible(OptionalLong donor, List<Edit> edits, Snapshot state);
  }

  private final CallRecord source;
  private final BooleanSupplier available;
  private final Run run;
  private final Refuse refuse;
  private final List<Plan> plans;
  final List<Contrast> found = new ArrayList<>();
  private final List<List<Site>> supports = new ArrayList<>();

  SeparateSearch(
      CallRecord source,
      List<Donors.Ranked> donors,
      BooleanSupplier available,
      Run run,
      Refuse refuse) {
    this.source = source;
    this.available = available;
    this.run = run;
    this.refuse = refuse;
    plans =
        donors.stream()
            .map(d -> new Plan(d.call()))
            .filter(plan -> !plan.diff.editsLambda())
            .toList();
  }

  private final class Plan {
    final Difference diff;
    final List<Site> sites;
    final Minimizer minimizer;
    final Map<List<Integer>, Trial> hits = new HashMap<>();

    Plan(CallRecord donor) {
      diff = Difference.between(source.before(), donor.before());
      sites = diff.sites();
      minimizer =
          new Minimizer(
              Integer.MAX_VALUE,
              indices -> {
                OptionalLong id = OptionalLong.of(donor.id());
                List<Edit> edits = indices.stream().map(diff.edits()::get).toList();
                Snapshot state = diff.apply(indices);
                Trial trial =
                    diff.keepsObjectsWhole(indices)
                        ? run.measure(Origin.DONOR, id, edits, state)
                        : refuse.impossible(id, edits, state);
                if (trial.verdict() == Verdict.HIT) hits.put(indices, trial);
                return trial.verdict();
              },
              available);
    }

    boolean trySubset(List<Integer> subset) {
      if (!minimizer.hit(subset)) return false;
      var result = minimizer.minimize(subset);
      found.add(new Contrast(Objects.requireNonNull(hits.get(result.indices())), result.minimal()));
      supports.add(result.indices().stream().map(sites::get).toList());
      return true;
    }
  }

  Stop donors() {
    // Limit administrative work as well. Many hitting sets can lead to cached trials.
    Set<Set<Site>> seen = new HashSet<>();
    Deque<Set<Site>> pending = new ArrayDeque<>();
    pending.add(Set.of());
    while (!pending.isEmpty()) {
      if (!available.getAsBoolean()) return Stop.REPLAY_LIMIT;
      Set<Site> blocked = pending.remove();
      var uncovered = supports.stream().filter(s -> Collections.disjoint(blocked, s)).findFirst();
      if (uncovered.isEmpty() && !findAnother(blocked)) continue;
      // Either this branch missed a previous support, or it just discovered a new one.
      for (Site site : uncovered.orElseGet(() -> supports.get(supports.size() - 1))) {
        if (seen.size() >= 4096) return Stop.BLOCK_LIMIT;
        Set<Site> next = new HashSet<>(blocked);
        next.add(site);
        if (seen.add(next)) pending.add(next);
      }
    }
    return available.getAsBoolean() ? Stop.DONOR_PLANS_FINISHED : Stop.REPLAY_LIMIT;
  }

  private boolean findAnother(Set<Site> blocked) {
    List<List<Integer>> allowed = new ArrayList<>();
    int largest = 0;
    for (Plan plan : plans) {
      if (!available.getAsBoolean()) return false;
      var indices =
          plan.diff.indices().stream().filter(i -> !blocked.contains(plan.sites.get(i))).toList();
      if (plan.trySubset(indices)) return true;
      allowed.add(indices);
      largest = Math.max(largest, indices.size());
    }
    // A miss (including an incomparable full plan) says nothing about proper subsets.
    for (int size = 1; size < largest; size++) {
      for (int i = 0; i < plans.size(); i++) {
        List<Integer> indices = allowed.get(i);
        if (indices.size() <= size) continue;
        int[] positions = IntStream.range(0, size).toArray();
        do {
          if (!available.getAsBoolean()) return false;
          if (plans.get(i).trySubset(Arrays.stream(positions).mapToObj(indices::get).toList()))
            return true;
        } while (advance(positions, indices.size()));
      }
    }
    return false;
  }

  private static boolean advance(int[] positions, int length) {
    for (int i = positions.length - 1; i >= 0; i--) {
      if (positions[i] < length - positions.length + i) {
        positions[i]++;
        for (int j = i + 1; j < positions.length; j++) positions[j] = positions[j - 1] + 1;
        return true;
      }
    }
    return false;
  }

  Stop neighbours(List<CallRecord> recording, long seed) {
    Set<String> blocked = new HashSet<>();
    var candidates = Neighbours.generate(source, recording, seed).iterator();
    while (available.getAsBoolean() && candidates.hasNext()) {
      var candidate = candidates.next();
      if (blocked.contains(candidate.place())) continue;
      Trial trial =
          run.measure(
              candidate.origin(), candidate.donorId(), candidate.edits(), candidate.before());
      if (trial.verdict() == Verdict.HIT) {
        found.add(new Contrast(trial, candidate.edits().size() == 1));
        blocked.add(candidate.place());
      }
    }
    return available.getAsBoolean() ? Stop.NEIGHBOURS_FINISHED : Stop.REPLAY_LIMIT;
  }
}
