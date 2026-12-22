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
    var recording = Recording.read(trace, selected);
    var rows = new ArrayList<Row>();
    var proof = new Testimony();
    try (var old = new Replayer(oldPath, recording.crossings(), timeout, oldPath);
        var next = new Replayer(newPath, recording.crossings(), timeout, oldPath);
        var predicates = new Replayer(oldPath, recording.crossings(), timeout, oldPath)) {
      for (CallRecord call : recording.calls()) {
        var before = old.observe(call);
        var after = next.observe(call);
        var answer =
            condition
                .map(p -> Condition.evaluate(call, p, predicates))
                .orElse(new Condition.Result(Answer.NOT_REQUESTED, ""));
        rows.add(compare(call, before, after, answer, proof));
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
    boolean changed = proposed instanceof Verdict.Diverged;
    var problem = proof.include(call, left, right, changed);
    if (problem.isPresent()) return failed(call, Status.UNKNOWN, problem.get(), answer);
    var difference =
        proposed instanceof Verdict.Diverged d
            ? Optional.of(FirstChange.between(left, right, d.path()))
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
