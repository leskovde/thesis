package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.agent.*;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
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
      new ContrastSearch.Limits(48, 24, Long.MAX_VALUE, 71, ContrastSearch.Mode.SEPARATE);

  private record Sample(int seed, List<CallRecord> recorded, List<CallRecord> wrong) {}

  private static Sample record(Path trace, int count, int seed) throws Exception {
    Set<String> complaints;
    try (var target = BUGGY.seeded(seed).start()) {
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
    return new Sample(seed, List.copyOf(calls.values()), wrong);
  }

  @Test
  void explainRealComplaints(@TempDir Path directory) throws Exception {
    boolean full = Boolean.getBoolean("billingStudy");
    var results = new BillingResults();
    for (int seed : full ? List.of(2, 3) : List.of(1)) {
      evaluate(
          Files.createDirectory(directory.resolve("seed-" + seed)), seed, full ? 20 : 1, results);
    }
    if (full) results.write(Path.of("build/reports/billing"));
  }

  private static void evaluate(Path directory, int seed, int count, BillingResults results)
      throws Exception {
    Sample sample = record(directory.resolve("billing.adbg"), count, seed);
    System.out.printf(
        "billing seed=%d complete=%d cohort=%d%n",
        seed, sample.recorded().size(), sample.wrong().size());
    try (var primary = new Replayer(BUGGY.classPath(), TIMEOUT);
        var fixed = new Replayer(Launch.of(Scenario.BILLING, Variant.FIXED).classPath(), TIMEOUT)) {
      measure(
          directory,
          results,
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
          results,
          sample,
          binding.rule(),
          new IsolatedRerun(Map.of("buggy", primary), Optional.of(binding)));
    }
  }

  private static void measure(
      Path directory,
      BillingResults results,
      Sample sample,
      Rule.External rule,
      IsolatedRerun runtime)
      throws Exception {
    String mode = rule.getClass().getSimpleName();
    var replay =
        new IsolatedReplay(
            Objects.requireNonNull(runtime.workers().get("buggy")), CrossingPolicy.STRICT);
    int accepted = 0;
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
      accepted += results.add(sample.seed(), mode, source, search.result(), report);
    }
    System.out.printf("seed=%d mode=%s accepted=%d%n", sample.seed(), mode, accepted);
    assertTrue(accepted > 0, "expected at least one independently checked flip");
  }
}
