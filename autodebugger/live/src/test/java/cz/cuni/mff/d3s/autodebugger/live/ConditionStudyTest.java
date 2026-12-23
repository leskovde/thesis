package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.agent.*;
import cz.cuni.mff.d3s.autodebugger.condition.*;
import cz.cuni.mff.d3s.autodebugger.condition.Refutation.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.Edit;
import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.experiment.*;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.PropertyWorker;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.scenarios.*;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.example.billing.Order;
import org.example.billing.Totals;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

/** Conditions of graded quality against a running program. The protocol is in CONDITIONS.md. */
class ConditionStudyTest {
  private static final Launch BUGGY = Launch.of(Scenario.BILLING, Variant.BUGGY);
  private static final Launch FIXED = Launch.of(Scenario.BILLING, Variant.FIXED);
  private static final MethodRef TOTALS =
      new MethodRef(
          "org.example.billing.VatTotalsCalculator",
          "totals",
          "(Lorg/example/billing/Order;)Lorg/example/billing/Totals;");

  /** In the order of the protocol. */
  private static final List<String> CONDITIONS =
      List.of(
          "Cash",
          "CashFraction",
          "NotCashFraction",
          "Always",
          "ExactTotals",
          "ExactPayable",
          "CashPriceFraction",
          "CashNetShifts",
          "ExactSixLines",
          "ExactCheap");

  private record Size(int development, int heldOut, List<String> conditions) {}

  private record Recordings(Path development, Path heldOut) {}

  @TestFactory
  Stream<DynamicTest> refuteConditions(@TempDir Path directory) {
    String seeds = System.getProperty("conditionSeeds", "");
    if (seeds.isEmpty()) {
      Size small = new Size(320, 320, List.of("Cash", "ExactTotals"));
      return Stream.of(DynamicTest.dynamicTest("small", () -> study(directory, 1, small)));
    }
    Size full = new Size(1200, 2400, CONDITIONS);
    return Arrays.stream(seeds.split(","))
        .map(Integer::parseInt)
        .map(seed -> DynamicTest.dynamicTest("seed " + seed, () -> study(directory, seed, full)));
  }

  private static Recordings record(Path directory, int seed, Size size) throws Exception {
    Path development = directory.resolve(seed + "-development.adbg");
    Path heldOut = directory.resolve(seed + "-held-out.adbg");
    try (var target = BUGGY.seeded(seed).start()) {
      target.run(64);
      record(target, development, size.development());
      record(target, heldOut, size.heldOut());
    }
    return new Recordings(development, heldOut);
  }

  private static void record(RunningTarget target, Path trace, int orders) throws Exception {
    var config =
        new RecorderConfig(
            trace, List.of(MethodPattern.exactly(TOTALS)), new Budgets(20_000, 1_000_000, 100_000));
    try (var session = Recorder.attach(target.pid(), config)) {
      assertTrue(session.started().failed().isEmpty());
      target.run(orders);
      assertTrue(session.detach().notRestored().isEmpty());
    }
  }

  private static List<CallRecord> calls(Path trace) {
    try (var events = TraceFile.open(trace).events()) {
      return events
          .filter(TraceEvent.CallRecorded.class::isInstance)
          .map(event -> ((TraceEvent.CallRecorded) event).call())
          .toList();
    }
  }

  private static Replayer worker(List<Path> path) {
    return new Replayer(path, Duration.ofSeconds(15));
  }

  /** Child JVMs of their own for the program, the judgement and the conditions. */
  private record Lab(Program program, Replayer untrusted, List<Replayer> all)
      implements AutoCloseable {
    static Lab open(boolean byVersion) throws Exception {
      Replayer primary = worker(BUGGY.classPath());
      Replayer untrusted = worker(BUGGY.classPath());
      if (byVersion) {
        Replayer fixed = worker(FIXED.classPath());
        var runtime = new IsolatedRerun(Map.of("buggy", primary, "fixed", fixed));
        Program program = new Program("buggy", new Rule.Agrees("fixed"), runtime);
        return new Lab(program, untrusted, List.of(primary, fixed, untrusted));
      }
      List<Path> paths = new ArrayList<>(BUGGY.classPath());
      paths.add(
          Path.of(
              BillingProperty.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
      Replayer properties = worker(paths);
      var binding =
          new PropertyWorker(
              JavaProperty.of(BillingProperty.class.getMethod("holds", Order.class, Totals.class)),
              properties);
      var runtime = new IsolatedRerun(Map.of("buggy", primary), Optional.of(binding));
      return new Lab(
          new Program("buggy", binding.rule(), runtime),
          untrusted,
          List.of(primary, properties, untrusted));
    }

    @Override
    public void close() {
      all.forEach(Replayer::close);
    }
  }

  private static void study(Path directory, int seed, Size size) throws Exception {
    Recordings files = record(directory, seed, size);
    List<String> rows = new ArrayList<>();
    for (boolean byVersion : List.of(true, false)) {
      String prefix = seed + (byVersion ? "\tversion" : "\tproperty");
      try (Lab lab = Lab.open(byVersion);
          Lab fresh = Lab.open(byVersion)) {
        judge(prefix, size, files, lab, fresh, rows);
      }
    }
    if (size.conditions().size() == CONDITIONS.size()) {
      Path results = Files.createDirectories(Path.of("build", "conditions"));
      Files.write(results.resolve("seed-" + seed + ".tsv"), rows);
    }
  }

  private static void judge(
      String prefix, Size size, Recordings files, Lab lab, Lab fresh, List<String> rows)
      throws Exception {
    Program program = lab.program();
    long start = System.nanoTime();
    Cohort cohort = Cohort.of(program, calls(files.development()));
    List<ConditionWorker> conditions = new ArrayList<>();
    for (String name : size.conditions()) {
      String source = Files.readString(Path.of("conditions", name + ".java"));
      conditions.add(
          new ConditionWorker(
              ConditionCompiler.compile(source, BUGGY.classPath(), TOTALS), lab.untrusted()));
    }
    List<Refutation> results = new ArrayList<>();
    for (ConditionWorker condition : conditions)
      results.add(Refuter.refute(program, cohort, condition, Refuter.Limits.DEFAULT));
    // Scored after all verdicts are fixed.
    var scores =
        HeldOut.open(files.heldOut(), files.development()).score(program, cohort, conditions);
    for (int i = 0; i < conditions.size(); i++) {
      Refutation result = results.get(i);
      String name = size.conditions().get(i);
      Optional<Report> check = Optional.empty();
      if (result.counterexample().isPresent()) {
        var evidence = result.counterexample().get().evidence(program, conditions.get(i));
        var again = new ConditionWorker(conditions.get(i).condition(), fresh.untrusted());
        check = Optional.of(Checker.check(evidence, fresh.program().runtime().with(again)));
        assertTrue(check.get().allConfirmed(), check.get()::toString);
      }
      String row = prefix + "\t" + name + "\t" + row(result, scores.get(i));
      rows.add(row);
      System.out.println(row);
      // By the property, recorded calls refute it. By the version, 1 or 2 of about 380 created
      // inputs
      // do, and their choice depends on the order in which the threads of the target were recorded.
      if (name.equals("Cash") && program.rule() instanceof Rule.Property)
        assertEquals(Status.REFUTED, result.status());
      assertNotEquals(Status.UNTESTED, result.status());
      if (size.conditions().size() < CONDITIONS.size()
          && name.equals("ExactTotals")
          && program.rule() instanceof Rule.Agrees) assertEquals(Status.SURVIVED, result.status());
    }
    System.out.printf("%s took %d s%n", prefix, (System.nanoTime() - start) / 1_000_000_000);
  }

  private static String row(Refutation result, HeldOut.Score score) {
    String found =
        result
            .counterexample()
            .map(
                c ->
                    c.kind()
                        + "\t"
                        + c.input()
                        + "\t"
                        + new BillingInputs(c.before()).invoice()
                        + " "
                        + c.edits().stream().map(Edit::toString).collect(Collectors.joining("; ")))
            .orElse("-\t-\t-");
    return String.join(
        "\t",
        result.status().toString(),
        found,
        Integer.toString(result.firstAt()),
        Integer.toString(result.replays()),
        tally(result.recorded()),
        tally(result.created()),
        tally(score.tally()),
        Integer.toString(score.alreadySeen()));
  }

  /** Wrong and right while true, wrong and right while false, no value, not comparable. */
  private static String tally(Tally t) {
    return String.join(
        "/",
        Stream.of(
                t.wrongTrue(),
                t.rightTrue(),
                t.wrongFalse(),
                t.rightFalse(),
                t.wrongNoValue() + t.rightNoValue(),
                t.notComparable())
            .map(String::valueOf)
            .toList());
  }
}
