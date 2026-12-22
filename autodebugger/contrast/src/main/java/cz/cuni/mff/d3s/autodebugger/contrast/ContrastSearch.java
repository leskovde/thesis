package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/** A single search uses a deterministic replay port and a pure judgement on complete executions. */
public final class ContrastSearch {
  public enum Mode {
    FIRST,
    SEPARATE
  }

  public record Limits(int replays, int donors, long maxDistance, long seed, Mode mode) {
    public Limits(int replays, int donors, long maxDistance, long seed) {
      this(replays, donors, maxDistance, seed, Mode.FIRST);
    }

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
    INVENTED,
    CONTROL,
    INVERSE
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

  /** REVERSED is a paired observation on a second background, not a causal diagnosis. */
  public enum Strength {
    NONE,
    FORWARD_ONLY,
    REVERSED
  }

  public record Contrast(Trial hit, boolean minimal) {}

  public enum Stop {
    BASELINE_FAILED,
    FIRST_SEARCH,
    REPLAY_LIMIT,
    BLOCK_LIMIT,
    DONOR_PLANS_FINISHED,
    NEIGHBOURS_FINISHED
  }

  public record Result(
      Status status,
      Optional<Trial> best,
      List<Trial> trials,
      List<Contrast> contrasts,
      Stop stop,
      int donors) {
    public Result(Status status, Optional<Trial> best, List<Trial> trials) {
      this(
          status,
          best,
          trials,
          best.stream().map(t -> new Contrast(t, status == Status.ONE_MINIMAL)).toList(),
          status == Status.BASELINE_FAILED ? Stop.BASELINE_FAILED : Stop.FIRST_SEARCH,
          0);
    }

    public Result {
      trials = List.copyOf(trials);
      contrasts = List.copyOf(contrasts);
    }

    public Strength strength() {
      if (best.isEmpty()) return Strength.NONE;
      return Specificity.reversed(best.get(), trials) ? Strength.REVERSED : Strength.FORWARD_ONLY;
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
    Verdict original = target.recorded(source);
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
    if (limits.replays() == 1)
      return new Result(status, best, trials, List.of(), Stop.REPLAY_LIMIT, 0);
    int count = limits.donors() == 0 ? 0 : Math.max(limits.donors(), Specificity.CANDIDATES);
    List<Donors.Ranked> ranked =
        Donors.nearest(source, recording, target, count, limits.maxDistance());
    List<Donors.Ranked> nearest = ranked.subList(0, Math.min(limits.donors(), ranked.size()));
    if (limits.mode() == Mode.SEPARATE) {
      var search =
          new SeparateSearch(
              source,
              nearest,
              () -> trials.size() < limits.replays(),
              (origin, donor, edits, state) -> run(origin, donor, edits, state),
              this::impossible);
      Stop stop = nearest.isEmpty() ? search.neighbours(recording, limits.seed()) : search.donors();
      var selected =
          search.found.stream()
              .min(
                  java.util.Comparator.comparingInt((Contrast c) -> c.hit().edits().size())
                      .thenComparing(c -> !c.minimal()));
      best = selected.map(Contrast::hit);
      if (best.isPresent()) {
        status = selected.orElseThrow().minimal() ? Status.ONE_MINIMAL : Status.BEST_FOUND;
        if (best.get().origin() == Origin.DONOR && limits.replays() - trials.size() >= 2)
          Specificity.select(source.before(), best.get(), ranked).ifPresent(this::reverse);
      }
      return new Result(status, best, trials, search.found, stop, nearest.size());
    }
    if (nearest.isEmpty()) {
      var candidates = Neighbours.generate(source, recording, limits.seed()).iterator();
      while (trials.size() < limits.replays() && candidates.hasNext()) {
        Neighbours.Neighbour n = candidates.next();
        Trial trial = run(n.origin(), n.donorId(), n.edits(), n.before());
        if (trial.verdict() == Verdict.HIT)
          return new Result(
              n.edits().size() == 1 ? Status.ONE_MINIMAL : Status.BEST_FOUND,
              Optional.of(trial),
              trials);
      }
    }
    for (Donors.Ranked donor : nearest) {
      if (trials.size() >= limits.replays()) break;
      Difference plan = Difference.between(source.before(), donor.call().before());
      if (plan.editsLambda()) continue;
      int first = trials.size();
      Minimizer minimizer =
          new Minimizer(
              limits.replays() - first,
              indices -> {
                OptionalLong id = OptionalLong.of(donor.call().id());
                List<Edit> edits = indices.stream().map(plan.edits()::get).toList();
                Snapshot state = plan.apply(indices);
                Trial trial =
                    plan.keepsObjectsWhole(indices)
                        ? run(Origin.DONOR, id, edits, state)
                        : impossible(id, edits, state);
                return trial.verdict();
              });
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
    if (best.isPresent() && limits.replays() - trials.size() >= 2)
      Specificity.select(source.before(), best.get(), ranked).ifPresent(this::reverse);
    return new Result(status, best, trials);
  }

  private void reverse(Specificity.Control experiment) {
    CallRecord control = experiment.call();
    OptionalLong id = OptionalLong.of(control.id());
    Trial baseline = run(control, Origin.CONTROL, id, List.of(), control.before());
    if (baseline.verdict() == Verdict.HIT
        && baseline.replay() instanceof Replay.Observed actual
        && OutcomeClass.exact().same(actual.outcome(), control.outcome())) {
      run(control, Origin.INVERSE, id, List.of(experiment.inverse()), experiment.changed());
    }
  }

  /** Counted like a replay, so that a search among such states ends, but the program never runs. */
  private Trial impossible(OptionalLong donor, List<Edit> edits, Snapshot before) {
    Replay.Result none =
        new Replay.NotComparable("the edits change only a part of an object of the JDK");
    Trial trial = new Trial(Origin.DONOR, donor, edits, before, none, Verdict.NOT_COMPARABLE);
    trials.add(trial);
    return trial;
  }

  private Trial run(Origin origin, OptionalLong donor, List<Edit> edits, Snapshot before) {
    return run(source, origin, donor, edits, before);
  }

  private Trial run(
      CallRecord context, Origin origin, OptionalLong donor, List<Edit> edits, Snapshot before) {
    boolean baseline = origin == Origin.BASELINE || origin == Origin.CONTROL;
    Replay.Result observation = baseline ? replay.run(context) : replay.run(context, before);
    Verdict verdict = Verdict.NOT_COMPARABLE;
    if ((!baseline || observation.policy() == Replay.Policy.STRICT)
        && observation instanceof Replay.Observed observed
        && Donors.complete(observed.outcome()))
      verdict = target.execution(context, before, observed.outcome(), observed.after());
    Trial trial = new Trial(origin, donor, edits, before, observation, verdict);
    trials.add(trial);
    return trial;
  }
}
