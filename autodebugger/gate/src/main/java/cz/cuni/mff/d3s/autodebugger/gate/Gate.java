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

  public record Report(
      Verdict verdict,
      Optional<Example> example,
      Contracts contracts,
      Facts facts,
      List<Witness> witnesses,
      List<String> structure,
      Counts totals) {}

  public record Result(Report report, Evidence evidence) {}

  public Result check(Calls source, Contracts contracts) throws IOException {
    var recording = source.read();
    var delta = Bytecode.compare(oldPath, newPath);
    var paths = new ArrayList<>(oldPath);
    paths.addAll(predicatePath);
    try (var predicates = new Replayer(paths, recording.crossings(), timeout)) {
      var survey = new Survey(contracts, predicates);
      var comparison =
          new FixCheck(oldPath, newPath, timeout, Optional.empty())
              .check(recording, Set.copyOf(delta.changed()), survey);
      var witnesses = new ArrayList<Witness>();
      var ratchet =
          contracts.before().stream()
              .map(
                  c ->
                      Comparison.search(
                          c, contracts.after(), recording.calls(), predicates, witnesses))
              .toList();
      var facts =
          new Facts(
              survey.rows,
              recording.dropped(),
              recording.problems(),
              survey.tests.stream().map(Challenges::summary).toList(),
              ratchet,
              delta.changed(),
              delta.changed().stream().filter(survey.entered::contains).toList());
      var verdict = Policy.decide(facts);
      var example =
          verdict.objections().stream()
              .findFirst()
              .flatMap(
                  o ->
                      o.call().isPresent()
                          ? Optional.ofNullable(survey.examples.get(o.call().getAsLong()))
                          : Optional.empty());
      var totals = comparison.report().totals();
      var report =
          new Report(
              verdict,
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
                  totals.dropped()));
      var proof = comparison.evidence();
      return new Result(
          report,
          new Evidence(
              proof.versions(),
              proof.calls(),
              proof.rule(),
              proof.trials(),
              proof.claims(),
              "Only the comparable calls are claimed. The gate decision is not certified. "
                  + report.totals()));
    }
  }

  private static final class Survey implements FixCheck.Listener {
    private final List<Challenges> tests = new ArrayList<>();
    private final Map<MethodRef, List<Challenges>> contracts = new HashMap<>();
    private final Optional<PermissionTests> permission;
    private final List<Row> rows = new ArrayList<>();
    private final Map<Long, Example> examples = new HashMap<>();
    private final Set<MethodRef> entered = new HashSet<>();

    private record PermissionTests(MethodRef target, Challenges scope, Challenges required) {}

    Survey(Contracts policy, Replayer predicates) {
      permission =
          policy
              .permission()
              .map(
                  p -> {
                    var scope =
                        new Challenges(p.target(), p.mayChange(), Role.MAY_CHANGE, predicates);
                    var required =
                        new Challenges(p.target(), p.required(), Role.REQUIRED, predicates);
                    tests.add(scope);
                    tests.add(required);
                    return new PermissionTests(p.target(), scope, required);
                  });
      for (var c : policy.after()) {
        var test = new Challenges(c.target(), c.predicate(), Role.CONTRACT, predicates);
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
      if (row.status() == FixReport.Status.UNKNOWN || row.status() == FixReport.Status.UNFAITHFUL) {
        rows.add(
            new Row(
                call.id(),
                row.status(),
                row.reason(),
                Optional.empty(),
                Optional.empty(),
                List.of()));
        return;
      }
      var seen = (Observation.Observed) next.observation();
      var updated = Mutations.with(call, seen.outcome(), seen.after());
      var allowed = permission.filter(p -> p.target().equals(call.method()));
      var scope = allowed.map(p -> p.scope().test(call, updated));
      var required =
          scope
              .filter(s -> s.result().answer() == FixReport.Answer.HOLDS)
              .map(s -> allowed.orElseThrow().required().test(call, updated));
      var readings =
          contracts.getOrDefault(call.method(), List.of()).stream()
              .map(t -> t.test(call, updated))
              .toList();
      rows.add(new Row(call.id(), row.status(), row.reason(), scope, required, readings));
    }
  }
}
