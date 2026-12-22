package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.agent.*;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.experiment.*;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.scenarios.*;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import org.example.billing.Order;
import org.example.billing.Totals;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BillingStudyTest {
  private static final Launch BUGGY = Launch.of(Scenario.BILLING, Variant.BUGGY);
  private static final Duration TIMEOUT = Duration.ofSeconds(15);
  private static final MethodRef TOTALS =
      new MethodRef(
          "org.example.billing.VatTotalsCalculator",
          "totals",
          "(Lorg/example/billing/Order;)Lorg/example/billing/Totals;");
  private static final ContrastSearch.Limits LIMITS =
      new ContrastSearch.Limits(32, 1, Long.MAX_VALUE, 71);

  private record Sample(List<CallRecord> recorded, List<CallRecord> wrong) {}

  private static Sample record(Path trace, int count) throws Exception {
    Set<String> complaints;
    try (var target = BUGGY.start()) {
      target.run(64);
      var config =
          new RecorderConfig(
              trace,
              List.of(MethodPattern.exactly(TOTALS)),
              new Budgets(20_000, 1_000_000, 100_000));
      try (var session = Recorder.attach(target.pid(), config)) {
        assertTrue(session.started().failed().isEmpty());
        target.run(2400);
        assertTrue(session.detach().notRestored().isEmpty());
      }
      complaints =
          target.complaints().stream()
              .filter(c -> c.kind().endsWith("_WRONG"))
              .map(c -> c.detail().split(" ", 2)[0])
              .collect(Collectors.toSet());
    }
    Map<Integer, CallRecord> calls = new TreeMap<>();
    try (var events = TraceFile.open(trace).events()) {
      events
          .filter(TraceEvent.CallRecorded.class::isInstance)
          .map(event -> ((TraceEvent.CallRecorded) event).call())
          .filter(CallRecord::isComplete)
          .forEach(
              call -> {
                assertEquals(TOTALS, call.method());
                int id = Integer.parseInt(new BillingInputs(call.before()).invoice().substring(4));
                assertNull(calls.put(id, call));
              });
    }
    var wrong =
        calls.values().stream()
            .filter(c -> complaints.contains(new BillingInputs(c.before()).invoice()))
            .limit(count)
            .toList();
    assertEquals(count, wrong.size());
    return new Sample(List.copyOf(calls.values()), wrong);
  }

  @Test
  void explainRealComplaints(@TempDir Path directory) throws Exception {
    int count = Boolean.getBoolean("billingStudy") ? 20 : 1;
    Sample sample = record(directory.resolve("billing.adbg"), count);
    System.out.printf(
        "billing complete=%d cohort=%d%n", sample.recorded().size(), sample.wrong().size());
    try (var primary = new Replayer(BUGGY.classPath(), TIMEOUT);
        var fixed = new Replayer(Launch.of(Scenario.BILLING, Variant.FIXED).classPath(), TIMEOUT)) {
      measure(
          directory,
          sample,
          new Rule.Agrees("fixed"),
          new IsolatedRerun(Map.of("buggy", primary, "fixed", fixed)));
    }
    List<Path> paths = new ArrayList<>(BUGGY.classPath());
    paths.add(
        Path.of(BillingProperty.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
    var trusted =
        JavaProperty.of(BillingProperty.class.getMethod("holds", Order.class, Totals.class));
    try (var primary = new Replayer(BUGGY.classPath(), TIMEOUT);
        var properties = new Replayer(paths, TIMEOUT)) {
      var binding = new IsolatedRerun.PropertyWorker(trusted, properties);
      measure(
          directory,
          sample,
          binding.rule(),
          new IsolatedRerun(Map.of("buggy", primary), Optional.of(binding)));
    }
  }

  private static void measure(
      Path directory, Sample sample, Rule.External rule, IsolatedRerun runtime) throws Exception {
    String mode = rule.getClass().getSimpleName();
    var replay =
        new IsolatedReplay(
            Objects.requireNonNull(runtime.workers().get("buggy")), CrossingPolicy.STRICT);
    Map<BillingScore, Integer> scores = new EnumMap<>(BillingScore.class);
    int minimal = 0;
    int accepted = 0;
    IntSummaryStatistics trials = new IntSummaryStatistics();
    System.out.println(rule);
    for (CallRecord source : sample.wrong()) {
      var order = new BillingInputs(source.before()).order();
      assertEquals(
          Verdict.MISS,
          rule.evaluate(
              runtime,
              source,
              source.before(),
              new Trial.Observed(source.outcome(), source.after())),
          order.number());
      List<CallRecord> pool =
          sample.recorded().stream().filter(c -> c.id() != source.id()).limit(24).toList();
      assertEquals(24, pool.size());
      PortableSearch search =
          PortableSearch.run("buggy", source, pool, rule, replay, runtime, LIMITS);
      Path file = directory.resolve(mode + "-" + order.number() + ".adce");
      EvidenceWriter.write(file, search.evidence());
      var loaded = EvidenceReader.read(file);
      assertFalse(Checker.check(loaded).allAccepted());
      Report report = Checker.check(loaded, runtime);
      boolean flip =
          loaded.claims().stream()
              .anyMatch(c -> c instanceof Claim.Flips || c instanceof Claim.FlipsMinimally);
      assertEquals(search.result().best().isPresent(), flip);
      var result = search.result();
      trials.accept(result.trials().size());
      System.out.printf(
          "%s %s %s trials=%d accepted=%s%n",
          mode,
          order.number(),
          result.status(),
          result.trials().size(),
          report.allAccepted() && result.best().isPresent());
      if (result.best().isEmpty()) continue;
      if (result.status() == ContrastSearch.Status.ONE_MINIMAL) minimal++;
      if (report.allAccepted()) accepted++;
      else System.out.println(report);
      var hit = result.best().orElseThrow();
      var changed = new BillingInputs(hit.before()).order();
      var paths =
          hit.edits().stream().map(cz.cuni.mff.d3s.autodebugger.contrast.Edit::path).toList();
      BillingScore score = BillingScore.of(order, changed, paths);
      scores.merge(score, 1, Integer::sum);
      System.out.printf(
          "%s %s %s %s donor=%s%n", mode, order.number(), score, hit.edits(), hit.donorId());
      if (score == BillingScore.OTHER) {
        var actual = (Replay.Observed) hit.replay();
        System.out.printf(
            "misleading %s %s -> %s %s%n%s%n",
            order,
            BillingInputs.totals(source.outcome()),
            changed,
            BillingInputs.totals(actual.outcome()),
            report);
      }
    }
    System.out.printf(
        "billing %s minimal=%d accepted=%d scores=%s %s%n",
        mode, minimal, accepted, scores, trials);
    assertTrue(accepted > 0, "expected at least one independently checked flip");
  }
}
