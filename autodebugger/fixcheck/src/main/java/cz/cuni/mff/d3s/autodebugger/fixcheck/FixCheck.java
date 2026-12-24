package cz.cuni.mff.d3s.autodebugger.fixcheck;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.*;

import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.HashOrder;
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

  /**
   * The rows, and what supports them.
   *
   * @param rebased calls compared from what the old version does now, which a strict check refuses
   */
  public record Result(FixReport report, Evidence evidence, List<Rebased> rebased) {
    public Result {
      rebased = List.copyOf(rebased);
    }
  }

  public Result check(Path trace, Predicate<MethodRef> selected) {
    return check(Recording.read(trace, selected), Set.of(), (call, row, old, next) -> {});
  }

  @FunctionalInterface
  public interface Listener {
    void compared(CallRecord call, Row row, Observation old, Replayer.Execution next);
  }

  /** Also expose unsuccessful observations, for which the evidence contains no trial. */
  public Result check(Recording recording, Set<MethodRef> watched, Listener listener) {
    return check(recording, watched, listener, false);
  }

  /**
   * The same, optionally with another baseline for calls that do not reproduce.
   *
   * @param rebase compare a call that the old version does not reproduce, but repeats, from the
   *     repeated behaviour. The listener then gets the call with that behaviour
   */
  public Result check(
      Recording recording, Set<MethodRef> watched, Listener listener, boolean rebase) {
    var moved = new ArrayList<Rebased>();
    var rows = new ArrayList<Row>();
    var added = new TreeMap<AddedField, Integer>(ORDER);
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
        // A second opinion from another JVM, which starts only if a call diverges.
        var again =
            new Replayer(
                oldPath,
                recording.crossings(),
                timeout,
                oldPath,
                Set.of(),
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
        CallRecord base = call;
        Row row = compare(call, Optional.empty(), before, after.observation(), answer, proof);
        if (rebase && (row.status() == Status.UNFAITHFUL || row.status() == Status.UNKNOWN)) {
          var rebased = Rebased.of(call, before, again, row);
          if (rebased.isPresent()) {
            moved.add(rebased.get());
            base = rebased.get().call();
            row = compare(call, rebased, before, after.observation(), answer, proof);
          }
        }
        rows.add(row);
        if (row.status() == Status.UNCHANGED || row.status() == Status.CHANGED)
          for (var field : ((Observation.Observed) after.observation()).added())
            added.merge(field, 1, Integer::sum);
        if (row.status() == Status.CHANGED) {
          // Whoever judges a change must see all of it, and nothing that was not compared.
          var seen = (Observation.Observed) after.observation();
          before = sorted((Observation.Observed) before, seen).named();
          after = new Replayer.Execution(sorted(seen, seen).named(), after.entered());
        }
        listener.compared(base, row, before, after);
      }
    }
    var report =
        FixReport.of(rows, recording.dropped(), recording.problems(), condition, uses(added));
    return new Result(report, proof.finish(recording.calls(), report), moved);
  }

  /** The evidence keeps the record of the call, also when a re-based one stands for it here. */
  private static Row compare(
      CallRecord call,
      Optional<Rebased> rebased,
      Observation old,
      Observation next,
      Condition.Result answer,
      Testimony proof) {
    CallRecord base = rebased.map(Rebased::call).orElse(call);
    Verdict baseline = Replayer.compare(base, old);
    Verdict proposed = Replayer.compare(base, next);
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
    var right = (Observation.Observed) next;
    var left = sorted((Observation.Observed) old, right);
    right = sorted(right, right);
    // The recording cannot tell a change from what another thread did. The old version can.
    Verdict versions = Replayer.compare(left, right);
    if (versions instanceof Verdict.NotComparable failure)
      return failed(call, Status.UNKNOWN, "Old and new version: " + failure.reason(), answer);
    boolean changed = versions instanceof Verdict.Diverged;
    var problem =
        proof.include(
            call,
            rebased.map(Rebased::again),
            (Observation.Observed) old,
            (Observation.Observed) next,
            changed);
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

  private static final Comparator<AddedField> ORDER =
      Comparator.comparing(AddedField::declaringClass).thenComparing(AddedField::name);

  private static List<AddedUse> uses(SortedMap<AddedField, Integer> added) {
    return added.entrySet().stream()
        .map(e -> new AddedUse(e.getKey().declaringClass(), e.getKey().name(), e.getValue()))
        .toList();
  }

  /** The order of hash containers depends on the hash, and that on fields the new version added. */
  private static Observation.Observed sorted(Observation.Observed seen, Observation.Observed next) {
    if (next.added().isEmpty()) return seen;
    Set<String> classes = new HashSet<>();
    next.added().forEach(field -> classes.add(field.declaringClass()));
    return new Observation.Observed(
        HashOrder.without(classes, seen.outcome()),
        HashOrder.without(classes, seen.after()),
        seen.policy(),
        seen.gaps(),
        seen.unread(),
        seen.unsaved(),
        seen.added());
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
