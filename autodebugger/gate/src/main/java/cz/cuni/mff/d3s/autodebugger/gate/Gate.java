package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;

import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.fixcheck.*;
import cz.cuni.mff.d3s.autodebugger.gate.Contracts.Contract;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

/** Predicate code and the classes it uses are trusted and fixed for both sides. */
public record Gate(
    List<Path> oldPath, List<Path> newPath, List<Path> predicatePath, Duration timeout) {
  public Gate {
    oldPath = List.copyOf(oldPath);
    newPath = List.copyOf(newPath);
    predicatePath = List.copyOf(predicatePath);
    if (oldPath.isEmpty() || newPath.isEmpty())
      throw new IllegalArgumentException("Expected two nonempty paths");
  }

  public record Example(
      long id,
      MethodRef method,
      Snapshot before,
      Observation old,
      Observation proposed,
      Optional<FixReport.Change> difference) {}

  public record Witness(
      Contract removed, long id, boolean mutated, Outcome outcome, Snapshot after) {}

  public record Counts(int unchanged, int changed, int unknown, int unfaithful, long dropped) {}

  public record PermissionUse(
      MethodRef target, int unchanged, OptionalLong firstUnchanged, boolean coveredByContract) {}

  public record TimingsNanos(long replays, long predicates, long mutations, long ratchet) {}

  public record Report(
      Verdict verdict,
      Binding binding,
      History history,
      Optional<Example> example,
      Contracts contracts,
      Facts facts,
      List<Witness> witnesses,
      List<String> structure,
      Counts totals,
      List<PermissionUse> permissionUse,
      TimingsNanos timingsNanos) {}

  public record Result(Report report, Evidence evidence) {}

  public record History(String head, List<String> known) {
    public History {
      known = List.copyOf(known);
    }
  }

  public Result check(Calls source, Contracts contracts) throws IOException {
    return check(source, contracts, Optional.empty());
  }

  public Result check(Calls source, Contracts contracts, Optional<History> previous)
      throws IOException {
    var trace = source.trace();
    String hash = trace.isPresent() ? Binding.file(trace.get()) : "";
    var recording = source.read();
    var binding = Binding.of(this, contracts, trace.isPresent() ? hash : Binding.batch(recording));
    var history = previous.orElseGet(() -> new History(binding.base(), List.of()));
    var delta = Bytecode.compare(oldPath, newPath);
    var paths = new ArrayList<>(oldPath);
    paths.addAll(predicatePath);
    var proposal = new ArrayList<>(newPath);
    proposal.addAll(predicatePath);
    try (var predicates =
            new Replayer(
                proposal,
                recording.crossings(),
                timeout,
                oldPath,
                Set.of(),
                recording.immutableOrder());
        var baseline =
            new Replayer(
                paths,
                recording.crossings(),
                timeout,
                oldPath,
                Set.of(),
                recording.immutableOrder());
        var code = new StableCode(paths, proposal, binding)) {
      var survey = new Survey(contracts, predicates, baseline, recording.immutableOrder());
      long start = System.nanoTime();
      var comparison =
          new FixCheck(oldPath, newPath, timeout, Optional.empty())
              .check(recording, Set.copyOf(delta.changed()), survey);
      long comparisons = System.nanoTime() - start;
      long replays = comparisons - survey.testing;
      survey.challengeUnchanged();
      long ratchetStart = System.nanoTime();
      var witnesses = new ArrayList<Witness>();
      List<Ratchet> ratchet = new ArrayList<>();
      for (var c : contracts.before())
        ratchet.add(
            Comparison.search(
                c, contracts.after(), recording.calls(), baseline, predicates, code, witnesses));
      long ratchetNanos = System.nanoTime() - ratchetStart;
      List<String> problems = new ArrayList<>(recording.problems());
      if (!binding.equals(
          Binding.of(
              this,
              contracts,
              trace.isPresent() ? Binding.file(trace.get()) : binding.recording())))
        problems.add("Inputs changed during evaluation");
      var facts =
          new Facts(
              survey.rows,
              recording.dropped(),
              problems,
              survey.tests.stream().map(Challenges::summary).toList(),
              ratchet,
              delta.changed(),
              delta.changed().stream().filter(survey.entered::contains).toList(),
              source.shortfalls());
      var verdict = Policy.decide(facts, binding, history);
      var example =
          verdict.objections().stream()
              .flatMapToLong(o -> o.call().stream())
              .mapToObj(survey.examples::get)
              .filter(Objects::nonNull)
              .findFirst();
      var totals = comparison.report().totals();
      var report =
          new Report(
              verdict,
              binding,
              history,
              example,
              contracts,
              facts,
              List.copyOf(witnesses),
              delta.structure(),
              new Counts(
                  totals.unchanged(),
                  totals.changed(),
                  totals.unknown(),
                  totals.unfaithful(),
                  totals.dropped()),
              survey.uses(),
              new TimingsNanos(
                  replays, survey.testing - survey.mutating(), survey.mutating(), ratchetNanos));
      var proof = comparison.evidence();
      return new Result(
          report,
          new Evidence(
              proof.versions(),
              proof.order(),
              proof.calls(),
              proof.rule(),
              proof.trials(),
              proof.claims(),
              "Only the comparable calls are claimed. The gate decision is not certified. "
                  + report.totals()
                  + " "
                  + binding));
    }
  }

  private static final class Survey implements FixCheck.Listener {
    private final List<Challenges> tests = new ArrayList<>();
    private final Map<MethodRef, List<Challenges>> contracts = new HashMap<>();
    private final Map<MethodRef, Challenges> permissions = new LinkedHashMap<>();
    private long testing;
    private final List<Row> rows = new ArrayList<>();
    private final Map<Long, Example> examples = new HashMap<>();
    private final Set<MethodRef> entered = new HashSet<>();

    private long mutating() {
      return tests.stream().mapToLong(Challenges::mutationNanos).sum();
    }

    private List<PermissionUse> uses() {
      return permissions.entrySet().stream()
          .map(e -> e.getValue().usage(contracts.containsKey(e.getKey())))
          .toList();
    }

    private void challengeUnchanged() {
      long start = System.nanoTime();
      permissions.values().forEach(Challenges::challengeUnchanged);
      testing += System.nanoTime() - start;
    }

    private final Optional<TraceEvent.ImmutableOrder> order;

    Survey(
        Contracts policy,
        Replayer predicates,
        Replayer baseline,
        Optional<TraceEvent.ImmutableOrder> order) {
      this.order = order;
      for (var p : policy.permissions()) {
        var relation =
            new Challenges(p.target(), p.relation(), Optional.of(p.scope()), true, baseline);
        tests.add(relation);
        permissions.put(p.target(), relation);
      }
      for (var c : policy.after()) {
        var test =
            new Challenges(
                c.target(),
                c.predicate(),
                Optional.empty(),
                !policy.before().contains(c),
                predicates);
        contracts.computeIfAbsent(c.target(), m -> new ArrayList<>()).add(test);
        tests.add(test);
      }
    }

    @Override
    public void compared(
        CallRecord call, FixReport.Row row, Observation old, Replayer.Execution next) {
      examples.put(
          call.id(),
          new Example(
              call.id(), call.method(), call.before(), old, next.observation(), row.difference()));
      entered.addAll(next.entered());
      String key = Binding.key(call, order);
      if (row.status() == FixReport.Status.UNKNOWN || row.status() == FixReport.Status.UNFAITHFUL) {
        rows.add(new Row(call.id(), key, row.status(), row.reason(), Optional.empty(), List.of()));
        return;
      }
      var permission = permissions.get(call.method());
      var active = contracts.getOrDefault(call.method(), List.of());
      if (permission == null && active.isEmpty()) {
        rows.add(new Row(call.id(), key, row.status(), row.reason(), Optional.empty(), List.of()));
        return;
      }
      long start = System.nanoTime();
      var seen = (Observation.Observed) next.observation();
      var updated = Mutations.with(call, seen.outcome(), seen.after());
      Optional<Reading> allowed = Optional.empty();
      if (permission != null) {
        if (row.status() == FixReport.Status.CHANGED) {
          var actual = (Observation.Observed) old;
          var original = Mutations.with(call, actual.outcome(), actual.after());
          allowed = Optional.of(permission.test(original, updated));
        } else permission.unchanged(updated);
      }
      var readings = active.stream().map(t -> t.test(call, updated)).toList();
      testing += System.nanoTime() - start;
      rows.add(new Row(call.id(), key, row.status(), row.reason(), allowed, readings));
    }
  }
}
