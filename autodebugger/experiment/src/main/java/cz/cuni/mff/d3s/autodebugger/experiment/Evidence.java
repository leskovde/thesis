package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Strength;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Trial;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Verdict;
import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.contrast.Edit;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;

/** A portable search transcript. Claims remain untrusted when loaded. */
public record Evidence(
    CallRecord source,
    List<CallRecord> recording,
    Rule judgement,
    Limits limits,
    List<Step> trials,
    int bestIndex,
    Status status,
    Strength strength) {
  public Evidence {
    recording = List.copyOf(recording);
    trials = List.copyOf(trials);
  }

  public record Selection(int index, String path) {}

  public record Step(
      Origin origin,
      OptionalLong donorId,
      List<Selection> edits,
      Snapshot before,
      Replay.Result observation,
      Verdict verdict) {
    public Step {
      edits = List.copyOf(edits);
    }
  }

  /** Bind the portable rule to the actual run, including failed searches. */
  public static Evidence search(
      CallRecord source,
      List<CallRecord> recording,
      Rule judgement,
      IsolatedReplay replay,
      Limits limits) {
    List<CallRecord> inputs =
        recording.stream()
            .filter(c -> c.method().equals(source.method()) && !c.equals(source))
            .toList();
    Map<Long, CallRecord> byId = new HashMap<>();
    byId.put(source.id(), source);
    for (CallRecord call : inputs) {
      CallRecord prior = byId.putIfAbsent(call.id(), call);
      if (prior != null) throw new IllegalArgumentException("Duplicate session ID");
    }
    ContrastSearch.Result result = ContrastSearch.find(source, inputs, judgement, replay, limits);
    List<Step> steps = new ArrayList<>();
    for (Trial trial : result.trials()) {
      steps.add(
          new Step(
              trial.origin(),
              trial.donorId(),
              selections(source, byId, trial),
              trial.before(),
              trial.replay(),
              trial.verdict()));
    }
    return new Evidence(
        source,
        inputs,
        judgement,
        limits,
        steps,
        result.best().map(result.trials()::indexOf).orElse(-1),
        result.status(),
        result.strength());
  }

  // Plan indices are stable even when selected edits jointly change reachability or shift a slot.
  private static List<Selection> selections(
      CallRecord source, Map<Long, CallRecord> calls, Trial trial) {
    if (trial.edits().isEmpty()) return List.of();
    Snapshot from = source.before();
    Snapshot to = trial.before();
    if (trial.donorId().isPresent()) {
      Snapshot donor = Objects.requireNonNull(calls.get(trial.donorId().getAsLong())).before();
      if (trial.origin() == Origin.INVERSE) {
        from = donor;
        to = source.before();
      } else to = donor;
    }
    Difference plan = Difference.between(from, to);
    int index = 0;
    List<Selection> selected = new ArrayList<>();
    for (Edit edit : trial.edits()) {
      while (index < plan.edits().size() && !plan.edits().get(index).equals(edit)) index++;
      if (index == plan.edits().size())
        throw new IllegalStateException("Missing edit in original plan");
      selected.add(new Selection(index++, edit.path()));
    }
    return selected;
  }
}
