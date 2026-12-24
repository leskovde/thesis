package cz.cuni.mff.d3s.autodebugger.cli;

import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.experiment.*;
import cz.cuni.mff.d3s.autodebugger.fixcheck.*;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.replay.Verdict;
import cz.cuni.mff.d3s.autodebugger.server.*;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.awt.Desktop;
import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.*;

@Command(
    name = "autodebugger",
    mixinStandardHelpOptions = true,
    version = "Auto-Debugger • trace v" + TraceFile.VERSION,
    description = "Inspect a Java recording, replay calls and search for contrasts.",
    subcommands = {GateCommand.class, Refute.class})
public final class Main {
  public static void main(String[] args) {
    var cli = new CommandLine(new Main()).setExpandAtFiles(false);
    cli.setExecutionExceptionHandler(
        (error, command, parse) -> {
          command.getErr().println("autodebugger: " + safe(error.getMessage()));
          return error instanceof IllegalArgumentException ? 2 : 1;
        });
    System.exit(cli.execute(args));
  }

  static String safe(@Nullable Object value) {
    return String.valueOf(value).replaceAll("[\\p{Cc}]", "?");
  }

  static final class Filters {
    @Option(names = "--method")
    String method = "";

    @Option(names = "--thread")
    String thread = "";

    @Option(names = "--outcome", description = "Returned, Threw or Unfinished")
    String outcome = "";

    @Option(
        names = "--text",
        description = "Search ID, method, thread, caller, outcome or exception type")
    String text = "";

    @Option(names = "--offset")
    int offset;

    @Option(names = "--limit", description = "Page size 1–500 (default 50)")
    int limit = 50;
  }

  static final class Execution {
    @Option(
        names = "--classpath",
        description =
            "Trusted application directories and JARs, separated by the platform path separator")
    String path = "";

    @Option(
        names = "--crossing",
        description = "Repeat for each boundary method, e.g. 'app.Clock#now()J'")
    List<String> crossings = new ArrayList<>();

    Experiments on(Session session) throws IOException {
      return new Experiments(session, files(), methods());
    }

    private List<Path> files() throws IOException {
      return files(path);
    }

    static List<Path> files(String path) throws IOException {
      var files = new ArrayList<Path>();
      if (!path.isEmpty())
        for (String file : path.split(File.pathSeparator, -1)) {
          if (file.isBlank()) throw new IllegalArgumentException("Empty classpath entry");
          files.add(Path.of(file).toRealPath());
        }
      return files;
    }

    /** The recording is always of the program with {@link #path}. */
    Replayer worker(
        List<Path> path, Set<MethodRef> observed, Optional<TraceEvent.ImmutableOrder> order)
        throws IOException {
      var boundary = new HashSet<>(observed);
      boundary.addAll(methods());
      return new Replayer(path, boundary, Duration.ofSeconds(10), files(), Set.of(), order);
    }

    private Set<MethodRef> methods() {
      var methods = new HashSet<MethodRef>();
      for (String method : crossings) methods.add(method(method));
      return methods;
    }

    static MethodRef method(String name) {
      int split = name.indexOf('#'), start = name.indexOf('(');
      if (split <= 0 || start <= split + 1)
        throw new IllegalArgumentException("Use Class#method(descriptor)");
      return new MethodRef(
          name.substring(0, split), name.substring(split + 1, start), name.substring(start));
    }
  }

  @Command(mixinStandardHelpOptions = true, description = "List recorded calls in recording order")
  int calls(
      @Parameters(index = "0") Path trace,
      @Mixin Filters filters,
      @Option(names = "--json") boolean json)
      throws IOException {
    var page =
        new Session(trace)
            .page(
                new Session.Filter(filters.method, filters.outcome, filters.thread, filters.text),
                filters.offset,
                filters.limit);
    if (json) System.out.println(Json.encode(page));
    else {
      var c = page.coverage();
      System.out.printf(
          "%d matches / %d recorded • %d dropped • %d failed probes%s%n",
          page.total(),
          c.recorded(),
          c.dropped(),
          c.failed(),
          c.ended() ? "" : " • INCOMPLETE SESSION");
      c.gaps().forEach(g -> System.out.println(safe(g)));
      for (var row : page.calls())
        System.out.printf(
            "%d  %s%s  %s  %s  %s%n",
            row.id(),
            row.outcome(),
            row.complete() ? "" : " (incomplete)",
            safe(row.thread()),
            safe(row.method()),
            safe(row.detail()));
    }
    return 0;
  }

  @Command(mixinStandardHelpOptions = true, description = "Show one complete call record")
  int show(
      @Parameters(index = "0") Path trace,
      @Parameters(index = "1") long id,
      @Option(names = "--json") boolean json)
      throws IOException {
    var call = new Session(trace).call(id);
    if (json) System.out.println(Json.encode(call));
    else {
      System.out.printf(
          "#%d  %s  %s  %d ns%n",
          id, safe(call.method()), safe(call.threadName()), call.durationNanos());
      System.out.println("Caller  " + safe(call.caller()) + "  Parent  " + call.parent());
      System.out.println("Ambient  " + safe(call.ambient()));
      System.out.println("Before  " + safe(call.before()));
      call.interactions().forEach(i -> System.out.println("Crossing  " + safe(i)));
      System.out.println("Outcome  " + safe(call.outcome()));
      System.out.println("After  " + safe(call.after()));
      System.out.println("Changes  " + safe(Experiments.changes(call.before(), call.after())));
      System.out.println("Losses  " + safe(call.losses()));
    }
    return 0;
  }

  @Command(
      mixinStandardHelpOptions = true,
      description =
          "Replay trusted code in a child JVM. Requires --classpath. JSON emits one object per line.")
  int replay(
      @Parameters(index = "0") Path trace,
      @Option(names = "--id") @Nullable Long id,
      @Mixin Execution options,
      @Option(names = "--json") boolean json)
      throws IOException {
    var session = new Session(trace);
    int result = 0;
    try (var worker = options.on(session).worker();
        var calls = id == null ? session.calls() : java.util.stream.Stream.of(session.call(id))) {
      var iterator = calls.iterator();
      if (!iterator.hasNext()) throw new IllegalArgumentException("No recorded calls");
      while (iterator.hasNext()) {
        var call = iterator.next();
        var verdict = worker.replay(call);
        String label =
            verdict instanceof Verdict.Reproduced
                ? "REPRODUCED"
                : verdict instanceof Verdict.Diverged ? "DIVERGED" : "NOT_COMPARABLE";
        if (verdict instanceof Verdict.NotComparable) result = 4;
        else if (verdict instanceof Verdict.Diverged) result = Math.max(result, 3);
        System.out.println(
            json
                ? Json.encode(Map.of("id", call.id(), "verdict", label, "detail", verdict))
                : call.id() + "  " + label + "  " + safe(verdict));
      }
    }
    return result;
  }

  @Command(
      mixinStandardHelpOptions = true,
      description =
          "Search for a normal return or matching outcome. Requires --classpath. Writes private ADCE evidence.")
  int explain(
      @Parameters(index = "0") Path trace,
      @Parameters(index = "1") long id,
      @Mixin Execution options,
      @Option(names = "--like", description = "Match this call's return value or exception type")
          @Nullable Long like,
      @Option(
              names = "--separate",
              description = "Look for separate changes using up to 24 donors and 48 trials")
          boolean separate,
      @Option(names = "--output", description = "New evidence file (default <trace>.<id>.adce)")
          @Nullable Path output,
      @Option(names = "--json") boolean json)
      throws IOException {
    var e =
        options
            .on(new Session(trace))
            .explain(id, like == null ? OptionalLong.empty() : OptionalLong.of(like), separate);
    Path file = output == null ? Path.of(trace + "." + id + ".adce") : output;
    EvidenceWriter.write(file, e.search().evidence());
    var report = Experiments.report(e);
    if (json) System.out.println(Json.encode(Map.of("file", file.toString(), "report", report)));
    else {
      System.out.println(
          report.get("status")
              + "  "
              + report.get("strength")
              + "  "
              + e.search().result().trials().size()
              + " trials  "
              + e.candidates()
              + " candidates");
      if (separate) {
        System.out.println(e.summary());
        for (var contrast : e.contrasts()) {
          System.out.printf(
              "  Trial %d  %s  %s  %s%n",
              contrast.trialIndex() + 1,
              contrast.minimal() ? "one-minimal" : "minimality unconfirmed",
              contrast.ruling(),
              safe(contrast.changes()));
        }
        System.out.println(e.testimony());
      } else {
        System.out.println("Smallest change found  " + safe(report.get("changes")));
      }
      System.out.println("Independent check");
      e.check().toString().lines().forEach(line -> System.out.println("  " + safe(line)));
      System.out.println("Evidence  " + safe(file));
    }
    return e.search().result().best().isPresent() && e.check().allAccepted() ? 0 : 4;
  }

  @Command(
      mixinStandardHelpOptions = true,
      description = "Compare two trusted versions on recorded calls using strict replay.")
  int fixcheck(
      @Parameters(index = "0") Path trace,
      @Option(names = "--old", required = true) String oldPath,
      @Option(
              names = "--new",
              required = true,
              description = "New class path, with any overlay first")
          String newPath,
      @Option(
              names = "--method",
              description = "Repeat for each Class#method or Class#method(descriptor)")
          @Nullable List<String> methods,
      @Option(
              names = "--condition",
              description = "Static boolean Class#method on the old class path")
          @Nullable String condition,
      @Option(names = "--output", description = "New evidence file (default <trace>.fixcheck.adce)")
          @Nullable Path output,
      @Option(names = "--json") boolean json)
      throws IOException, ClassNotFoundException {
    Path file = output == null ? Path.of(trace + ".fixcheck.adce") : output;
    if (Files.exists(file)) throw new FileAlreadyExistsException(file.toString());
    List<Path> old = Execution.files(oldPath), next = Execution.files(newPath);
    if (old.isEmpty() || next.isEmpty())
      throw new IllegalArgumentException("Expected two nonempty class paths");
    var predicate =
        condition == null
            ? Optional.<JavaProperty>empty()
            : Optional.of(Condition.pin(old, condition));
    Set<String> selected = methods == null ? Set.of() : Set.copyOf(methods);
    var result =
        new FixCheck(old, next, Duration.ofSeconds(15), predicate)
            .check(
                trace,
                m ->
                    selected.isEmpty()
                        || selected.contains(m.toString())
                        || selected.contains(m.className() + "#" + m.name()));
    EvidenceWriter.write(file, result.evidence());
    var report = result.report();
    if (json) {
      var unexplained =
          report.calls().stream()
              .filter(FixReport.Row::unexplained)
              .map(FixReport.Row::id)
              .toList();
      System.out.println(
          Json.encode(
              Map.of("file", file.toString(), "report", report, "unexplained", unexplained)));
    } else printFixReport(report, file);
    return report.exitCode();
  }

  static void show(List<FixReport.AddedUse> added) {
    for (var field : added)
      System.out.println(
          safe(
              "Not compared: added field "
                  + field.declaringClass()
                  + "."
                  + field.field()
                  + ", in objects of "
                  + field.calls()
                  + " calls"));
  }

  private static void printFixReport(FixReport report, Path file) {
    for (var row : report.calls()) {
      String detail =
          row.difference()
              .map(d -> d.path() + "  " + d.before() + " -> " + d.after())
              .orElse(row.reason());
      if (row.unexplained()) detail += "  UNEXPLAINED";
      if (row.condition() != FixReport.Answer.NOT_REQUESTED)
        detail += "  " + row.condition() + " " + row.conditionFailure();
      if (row.untouchedGaps() > 0) detail += "  untouched gaps " + row.untouchedGaps();
      System.out.printf(
          "#%d  %s  %s  %s%n", row.id(), row.status(), safe(row.method()), safe(detail));
    }
    var t = report.totals();
    System.out.printf(
        "%d unchanged, %d changed (%d unexplained), %d unknown, %d unfaithful, %d dropped%n",
        t.unchanged(), t.changed(), t.unexplained(), t.unknown(), t.unfaithful(), t.dropped());
    show(report.added());
    report.problems().forEach(p -> System.out.println(safe(p)));
    report
        .explanation()
        .ifPresent(
            e -> {
              System.out.println(
                  "Condition  " + safe(e.predicate().method()) + "  " + e.predicate().sha256());
              System.out.printf(
                  "Holds on %d changed and %d unchanged. Does not hold on %d changed and %d unchanged. No answer on %d.%n",
                  e.changedHolds(),
                  e.unchangedHolds(),
                  e.changedDoesNotHold(),
                  e.unchangedDoesNotHold(),
                  e.noAnswer());
            });
    System.out.println("Evidence for comparable calls  " + safe(file));
  }

  @Command(
      mixinStandardHelpOptions = true,
      description =
          "Check evidence. Rerun with --classpath for one version or --old and --new for fixcheck.")
  int check(
      @Parameters(index = "0") Path file,
      @Mixin Execution options,
      @Mixin Judging judging,
      @Option(names = "--condition", description = "Your own copy of a refuted condition")
          @Nullable Path condition,
      @Option(names = "--old") @Nullable String oldPath,
      @Option(names = "--new") @Nullable String newPath)
      throws IOException {
    var evidence = EvidenceReader.read(file);
    var report = Checker.check(evidence);
    if (oldPath != null || newPath != null) {
      if (oldPath == null
          || newPath == null
          || oldPath.isEmpty()
          || newPath.isEmpty()
          || !options.path.isEmpty()
          || !options.crossings.isEmpty()
          || judging.isGiven()
          || condition != null)
        throw new IllegalArgumentException("Use --old and --new together, and no other option");
      Set<MethodRef> observed = new HashSet<>();
      for (var call : evidence.calls()) call.interactions().forEach(i -> observed.add(i.method()));
      // The calls were recorded in the old version.
      var recorded = Execution.files(oldPath);
      try (var old = rerun(recorded, observed, recorded, evidence);
          var next = rerun(Execution.files(newPath), observed, recorded, evidence)) {
        report = Checker.check(evidence, IsolatedRerun.ofVersions(Map.of("old", old, "new", next)));
      }
    } else if (!options.path.isEmpty())
      try (var workers = new Workers(options, judging, evidence, condition)) {
        report = Checker.check(evidence, workers.runtime());
      }
    report.toString().lines().forEach(line -> System.out.println(safe(line)));
    return report.allAccepted() || report.allConfirmed() ? 0 : 4;
  }

  private static Replayer rerun(
      List<Path> path, Set<MethodRef> observed, List<Path> recorded, Evidence evidence) {
    return new Replayer(
        path, observed, Duration.ofSeconds(15), recorded, Set.of(), evidence.order());
  }

  @Command(
      mixinStandardHelpOptions = true,
      description = "Start a private local browser session. Stop with Ctrl+C.")
  int ui(
      @Parameters(index = "0", arity = "0..1") @Nullable Path trace,
      @Mixin Execution options,
      @Option(names = "--recordings", description = "Folder for new recordings (default: here)")
          @Nullable Path recordings,
      @Option(names = "--no-open") boolean noOpen)
      throws Exception {
    var server =
        new LocalServer(
            trace == null ? Optional.empty() : Optional.of(options.on(new Session(trace))),
            recordings == null ? Path.of("") : recordings);
    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  try {
                    server.close();
                  } catch (IOException e) {
                    System.err.println(safe(e.getMessage()));
                  }
                }));
    System.out.println(server.url());
    if (!noOpen
        && Desktop.isDesktopSupported()
        && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
      try {
        Desktop.getDesktop().browse(server.url());
      } catch (IOException e) {
        System.err.println("Open the URL above in a local browser.");
      }
    }
    new CountDownLatch(1).await();
    return 0;
  }
}
