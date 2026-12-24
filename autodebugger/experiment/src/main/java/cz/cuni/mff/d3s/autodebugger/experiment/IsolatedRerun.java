package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.evidence.Rerun;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.JavaCondition;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.replay.Neighbour;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Lets the checker run trials again. The caller owns the workers, one for each version.
 *
 * @param mayLeaveOut a version may add fields to recorded classes, though trials do not show them.
 *     Only a claim that names these fields can stand on such a trial. A reference cannot
 */
public record IsolatedRerun(
    Map<String, Replayer> workers,
    Optional<PropertyWorker> propertyWorker,
    Optional<ConditionWorker> conditionWorker,
    boolean mayLeaveOut)
    implements Rerun {
  public record PropertyWorker(JavaProperty trusted, Replayer worker) {
    public Rule.Property rule() {
      return new Rule.Property(trusted.method(), trusted.sha256());
    }
  }

  /**
   * What a condition said about a state.
   *
   * @param holds empty if it threw, or needs something that was not recorded
   * @param why the exception, or what is missing
   * @param unrecorded the recording is to blame for having no value, and not the condition
   */
  public record Answer(Optional<Boolean> holds, String why, boolean unrecorded) {}

  /**
   * A condition that the reader compiled, and a worker with the class path of the program under
   * investigation and nothing else, so that it can ask neither the judgement nor a fixed version.
   */
  public record ConditionWorker(JavaCondition condition, Replayer worker) {
    public Claim.Condition pinned() {
      return new Claim.Condition(condition.source(), condition.method(), condition.sha256());
    }

    /**
     * Ask only about states from which the program itself was replayed.
     *
     * @throws RefusedCondition if the condition breaks a rule
     */
    public Answer ask(CallRecord call, Snapshot before) {
      Observation seen = worker.condition(new Neighbour(call, before), condition);
      if (seen instanceof Observation.NotComparable missing && missing.gap().isPresent())
        return new Answer(Optional.empty(), missing.reason(), true);
      if (seen instanceof Observation.NotComparable refusal)
        throw new RefusedCondition(refusal.reason() + " (call " + call.id() + ")");
      Outcome outcome = ((Observation.Observed) seen).outcome();
      if (outcome instanceof Outcome.Threw threw)
        return new Answer(Optional.empty(), threw.type(), false);
      var answer = (Value.Primitive) ((Outcome.Returned) outcome).result().roots().get(0);
      return new Answer(Optional.of(answer.bits() == 1), "", false);
    }
  }

  public IsolatedRerun(
      Map<String, Replayer> workers,
      Optional<PropertyWorker> propertyWorker,
      Optional<ConditionWorker> conditionWorker) {
    this(workers, propertyWorker, conditionWorker, false);
  }

  /** For evidence that compares two versions. */
  public static IsolatedRerun ofVersions(Map<String, Replayer> workers) {
    return new IsolatedRerun(workers, Optional.empty(), Optional.empty(), true);
  }

  public IsolatedRerun(Map<String, Replayer> workers) {
    this(workers, Optional.empty());
  }

  public IsolatedRerun(Map<String, Replayer> workers, Optional<PropertyWorker> propertyWorker) {
    this(workers, propertyWorker, Optional.empty());
  }

  public IsolatedRerun with(ConditionWorker condition) {
    return new IsolatedRerun(workers, propertyWorker, Optional.of(condition), mayLeaveOut);
  }

  @Override
  public Optional<Boolean> condition(Claim.Condition condition, CallRecord call, Snapshot before) {
    if (conditionWorker.isEmpty() || !conditionWorker.get().pinned().equals(condition))
      return Optional.empty();
    try {
      return conditionWorker.get().ask(call, before).holds();
    } catch (RefusedCondition refused) {
      return Optional.empty();
    }
  }

  @Override
  public Verdict property(
      Rule.Property property, CallRecord call, Snapshot before, Trial.Observed actual) {
    if (propertyWorker.isEmpty() || !propertyWorker.get().rule().equals(property))
      return Verdict.NOT_COMPARABLE;
    PropertyWorker bound = propertyWorker.get();
    CallRecord execution =
        new CallRecord(
            call.id(),
            call.parent(),
            call.method(),
            call.threadId(),
            call.threadName(),
            call.startNanos(),
            call.durationNanos(),
            call.caller(),
            call.ambient(),
            before,
            call.interactions(),
            actual.outcome(),
            actual.after(),
            call.losses());
    Observation observation = bound.worker().property(execution, bound.trusted());
    if (observation instanceof Observation.Observed seen
        && seen.outcome() instanceof Outcome.Returned result
        && result.result().roots().size() == 1
        && result.result().roots().get(0) instanceof Value.Primitive answer
        && answer.type() == PrimitiveType.BOOLEAN)
      return answer.bits() == 1 ? Verdict.HIT : Verdict.MISS;
    return Verdict.NOT_COMPARABLE;
  }

  public IsolatedRerun {
    workers = Map.copyOf(workers);
    if (propertyWorker.isPresent() && workers.containsValue(propertyWorker.get().worker()))
      throw new IllegalArgumentException("separate property worker required");
    if (conditionWorker.isPresent()) {
      Replayer untrusted = conditionWorker.get().worker();
      if (workers.containsValue(untrusted)
          || propertyWorker.filter(p -> p.worker() == untrusted).isPresent())
        throw new IllegalArgumentException("separate condition worker required");
    }
    if (workers.values().stream().distinct().count() != workers.size())
      throw new IllegalArgumentException("each version needs its own worker");
  }

  @Override
  public Trial.Result run(String version, CallRecord call, Snapshot state, Trial.Policy policy) {
    Replayer worker = workers.get(version);
    if (worker == null) return new Trial.NotComparable("version " + version + " is not at hand");
    Observation seen =
        worker.observe(new Neighbour(call, state), CrossingPolicy.valueOf(policy.name()));
    if (!mayLeaveOut && seen instanceof Observation.Observed more && !more.added().isEmpty())
      return new Trial.NotComparable("version " + version + " has the new " + more.added());
    return seen instanceof Observation.Observed actual
        ? new Trial.Observed(actual.outcome(), actual.after())
        : new Trial.NotComparable(((Observation.NotComparable) seen).reason());
  }

  /** Arguments: the evidence file, then the class path of its only version. */
  public static void main(String[] args) throws IOException {
    var evidence = EvidenceReader.read(Path.of(args[0]));
    if (evidence.versions().size() != 1) throw new IOException("expected one program version");
    List<Path> program = Stream.of(args[1].split(File.pathSeparator, -1)).map(Path::of).toList();
    Report report;
    try (Replayer worker =
        new Replayer(
            program, Set.of(), Duration.ofSeconds(15), program, Set.of(), evidence.order())) {
      report =
          Checker.check(evidence, new IsolatedRerun(Map.of(evidence.versions().get(0), worker)));
    }
    System.out.println(report);
    System.exit(report.allAccepted() ? 0 : 1);
  }
}
