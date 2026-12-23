package cz.cuni.mff.d3s.autodebugger.fixcheck;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.*;

import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;

/** Strict differential replay. Supply overlays first in the new class path. */
public record FixCheck(
    List<Path> oldPath, List<Path> newPath, Duration timeout, Optional<JavaProperty> condition) {
  public FixCheck {
    oldPath = List.copyOf(oldPath);
    newPath = List.copyOf(newPath);
  }

  public record Result(FixReport report, Evidence evidence) {}

  public Result check(Path trace, Predicate<MethodRef> selected) {
    return check(Recording.read(trace, selected), Set.of(), (call, row, old, next) -> {});
  }

  @FunctionalInterface
  public interface Listener {
    void compared(CallRecord call, Row row, Observation old, Replayer.Execution next);
  }

  /** Also expose unsuccessful observations, for which the evidence contains no trial. */
  public Result check(Recording recording, Set<MethodRef> watched, Listener listener) {
    var rows = new ArrayList<Row>();
    var proof = new Testimony(recording.immutableOrder());
    try (var old =
            new Replayer(
                oldPath,
                recording.crossings(),
                timeout,
                oldPath,
                Set.of(),
                recording.immutableOrder());
        var next =
            new Replayer(
                newPath,
                recording.crossings(),
                timeout,
                oldPath,
                watched,
                recording.immutableOrder());
        var predicates =
            new Replayer(
                oldPath,
                recording.crossings(),
                timeout,
                oldPath,
                Set.of(),
                recording.immutableOrder())) {
      for (CallRecord call : recording.calls()) {
        var before = old.observe(call);
        var after = next.measure(call);
        var answer =
            condition
                .map(p -> Condition.evaluate(call, p, predicates))
                .orElse(new Condition.Result(Answer.NOT_REQUESTED, ""));
        Row row = compare(call, before, after.observation(), answer, proof);
        rows.add(row);
        if (row.status() == Status.CHANGED) {
          // Whoever judges a change must see all of it.
          before = ((Observation.Observed) before).named();
          var seen = (Observation.Observed) after.observation();
          after = new Replayer.Execution(seen.named(), after.entered());
        }
        listener.compared(call, row, before, after);
      }
    }
    var report = FixReport.of(rows, recording.dropped(), recording.problems(), condition);
    return new Result(report, proof.finish(recording.calls(), report));
  }

  private static Row compare(
      CallRecord call,
      Observation old,
      Observation next,
      Condition.Result answer,
      Testimony proof) {
    Verdict baseline = Replayer.compare(call, old);
    Verdict proposed = Replayer.compare(call, next);
    List<String> reasons = new ArrayList<>();
    if (baseline instanceof Verdict.Diverged difference)
      reasons.add("Old version differs from recording at " + difference.path());
    if (baseline instanceof Verdict.NotComparable failure)
      reasons.add("Old version: " + failure.reason());
    if (proposed instanceof Verdict.NotComparable failure)
      reasons.add("New version: " + failure.reason());
    if (!reasons.isEmpty())
      return failed(
          call,
          baseline instanceof Verdict.Diverged ? Status.UNFAITHFUL : Status.UNKNOWN,
          String.join(" / ", reasons),
          answer);
    var left = (Observation.Observed) old;
    var right = (Observation.Observed) next;
    // The recording cannot tell a change from what another thread did. The old version can.
    Verdict versions = Replayer.compare(left, right);
    if (versions instanceof Verdict.NotComparable failure)
      return failed(call, Status.UNKNOWN, "Old and new version: " + failure.reason(), answer);
    boolean changed = versions instanceof Verdict.Diverged;
    var problem = proof.include(call, left, right, changed);
    if (problem.isPresent()) return failed(call, Status.UNKNOWN, problem.get(), answer);
    var difference =
        versions instanceof Verdict.Diverged d
            ? Optional.of(FirstChange.between(left.named(), right.named(), d.path()))
            : Optional.<Change>empty();
    return new Row(
        call.id(),
        call.method(),
        changed ? Status.CHANGED : Status.UNCHANGED,
        difference,
        "",
        left.gaps().count(),
        answer.answer(),
        answer.reason());
  }

  private static Row failed(
      CallRecord call, Status status, String reason, Condition.Result answer) {
    return new Row(
        call.id(),
        call.method(),
        status,
        Optional.empty(),
        reason,
        0,
        answer.answer(),
        answer.reason());
  }
}
