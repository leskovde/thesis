package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.condition.Counterexample.Input;
import cz.cuni.mff.d3s.autodebugger.condition.Counterexample.Kind;
import cz.cuni.mff.d3s.autodebugger.condition.Refutation.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.contrast.Donors;
import cz.cuni.mff.d3s.autodebugger.contrast.Judgement;
import cz.cuni.mff.d3s.autodebugger.contrast.Neighbours;
import cz.cuni.mff.d3s.autodebugger.contrast.Neighbours.Neighbour;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedReplay;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.Answer;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.experiment.RefusedCondition;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Looks for a call on which a condition and the outcome disagree: first among all recorded calls,
 * and only if they agree on all of those, among inputs created from them.
 */
public final class Refuter {
  /**
   * How much work to spend on created inputs.
   *
   * @param replays the most replays of created inputs, without those that shrink a counterexample
   * @param perSource what one recorded call gets of them, if there are enough calls
   */
  public record Limits(int replays, int perSource, long seed) {
    public static final Limits DEFAULT = new Limits(400, 40, 71);

    public Limits {
      if (replays < 0 || perSource < 2) throw new IllegalArgumentException("Impossible limits");
    }
  }

  /** Values are borrowed from this many calls. All of them would only cost memory. */
  private static final int LENDERS = 64;

  private static final int SHRINKING = 64;

  private final Program program;
  private final Cohort cohort;
  private final ConditionWorker condition;
  private final Limits limits;
  private final Random random;
  private final Map<Long, Verdict> verdicts = new HashMap<>();
  private final Map<Snapshot, Optional<Counterexample>> tried = new HashMap<>();
  private Tally created = Tally.EMPTY;
  private int replays;

  private Refuter(Program program, Cohort cohort, ConditionWorker condition, Limits limits) {
    this.program = program;
    this.cohort = cohort;
    this.condition = condition;
    this.limits = limits;
    random = new Random(limits.seed());
    cohort.calls().forEach(c -> verdicts.put(c.call().id(), c.verdict()));
  }

  /**
   * Tries to refute that calls go wrong exactly when the condition holds.
   *
   * @throws RefusedCondition if the condition breaks a rule, or has no value on a recorded call
   */
  public static Refutation refute(
      Program program, Cohort cohort, ConditionWorker condition, Limits limits) {
    return new Refuter(program, cohort, condition, limits).refute();
  }

  private Refutation refute() {
    Tally recorded = Tally.EMPTY;
    List<Counterexample> found = new ArrayList<>();
    int asked = 0;
    int first = 0;
    String missing = "";
    for (Cohort.Judged judged : cohort.calls()) {
      CallRecord call = judged.call();
      Answer answer = condition.ask(call, call.before());
      // Otherwise a condition could avoid being refuted by having no value where it is wrong.
      if (answer.holds().isEmpty() && !answer.unrecorded())
        throw new RefusedCondition(
            "it threw " + answer.why() + " on call " + call.id() + ", which was recorded");
      asked++;
      if (answer.unrecorded()) missing = answer.why();
      recorded = recorded.with(judged.verdict(), answer.holds());
      Optional<Kind> kind = disagreement(judged.verdict(), answer.holds());
      if (kind.isPresent()) {
        Trial.Observed seen = new Trial.Observed(call.outcome(), call.after());
        found.add(new Counterexample(kind.get(), Input.RECORDED, call, call.before(), seen));
        if (first == 0) first = asked;
      }
      tried.put(CanonicalForm.of(call.before()), Optional.empty());
    }
    if (!missing.isEmpty() && !recorded.hasValues())
      throw new RefusedCondition("it has no value on any recorded call. " + missing);
    for (int i = 0; i < cohort.notComparable(); i++)
      recorded = recorded.with(Verdict.NOT_COMPARABLE, Optional.empty());
    if (!found.isEmpty()) {
      Counterexample smallest =
          Collections.min(
              found,
              // One without gaps is easier to understand, and shows more.
              Comparator.<Counterexample, Boolean>comparing(c -> !c.before().isComplete())
                  .thenComparingLong(c -> size(c.before()))
                  .thenComparing(c -> c.call().id()));
      return new Refutation(Status.REFUTED, Optional.of(smallest), recorded, Tally.EMPTY, 0, first);
    }
    Optional<Counterexample> invented = create();
    int spent = replays;
    Tally tally = created;
    Status status = Tally.discriminates(recorded, tally) ? Status.SURVIVED : Status.UNTESTED;
    if (invented.isEmpty()) return new Refutation(status, invented, recorded, tally, spent, 0);
    return new Refutation(
        Status.REFUTED, invented.map(this::shrink), recorded, tally, spent, asked + firstCreated);
  }

  private int firstCreated;

  /**
   * Both sides of the boundary, starting from calls that are close to it. One made-up value is
   * enough to refute, but a mixture of recorded values convinces more, so the search goes on.
   */
  private Optional<Counterexample> create() {
    List<CallRecord> sources = sources();
    if (sources.isEmpty()) return Optional.empty();
    List<CallRecord> lenders = new ArrayList<>(calls());
    Collections.shuffle(lenders, random);
    lenders = lenders.subList(0, Math.min(LENDERS, lenders.size()));
    Optional<Counterexample> invented = Optional.empty();
    int share = Math.max(limits.perSource(), limits.replays() / sources.size());
    for (CallRecord source : sources) {
      int end = Math.min(limits.replays(), replays + share);
      Optional<Counterexample> found = flip(source, Math.min(end, replays + share / 2));
      if (found.isEmpty()) found = change(source, lenders, end);
      if (found.filter(c -> c.input() == Input.BORROWED).isPresent()) return found;
      if (invented.isEmpty()) invented = found;
    }
    return invented;
  }

  /** Every wrong call in random order, each followed by the right call that is most like it. */
  private List<CallRecord> sources() {
    List<CallRecord> wrong = new ArrayList<>(complete(Verdict.MISS));
    if (wrong.isEmpty()) {
      List<CallRecord> right = new ArrayList<>(complete(Verdict.HIT));
      Collections.shuffle(right, random);
      return right;
    }
    Collections.shuffle(wrong, random);
    int enough = limits.replays() / limits.perSource() + 1;
    Set<CallRecord> sources = new LinkedHashSet<>();
    for (CallRecord call : wrong) {
      if (sources.size() >= enough) break;
      sources.add(call);
      Donors.nearest(call, calls(), towards(Verdict.HIT), 1, Long.MAX_VALUE)
          .forEach(near -> sources.add(near.call()));
    }
    return List.copyOf(sources);
  }

  private List<CallRecord> complete(Verdict verdict) {
    return calls().stream().filter(call -> verdicts.get(call.id()) == verdict).toList();
  }

  /** An edit could move a gap to where it never was, so nothing is created from calls with gaps. */
  private List<CallRecord> calls() {
    return cohort.calls().stream().map(Cohort.Judged::call).filter(CallRecord::isComplete).toList();
  }

  /**
   * The contrast search walks to the place where the outcome flips, with few edits. If the
   * condition agrees on every step, it flips at the same place, so one search tests both.
   */
  private Optional<Counterexample> flip(CallRecord source, int end) {
    if (end - replays < 2) return Optional.empty();
    Verdict other = verdicts.get(source.id()) == Verdict.MISS ? Verdict.HIT : Verdict.MISS;
    ContrastSearch.Result result =
        ContrastSearch.find(
            source,
            calls(),
            towards(other),
            new IsolatedReplay(program.worker(), CrossingPolicy.STRICT),
            new ContrastSearch.Limits(end - replays, 1, Long.MAX_VALUE, limits.seed()));
    List<Counterexample> found = new ArrayList<>();
    for (ContrastSearch.Trial trial : result.trials()) {
      replays++;
      if (trial.origin() == Origin.BASELINE || trial.origin() == Origin.CONTROL) continue;
      CallRecord context = source;
      if (trial.origin() == Origin.INVERSE) {
        long id = trial.donorId().orElseThrow();
        context = calls().stream().filter(c -> c.id() == id).findFirst().orElseThrow();
      }
      Trial.Result seen =
          trial.replay() instanceof Replay.Observed actual
              ? new Trial.Observed(actual.outcome(), actual.after().orElseThrow())
              : new Trial.NotComparable("");
      examine(context, Input.BORROWED, trial.before(), seen).ifPresent(found::add);
    }
    return found.stream().min(Comparator.comparingInt(c -> c.edits().size()));
  }

  /** The contrast search looks for a HIT, so going from right to wrong needs the reverse. */
  private Judgement towards(Verdict wanted) {
    return new Judgement() {
      @Override
      public ContrastSearch.Verdict judge(Snapshot before, Outcome outcome) {
        return ContrastSearch.Verdict.NOT_COMPARABLE;
      }

      @Override
      public ContrastSearch.Verdict recorded(CallRecord call) {
        return seek(verdicts.getOrDefault(call.id(), Verdict.NOT_COMPARABLE));
      }

      @Override
      public ContrastSearch.Verdict execution(
          CallRecord context, Snapshot before, Outcome outcome, Optional<Snapshot> after) {
        return seek(
            program.judge(context, before, new Trial.Observed(outcome, after.orElseThrow())));
      }

      private ContrastSearch.Verdict seek(Verdict verdict) {
        if (verdict == Verdict.NOT_COMPARABLE) return ContrastSearch.Verdict.NOT_COMPARABLE;
        return verdict == wanted ? ContrastSearch.Verdict.HIT : ContrastSearch.Verdict.MISS;
      }
    };
  }

  /** One edit at a time, taking the places in turn so that one with many values gets no more. */
  private Optional<Counterexample> change(CallRecord source, List<CallRecord> lenders, int end) {
    Map<String, Deque<Neighbour>> places = new LinkedHashMap<>();
    Neighbours.generate(source, lenders, limits.seed())
        .forEach(
            neighbour -> {
              Deque<Neighbour> queue =
                  places.computeIfAbsent(neighbour.place(), place -> new ArrayDeque<>());
              // Recorded values come first and invented ones last, of which some have to stay.
              if (queue.size() < LENDERS) queue.add(neighbour);
            });
    Optional<Counterexample> invented = Optional.empty();
    while (!places.isEmpty()) {
      places.values().removeIf(Deque::isEmpty);
      for (Deque<Neighbour> queue : places.values()) {
        Neighbour next = queue.remove();
        Snapshot state = CanonicalForm.of(next.before());
        if (tried.containsKey(state)) continue;
        if (replays >= end) return invented;
        replays++;
        Input input = next.origin() == Origin.INVENTED ? Input.INVENTED : Input.BORROWED;
        Optional<Counterexample> found = examine(source, input, state, program.run(source, state));
        if (found.filter(c -> c.input() == Input.BORROWED).isPresent()) return found;
        if (invented.isEmpty()) invented = found;
      }
    }
    return invented;
  }

  /** Counts a created input once, however often it is reached. */
  private Optional<Counterexample> examine(
      CallRecord call, Input input, Snapshot before, Trial.Result result) {
    Snapshot state = CanonicalForm.of(before);
    Optional<Counterexample> known = tried.get(state);
    if (known != null) return known;
    Optional<Counterexample> found = Optional.empty();
    Verdict verdict = Verdict.NOT_COMPARABLE;
    Optional<Boolean> holds = Optional.empty();
    if (result instanceof Trial.Observed seen) {
      verdict = program.judge(call, state, seen);
      if (verdict != Verdict.NOT_COMPARABLE) holds = condition.ask(call, state).holds();
      found =
          disagreement(verdict, holds)
              .map(kind -> new Counterexample(kind, input, call, state, seen));
    }
    created = created.with(verdict, holds);
    if (found.isPresent() && firstCreated == 0) firstCreated = replays;
    tried.put(state, found);
    return found;
  }

  /** Leaves out edits as long as the call stays a counterexample of the same kind. */
  private Counterexample shrink(Counterexample large) {
    Difference plan = Difference.between(large.call().before(), large.before());
    List<Integer> edits = new ArrayList<>(plan.indices());
    Counterexample smallest = large;
    int left = SHRINKING;
    for (int i = 0; i < edits.size() && edits.size() > 1 && left > 0; ) {
      List<Integer> fewer = new ArrayList<>(edits);
      fewer.remove(i);
      Snapshot state = plan.apply(fewer);
      left--;
      Optional<Counterexample> still =
          examine(large.call(), large.input(), state, program.run(large.call(), state));
      if (still.isPresent() && still.get().kind() == large.kind()) {
        smallest = still.get();
        edits = fewer;
        i = 0;
      } else i++;
    }
    return smallest;
  }

  private static Optional<Kind> disagreement(Verdict verdict, Optional<Boolean> holds) {
    if (verdict == Verdict.NOT_COMPARABLE || holds.isEmpty()) return Optional.empty();
    boolean wrong = verdict == Verdict.MISS;
    if (wrong == holds.get()) return Optional.empty();
    return Optional.of(wrong ? Kind.TOO_NARROW : Kind.TOO_WIDE);
  }

  private static long size(Snapshot state) {
    Snapshot reachable = CanonicalForm.of(state);
    return reachable.nodes().stream().mapToLong(n -> 1L + Snapshot.references(n).size()).sum();
  }
}
