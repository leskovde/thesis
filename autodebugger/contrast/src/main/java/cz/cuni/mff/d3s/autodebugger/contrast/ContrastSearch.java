package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/** A single search uses a deterministic replay port and a pure judgement on complete executions. */
public final class ContrastSearch {
  public record Limits(int replays, int donors, long maxDistance, long seed) {
    public Limits {
      if (replays < 1 || donors < 0 || maxDistance < 0)
        throw new IllegalArgumentException("need a baseline replay and nonnegative donor limits");
    }
  }

  public enum Verdict {
    HIT,
    MISS,
    NOT_COMPARABLE
  }

  public enum Origin {
    BASELINE,
    DONOR,
    OBSERVED_VALUE,
    INVENTED
  }

  public record Trial(
      Origin origin,
      OptionalLong donorId,
      List<Edit> edits,
      Snapshot before,
      Replay.Result replay,
      Verdict verdict) {
    public Trial {
      edits = List.copyOf(edits);
    }
  }

  /**
   * ONE_MINIMAL means the target was observed and every single deletion was observed to miss
   * (relative to this plan). BEST_FOUND lacks that certificate. Neither promises global optimality.
   * NO_HIT concerns only the tried candidates. BASELINE_FAILED invalidates the experiment.
   */
  public enum Status {
    ONE_MINIMAL,
    BEST_FOUND,
    NO_HIT,
    BASELINE_FAILED
  }

  public record Result(Status status, Optional<Trial> best, List<Trial> trials) {
    public Result {
      trials = List.copyOf(trials);
    }
  }

  private final CallRecord source;
  private final Judgement target;
  private final Replay replay;
  private final Limits limits;
  private final List<Trial> trials = new ArrayList<>();

  private ContrastSearch(CallRecord source, Judgement target, Replay replay, Limits limits) {
    this.source = source;
    this.target = target;
    this.replay = replay;
    this.limits = limits;
  }

  public static Result find(
      CallRecord source,
      List<CallRecord> recording,
      Judgement target,
      Replay replay,
      Limits limits) {
    return new ContrastSearch(source, target, replay, limits).search(recording);
  }

  private Result search(List<CallRecord> recording) {
    if (!Donors.complete(source))
      return new Result(Status.BASELINE_FAILED, Optional.empty(), trials);
    Verdict original = target.judge(source.before(), source.outcome());
    if (original == Verdict.NOT_COMPARABLE)
      return new Result(Status.BASELINE_FAILED, Optional.empty(), trials);
    if (original == Verdict.HIT)
      throw new IllegalArgumentException("source already in target class");
    Trial baseline = run(Origin.BASELINE, OptionalLong.empty(), List.of(), source.before());
    if (baseline.verdict() != Verdict.MISS
        || !(baseline.replay() instanceof Replay.Observed actual)
        || !OutcomeClass.exact().same(actual.outcome(), source.outcome()))
      return new Result(Status.BASELINE_FAILED, Optional.empty(), trials);
    Optional<Trial> best = Optional.empty();
    Status status = Status.NO_HIT;
    if (limits.replays() == 1) return new Result(status, best, trials);
    List<Donors.Ranked> nearest =
        Donors.nearest(source, recording, target, limits.donors(), limits.maxDistance());
    if (nearest.isEmpty()) {
      var candidates = Neighbours.generate(source, recording, limits.seed()).iterator();
      while (trials.size() < limits.replays() && candidates.hasNext()) {
        Neighbours.Neighbour n = candidates.next();
        Trial trial = run(n.origin(), n.donorId(), List.of(n.edit()), n.before());
        if (trial.verdict() == Verdict.HIT)
          return new Result(Status.ONE_MINIMAL, Optional.of(trial), trials);
      }
    }
    for (Donors.Ranked donor : nearest) {
      if (trials.size() >= limits.replays()) break;
      Difference plan = Difference.between(source.before(), donor.call().before());
      int first = trials.size();
      Minimizer minimizer =
          new Minimizer(
              limits.replays() - first,
              indices ->
                  run(
                          Origin.DONOR,
                          OptionalLong.of(donor.call().id()),
                          indices.stream().map(plan.edits()::get).toList(),
                          plan.apply(indices))
                      .verdict());
      Minimizer.Result result = minimizer.minimize(plan.indices());
      if (result.indices().isEmpty()) continue;
      // Each accepted reduction strictly decreases cardinality. The final hit is the smallest.
      int size = result.indices().size();
      Trial hit =
          trials.subList(first, trials.size()).stream()
              .filter(t -> t.verdict() == Verdict.HIT && t.edits().size() == size)
              .findFirst()
              .orElseThrow();
      if (best.isEmpty()
          || best.get().edits().size() > size
          || (best.get().edits().size() == size
              && result.minimal()
              && status == Status.BEST_FOUND)) {
        best = Optional.of(hit);
        status = result.minimal() ? Status.ONE_MINIMAL : Status.BEST_FOUND;
      }
      if (size == 1) break;
    }
    return new Result(status, best, trials);
  }

  private Trial run(Origin origin, OptionalLong donor, List<Edit> edits, Snapshot before) {
    CallRecord changed =
        new CallRecord(
            source.id(),
            source.parent(),
            source.method(),
            source.threadId(),
            source.threadName(),
            source.startNanos(),
            source.durationNanos(),
            source.caller(),
            source.ambient(),
            before,
            source.interactions(),
            source.outcome(),
            source.after(),
            source.losses());
    Replay.Result observation = replay.run(changed);
    Verdict verdict = Verdict.NOT_COMPARABLE;
    if (observation instanceof Replay.Observed observed && Donors.complete(observed.outcome()))
      verdict = target.judge(before, observed.outcome());
    Trial trial = new Trial(origin, donor, edits, before, observation, verdict);
    trials.add(trial);
    return trial;
  }
}
