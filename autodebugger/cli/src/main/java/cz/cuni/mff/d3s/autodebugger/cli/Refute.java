package cz.cuni.mff.d3s.autodebugger.cli;

import static cz.cuni.mff.d3s.autodebugger.cli.Main.safe;

import cz.cuni.mff.d3s.autodebugger.condition.Cohort;
import cz.cuni.mff.d3s.autodebugger.condition.ConditionCompiler;
import cz.cuni.mff.d3s.autodebugger.condition.Counterexample;
import cz.cuni.mff.d3s.autodebugger.condition.HeldOut;
import cz.cuni.mff.d3s.autodebugger.condition.Program;
import cz.cuni.mff.d3s.autodebugger.condition.Refutation;
import cz.cuni.mff.d3s.autodebugger.condition.Refuter;
import cz.cuni.mff.d3s.autodebugger.condition.Tally;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.experiment.EvidenceWriter;
import cz.cuni.mff.d3s.autodebugger.replay.JavaCondition;
import cz.cuni.mff.d3s.autodebugger.server.Json;
import cz.cuni.mff.d3s.autodebugger.server.Session;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(
    name = "refute",
    mixinStandardHelpOptions = true,
    description =
        "Look for a call that goes wrong although a condition is false, or right although it is"
            + " true. Never proves a condition. Needs --classpath and a judgement.")
final class Refute implements Callable<Integer> {
  @Parameters(index = "0")
  @SuppressWarnings("NullAway.Init") // picocli sets required parameters
  private Path trace;

  @Parameters(index = "1", description = "A part of the name that fits one recorded method")
  private String method = "";

  @Option(
      names = "--condition",
      required = true,
      description = "Java source with one static boolean method over the arguments of the call")
  @SuppressWarnings("NullAway.Init") // picocli sets required options
  private Path condition;

  @Mixin private Main.Execution options = new Main.Execution();
  @Mixin private Judging judging = new Judging();

  @Option(names = "--held-out", description = "Another recording, used only for the score")
  private @Nullable Path heldOut;

  @Option(names = "--calls", description = "Use the first N recorded calls (default 2000)")
  private int calls = 2000;

  @Option(names = "--replays", description = "Most replays of created inputs (default 400)")
  private int replays = Refuter.Limits.DEFAULT.replays();

  @Option(names = "--seed", description = "Choice of created inputs (default 71)")
  private long seed = Refuter.Limits.DEFAULT.seed();

  @Option(
      names = "--output",
      description = "New evidence file for a counterexample (default <trace>.refuted.adce)")
  private @Nullable Path output;

  @Option(names = "--json")
  private boolean json;

  @Override
  public Integer call() throws IOException {
    if (!judging.isGiven())
      throw new IllegalArgumentException("Give a judgement: --fixed-classpath or --property");
    Path file = output == null ? Path.of(trace + ".refuted.adce") : output;
    if (Files.exists(file)) throw new IllegalArgumentException(file + " exists already");
    Session session = new Session(trace);
    MethodRef target = investigated(session);
    List<CallRecord> recorded;
    long left;
    try (var all = session.calls()) {
      recorded = all.filter(c -> c.method().equals(target)).limit(calls).toList();
    }
    try (var all = session.calls()) {
      left = all.filter(c -> c.method().equals(target)).count() - recorded.size();
    }
    JavaCondition compiled =
        ConditionCompiler.compile(
            Files.readString(condition), Main.Execution.files(options.path), target);
    Refutation result;
    Optional<HeldOut.Score> score = Optional.empty();
    Optional<Report> check = Optional.empty();
    try (Workers workers = workers(session, compiled)) {
      var untrusted = workers.runtime().conditionWorker().orElseThrow();
      Program program = new Program(Workers.PROGRAM, workers.rule(), workers.runtime());
      Cohort cohort = Cohort.of(program, recorded);
      var limits = new Refuter.Limits(replays, Refuter.Limits.DEFAULT.perSource(), seed);
      result = Refuter.refute(program, cohort, untrusted, limits);
      if (heldOut != null) {
        HeldOut other = HeldOut.open(heldOut, trace);
        // Another recording comes from another JVM, which iterates Set.of in its own order.
        try (Workers own = workers(new Session(heldOut), compiled)) {
          var judge = new Program(Workers.PROGRAM, own.rule(), own.runtime());
          var asked = own.runtime().conditionWorker().orElseThrow();
          score = Optional.of(other.score(judge, cohort, List.of(asked)).get(0));
        }
      }
      if (result.counterexample().isPresent()) {
        var evidence = result.counterexample().get().evidence(program, untrusted);
        EvidenceWriter.write(file, evidence);
        try (Workers fresh = workers(session, compiled)) {
          check = Optional.of(Checker.check(evidence, fresh.runtime()));
        }
      }
    }
    if (json) System.out.println(Json.encode(document(result, score, check, left, file)));
    else print(result, score, check, left, file);
    return check.filter(Report::allConfirmed).isPresent() ? 0 : 4;
  }

  private Workers workers(Session session, JavaCondition compiled) throws IOException {
    return new Workers(
        options, judging, Workers.PROGRAM, session.crossings(), session.immutableOrder(), compiled);
  }

  private MethodRef investigated(Session session) {
    try (var all = session.calls()) {
      List<MethodRef> found =
          all.map(CallRecord::method)
              .distinct()
              .filter(m -> m.toString().contains(method))
              .toList();
      if (found.size() != 1)
        throw new IllegalArgumentException(
            "'" + method + "' fits " + found.size() + " recorded methods: " + found);
      return found.get(0);
    }
  }

  private static Map<String, Object> document(
      Refutation result,
      Optional<HeldOut.Score> score,
      Optional<Report> check,
      long left,
      Path file) {
    Map<String, Object> document = new LinkedHashMap<>();
    document.put("status", result.status());
    result
        .counterexample()
        .ifPresent(
            c -> {
              document.put("kind", c.kind());
              document.put("input", c.input());
              document.put("call", Long.toString(c.call().id()));
              document.put("edits", c.edits());
              document.put("outcome", c.seen().outcome());
              document.put("file", file.toString());
            });
    check.ifPresent(
        report -> {
          document.put("confirmed", report.allConfirmed());
          document.put("check", report);
        });
    document.put("recorded", tally(result.recorded()));
    document.put("notUsed", Long.toString(left));
    document.put("createdInputs", tally(result.created()));
    document.put("replays", result.replays());
    document.put("firstAt", result.firstAt());
    score.ifPresent(
        s -> {
          document.put("heldOut", tally(s.tally()));
          document.put("alreadySeen", s.alreadySeen());
        });
    return document;
  }

  private static Map<String, Object> tally(Tally tally) {
    Map<String, Object> all = new LinkedHashMap<>();
    all.put("counts", tally);
    all.put("precision", tally.precision());
    all.put("recall", tally.recall());
    return all;
  }

  private static void print(
      Refutation result,
      Optional<HeldOut.Score> score,
      Optional<Report> check,
      long left,
      Path file) {
    System.out.println(
        switch (result.status()) {
          case REFUTED -> "REFUTED";
          case SURVIVED -> "SURVIVED  no counterexample was found, which proves nothing";
          case UNTESTED -> "UNTESTED  only one outcome or one value of the condition was seen";
        });
    result.counterexample().ifPresent(c -> print(c, result.firstAt()));
    print("Recorded calls", result.recorded());
    if (left > 0) System.out.println("  " + left + " more recorded calls were not used");
    print("Created inputs (may be impossible in the real program)", result.created());
    score.ifPresent(
        s -> {
          print("Held-out calls", s.tally());
          if (s.alreadySeen() > 0)
            System.out.println(
                "  " + s.alreadySeen() + " left out, equal to a recorded call above");
        });
    check.ifPresent(
        report -> {
          System.out.println("Independent check");
          report.toString().lines().forEach(line -> System.out.println("  " + safe(line)));
          System.out.println("Evidence  " + safe(file));
        });
  }

  private static void print(Counterexample found, int firstAt) {
    System.out.println(
        found.kind() == Counterexample.Kind.TOO_WIDE
            ? "Too wide: the condition holds and the call goes right"
            : "Too narrow: the condition does not hold and the call goes wrong");
    System.out.println(
        found.created()
            ? "  a created input with "
                + (found.input() == Counterexample.Input.BORROWED ? "recorded" : "invented")
                + " values, call "
                + found.call().id()
                + " with "
                + safe(found.edits())
            : "  recorded call " + found.call().id());
    System.out.println("  first counterexample at try " + firstAt);
  }

  private static void print(String title, Tally t) {
    System.out.println(title);
    System.out.printf(
        Locale.ROOT,
        "  condition true   %5d wrong %5d right%n  condition false  %5d wrong %5d right%n",
        t.wrongTrue(),
        t.rightTrue(),
        t.wrongFalse(),
        t.rightFalse());
    if (t.wrongNoValue() + t.rightNoValue() > 0)
      System.out.printf(
          "  no value         %5d wrong %5d right%n", t.wrongNoValue(), t.rightNoValue());
    System.out.printf(
        "  %d not comparable, precision %s, recall %s%n",
        t.notComparable(), ratio(t.precision()), ratio(t.recall()));
  }

  private static String ratio(Optional<Double> ratio) {
    return ratio.map(r -> String.format(Locale.ROOT, "%.3f", r)).orElse("undefined");
  }
}
