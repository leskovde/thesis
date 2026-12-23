package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Strength;
import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.contrast.Judgement;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.evidence.Change;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Edit;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** A search, and what it found as evidence that can be checked without this module. */
public record PortableSearch(ContrastSearch.Result result, Evidence evidence) {
  /** The recording may hold other methods. IDs are unique within it. */
  public static PortableSearch run(
      String version,
      CallRecord source,
      List<CallRecord> recording,
      Rule rule,
      IsolatedReplay replay,
      Limits limits) {
    if (rule instanceof Rule.External)
      throw new IllegalArgumentException("external rule requires judgement workers");
    return run(
        version,
        source,
        recording,
        rule,
        replay,
        limits,
        (before, outcome) -> ContrastSearch.Verdict.valueOf(rule.judge(before, outcome).name()));
  }

  public static PortableSearch run(
      String version,
      CallRecord source,
      List<CallRecord> recording,
      Rule.External rule,
      IsolatedReplay replay,
      IsolatedRerun runtime,
      Limits limits) {
    if (replay.policy() != cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy.STRICT)
      throw new IllegalArgumentException("external rules require strict replay");
    if (runtime.propertyWorker().isPresent()
        && runtime.propertyWorker().get().worker() == replay.worker())
      throw new IllegalArgumentException("use a separate property worker");
    if (rule instanceof Rule.Agrees agrees
        && (version.equals(agrees.reference())
            || runtime.workers().get(agrees.reference()) == replay.worker()))
      throw new IllegalArgumentException("use a separate reference worker and version");
    Judgement judgement =
        new Judgement() {
          @Override
          public ContrastSearch.Verdict judge(Snapshot before, Outcome outcome) {
            return ContrastSearch.Verdict.NOT_COMPARABLE;
          }

          @Override
          public ContrastSearch.Verdict execution(
              CallRecord context, Snapshot before, Outcome outcome, Optional<Snapshot> after) {
            if (after.isEmpty()) return ContrastSearch.Verdict.NOT_COMPARABLE;
            Verdict verdict =
                rule.evaluate(runtime, context, before, new Trial.Observed(outcome, after.get()));
            return ContrastSearch.Verdict.valueOf(verdict.name());
          }
        };
    return run(version, source, recording, rule, replay, limits, judgement);
  }

  private static PortableSearch run(
      String version,
      CallRecord source,
      List<CallRecord> recording,
      Rule rule,
      IsolatedReplay replay,
      Limits limits,
      Judgement judgement) {
    Map<Long, CallRecord> byId = new HashMap<>();
    byId.put(source.id(), source);
    for (CallRecord call : recording) {
      CallRecord prior = byId.putIfAbsent(call.id(), call);
      if (prior != null && !prior.equals(call))
        throw new IllegalArgumentException("two calls have the ID " + call.id());
    }
    ContrastSearch.Result result =
        ContrastSearch.find(source, recording, judgement, replay, limits);
    return new PortableSearch(
        result, evidence(version, source, byId, rule, replay, limits, result));
  }

  private static Evidence evidence(
      String version,
      CallRecord source,
      Map<Long, CallRecord> byId,
      Rule rule,
      IsolatedReplay replay,
      Limits limits,
      ContrastSearch.Result result) {
    List<CallRecord> calls = new ArrayList<>(List.of(source));
    List<Trial> trials = new ArrayList<>();
    for (ContrastSearch.Trial trial : result.trials()) {
      CallRecord context = source;
      if (trial.origin() == Origin.CONTROL || trial.origin() == Origin.INVERSE) {
        context = Objects.requireNonNull(byId.get(trial.donorId().orElseThrow()));
        if (!calls.contains(context)) calls.add(context);
      }
      trials.add(trial(context.id(), trial));
    }
    String notes =
        "%s %s, %s, seed %d. Search testimony: %s (%d donor plans)"
            .formatted(
                result.status(),
                result.strength(),
                limits,
                limits.seed(),
                result.stop(),
                result.donors());
    return new Evidence(
        List.of(version),
        replay.worker().immutableOrder(),
        calls,
        rule,
        trials,
        claims(source, byId, result),
        notes);
  }

  private static Trial trial(long call, ContrastSearch.Trial trial) {
    Trial.Result seen;
    if (trial.replay() instanceof Replay.Observed actual)
      seen = new Trial.Observed(actual.outcome(), actual.after().orElseThrow());
    else seen = new Trial.NotComparable(((Replay.NotComparable) trial.replay()).reason());
    String donor = trial.donorId().isPresent() ? " of call " + trial.donorId().getAsLong() : "";
    return new Trial(
        0,
        call,
        trial.before(),
        Trial.Policy.valueOf(trial.replay().policy().name()),
        seen,
        Verdict.valueOf(trial.verdict().name()),
        trial.origin() + donor);
  }

  /** Exactly what the search says it found. Whether that follows is for the checker to decide. */
  private static List<Claim> claims(
      CallRecord source, Map<Long, CallRecord> byId, ContrastSearch.Result result) {
    if (result.status() == Status.BASELINE_FAILED) return List.of();
    List<Claim> claims = new ArrayList<>(List.of(new Claim.Reproduces(0, source.id())));
    for (ContrastSearch.Contrast contrast : result.contrasts()) {
      Change change = change(source, byId, contrast.hit());
      claims.add(
          contrast.minimal() ? new Claim.FlipsMinimally(0, change) : new Claim.Flips(0, change));
      if (result.strength() == Strength.REVERSED
          && result.best().orElseThrow().equals(contrast.hit())) {
        long control = result.trials().get(result.trials().size() - 1).donorId().orElseThrow();
        claims.add(new Claim.Reverses(0, change, control));
      }
    }
    return claims;
  }

  /** The edits of a trial of the source, written out with their places. */
  private static Change change(
      CallRecord source, Map<Long, CallRecord> byId, ContrastSearch.Trial trial) {
    Snapshot target =
        trial.donorId().isPresent()
            ? Objects.requireNonNull(byId.get(trial.donorId().getAsLong())).before()
            : trial.before();
    Difference plan = Difference.between(source.before(), target);
    List<Edit> edits = new ArrayList<>();
    int index = 0;
    // The trial's edits are a subsequence of the plan.
    for (var edit : trial.edits()) {
      while (!plan.edits().get(index).equals(edit)) index++;
      edits.add(explicit(edit, plan.place(index++)));
    }
    return new Change(source.id(), plan.joint(), edits);
  }

  /** All edits that lead from a recorded call to a state. */
  public static Change change(CallRecord source, Snapshot target) {
    Difference plan = Difference.between(source.before(), target);
    List<Edit> edits = new ArrayList<>();
    for (int i : plan.indices()) edits.add(explicit(plan.edits().get(i), plan.place(i)));
    return new Change(source.id(), plan.joint(), edits);
  }

  private static Edit explicit(
      cz.cuni.mff.d3s.autodebugger.contrast.Edit edit, Difference.Place place) {
    if (edit instanceof cz.cuni.mff.d3s.autodebugger.contrast.Edit.Text text)
      return new Edit.Text(place.owner(), text.from(), text.to());
    return new Edit.Splice(place.owner(), place.slot(), place.from(), place.to());
  }
}
