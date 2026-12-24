package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.agent.Budgets;
import cz.cuni.mff.d3s.autodebugger.agent.MethodPattern;
import cz.cuni.mff.d3s.autodebugger.agent.Recorder;
import cz.cuni.mff.d3s.autodebugger.agent.RecorderConfig;
import cz.cuni.mff.d3s.autodebugger.agent.SessionSummary;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.replay.Verdict;
import cz.cuni.mff.d3s.autodebugger.scenarios.GroundTruthCall;
import cz.cuni.mff.d3s.autodebugger.scenarios.Jdk;
import cz.cuni.mff.d3s.autodebugger.scenarios.Launch;
import cz.cuni.mff.d3s.autodebugger.scenarios.RecordingText;
import cz.cuni.mff.d3s.autodebugger.scenarios.Scenario;
import cz.cuni.mff.d3s.autodebugger.scenarios.Variant;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Attaches to each scenario while it runs and checks the recording against its ground truth. */
class LiveScenarioTest {
  private static final int BEFORE = 500;
  private static final int WHILE_ATTACHED = 1_000;
  private static final int REPLAYS_PER_METHOD = 60;
  private static final Budgets GENEROUS = new Budgets(20_000, 1_000_000, 100_000);

  private record Run(
      List<GroundTruthCall> truth,
      int truthAfterDetach,
      SessionSummary summary,
      List<TraceEvent> events,
      List<Path> classPath) {}

  private Run record(Scenario scenario, Path directory) throws Exception {
    Path trace = directory.resolve(scenario + ".adbg");
    try (var target = Launch.of(scenario, Variant.BUGGY).on(Jdk.of(21)).start()) {
      target.run(BEFORE);
      List<GroundTruthCall> earlier = target.groundTruth();
      List<MethodPattern> probes =
          earlier.stream()
              .map(GroundTruthCall::method)
              .distinct()
              .map(MethodPattern::exactly)
              .toList();
      SessionSummary summary;
      try (var session =
          Recorder.attach(target.pid(), new RecorderConfig(trace, probes, GENEROUS))) {
        assertEquals(List.of(), session.started().failed());
        target.run(WHILE_ATTACHED);
        summary = session.detach();
      }
      List<GroundTruthCall> during = target.groundTruth();
      target.run(BEFORE);
      int all = target.groundTruth().size();
      try (var events = TraceFile.open(trace).events()) {
        return new Run(
            during.subList(earlier.size(), during.size()),
            all - during.size(),
            summary,
            events.toList(),
            target.classPath());
      }
    }
  }

  @ParameterizedTest
  @EnumSource(Scenario.class)
  void recordsWhatHappenedAndReplaysIt(Scenario scenario, @TempDir Path directory)
      throws Exception {
    Run run = record(scenario, directory);
    List<CallRecord> calls =
        run.events.stream()
            .filter(TraceEvent.CallRecorded.class::isInstance)
            .map(event -> ((TraceEvent.CallRecorded) event).call())
            .toList();
    StringBuilder report = new StringBuilder("\n== " + scenario + ": " + run.summary + "\n");
    run.events.stream()
        .filter(e -> e instanceof TraceEvent.ProbeFailed || e instanceof TraceEvent.CallsDropped)
        .forEach(e -> report.append("  ").append(e).append('\n'));

    Map<String, Integer> balance = new HashMap<>();
    run.truth.forEach(call -> balance.merge(call.withoutScheduling(), 1, Integer::sum));
    calls.forEach(
        call -> balance.merge(RecordingText.of(call, 0).withoutScheduling(), -1, Integer::sum));
    balance.values().removeIf(count -> count == 0);
    report.append("  truth ").append(run.truth.size()).append(", recorded ").append(calls.size());
    report.append(", not recorded ").append(balance.size()).append('\n');

    Map<MethodRef, List<CallRecord>> byMethod =
        calls.stream().collect(Collectors.groupingBy(CallRecord::method));
    Map<String, List<Verdict>> verdicts = new HashMap<>();
    try (var worker = worker(run.classPath, run.classPath)) {
      if (scenario == Scenario.SHOP) comparePrices(worker, calls);
      byMethod.forEach(
          (method, some) -> {
            Map<String, Integer> outcomes = new TreeMap<>();
            int step = Math.max(1, some.size() / REPLAYS_PER_METHOD);
            for (int i = 0; i < some.size(); i += step) {
              CallRecord call = some.get(i);
              Verdict verdict = worker.replay(call);
              verdicts.computeIfAbsent(method.name(), name -> new ArrayList<>()).add(verdict);
              String text = verdict.toString();
              outcomes.merge(text.substring(0, Math.min(text.length(), 230)), 1, Integer::sum);
            }
            report.append("  ").append(method.className()).append('#').append(method.name());
            report.append(" (").append(some.size()).append(" calls, losses in ");
            report.append(some.stream().filter(call -> !call.isComplete()).count()).append(")\n");
            outcomes.forEach(
                (o, n) -> report.append("    ").append(n).append(" x ").append(o).append('\n'));
            some.stream()
                .flatMap(call -> call.losses().stream())
                .map(Object::toString)
                .distinct()
                .limit(3)
                .forEach(l -> report.append("    loss ").append(l).append('\n'));
          });
    }
    System.out.println(report);
    assertEquals(List.of(), run.summary.notRestored());
    assertTrue(run.truthAfterDetach > 0);
    assertFalse(calls.isEmpty());
    // Every record matches a call that happened, and every call without a record was declared.
    assertTrue(balance.values().stream().allMatch(count -> count > 0), "invented or altered calls");
    assertEquals(
        run.summary.droppedCalls(), balance.values().stream().mapToInt(count -> count).sum());
    switch (scenario) {
      case SHOP -> {
        allReproduced(verdicts, "unitCents");
        // A price from the cache needs no engine. Whether a call finds one depends on the others,
        // and so does whether another thread adds a price meanwhile.
        List<Verdict> quotes = verdicts.getOrDefault("quote", List.of());
        assertTrue(
            quotes.stream()
                .anyMatch(
                    quote ->
                        quote instanceof Verdict.Reproduced same
                            && same.gaps().places().contains("before/this.engine")));
        // The customers are in a Map.of, whose order of iteration no recording shows. It only
        // counts where another thread already made a difference.
        onlyKnownLimits(quotes, "before/this.engine.arg$1.calls", "before/this.customers");
      }
      case BILLING -> {
        allReproduced(verdicts, "totals");
        allReproduced(verdicts, "parse");
      }
      case LIBRARY -> {
        allReproduced(verdicts, "assess");
        // Both work on a connection, which the replayer stands in for. Its state stays a gap.
        List<Verdict> lent = verdicts.getOrDefault("lend", List.of());
        assertFalse(lent.isEmpty());
        lent.forEach(each -> assertInstanceOf(Verdict.Reproduced.class, each));
        // The fine calculation logs to a file. Replay can reach the branch map through it,
        // and must still refuse when its iteration order differs.
        onlyKnownLimits(
            verdicts.getOrDefault("giveBack", List.of()),
            "before/this.fines.arg$1.calls",
            "before/this.branches.byCode");
      }
      case WAREHOUSE -> {
        // One picker works on each shelf, so no other thread interferes.
        allReproduced(verdicts, "reserve");
        // Every reservation is logged, to a file.
        onlyKnownLimits(
            verdicts.getOrDefault("prepare", List.of()), "before/this.stock.val$journal.calls");
      }
    }
  }

  private static Replayer worker(List<Path> classPath, List<Path> recorded) {
    return new Replayer(classPath, Set.of(), Duration.ofSeconds(15), recorded);
  }

  private static void allReproduced(Map<String, List<Verdict>> verdicts, String method) {
    List<Verdict> all = verdicts.getOrDefault(method, List.of());
    assertFalse(all.isEmpty(), method);
    all.forEach(verdict -> assertEquals(new Verdict.Reproduced(), verdict, method));
  }

  private static boolean isReordered(Verdict verdict, String place) {
    return verdict instanceof Verdict.NotComparable failure
        && failure.reason().startsWith("Every JVM iterates")
        && failure.reason().endsWith(" " + place);
  }

  private static void onlyKnownLimits(List<Verdict> verdicts, String missing, String... reordered) {
    assertFalse(verdicts.isEmpty());
    for (Verdict verdict : verdicts)
      if (verdict instanceof Verdict.NotComparable failure)
        assertTrue(
            failure.gap().filter(gap -> gap.path().equals(missing)).isPresent()
                || Arrays.stream(reordered).anyMatch(place -> isReordered(verdict, place)),
            failure::toString);
  }

  // The cache bug is upstream. This probe sees only prices computed on cache misses.
  private static void comparePrices(Replayer buggy, List<CallRecord> calls) {
    var rule = new Rule.Agrees("fixed");
    Map<String, Integer> counts = new TreeMap<>();
    try (var fixed =
        worker(
            Launch.of(Scenario.SHOP, Variant.FIXED).classPath(),
            Launch.of(Scenario.SHOP, Variant.BUGGY).classPath())) {
      var runtime = new IsolatedRerun(Map.of("buggy", buggy, "fixed", fixed));
      for (CallRecord call :
          calls.stream()
              .filter(
                  c ->
                      c.method().className().equals("org.example.shop.RuleBasedPriceEngine")
                          && c.method().name().equals("unitCents"))
              .limit(20)
              .toList()) {
        Trial.Result result = runtime.run("buggy", call, call.before(), Trial.Policy.STRICT);
        String verdict =
            result instanceof Trial.Observed actual
                ? rule.evaluate(runtime, call, call.before(), actual).name()
                : "NOT_COMPARABLE";
        counts.merge(verdict, 1, Integer::sum);
      }
    }
    System.out.println("Shop unitCents agreement " + counts);
  }
}
