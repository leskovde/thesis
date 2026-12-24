package cz.cuni.mff.d3s.autodebugger.cli;

import cz.cuni.mff.d3s.autodebugger.experiment.EvidenceWriter;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.gate.*;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.server.Json;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine.*;

@Command(
    name = "gate",
    mixinStandardHelpOptions = true,
    description = "Check contracts and a change permission against recorded calls.")
final class GateCommand implements Callable<Integer> {
  @Option(names = "--input", description = "Read the whole request from JSON and emit JSON")
  @Nullable Path input;

  @Parameters(index = "0", arity = "0..1")
  Path trace = Path.of("");

  @Option(names = "--old")
  String oldPath = "";

  @Option(names = "--new")
  String newPath = "";

  @Option(
      names = "--predicates",
      description = "Trusted classes appended to both paths for predicates only")
  String predicates = "";

  @Option(
      names = "--method",
      description = "Repeat for each Class#method or Class#method(descriptor)")
  List<String> methods = new ArrayList<>();

  @Option(
      names = "--before",
      description = "Old contract, Target#method=Rules#contract. Repeat as needed")
  List<String> before = new ArrayList<>();

  @Option(
      names = "--after",
      description = "New contract, Target#method=Rules#contract. Repeat as needed")
  List<String> after = new ArrayList<>();

  @ArgGroup(exclusive = false, multiplicity = "0..*")
  List<Grant> grants = new ArrayList<>();

  static final class Grant {
    @Option(names = "--permission", required = true, description = "Target#method=Rules#relation")
    String permission = "";

    @Option(
        names = "--allow",
        required = true,
        description = "Repeat for each mutable path, such as outcome/return.total")
    List<String> paths = new ArrayList<>();
  }

  @Option(names = "--known", description = "Head and call keys saved after the previous acceptance")
  @Nullable Path known;

  @Option(names = "--save-known", description = "Write new head and call keys on acceptance only")
  @Nullable Path saveKnown;

  @Option(names = "--output", description = "New evidence file (default <trace>.gate.adce)")
  @Nullable Path output;

  @Option(
      names = "--generate",
      description = "Generate inputs using the first 1 to 5 calls per method")
  @Nullable Integer generate;

  @Option(names = "--seed", description = "Deterministic seed for --generate (default 1)")
  @Nullable Long seed;

  @Option(
      names = {"--include-throws", "--includeThrows"},
      description = "Keep generated inputs that throw on the old version")
  boolean includeThrows;

  @Option(
      names = "--strict-recording",
      description = "Stop on every call that the old version does not do again as recorded")
  boolean strictRecording;

  @Option(names = "--json")
  boolean json;

  @Override
  public Integer call() throws IOException, ClassNotFoundException {
    Path request = input;
    if (request != null) {
      if (includeThrows
          || strictRecording
          || generate != null
          || seed != null
          || !trace.toString().isEmpty()
          || !oldPath.isEmpty()
          || !newPath.isEmpty()
          || !predicates.isEmpty()
          || !methods.isEmpty()
          || !before.isEmpty()
          || !after.isEmpty()
          || !grants.isEmpty()
          || known != null
          || saveKnown != null
          || output != null)
        throw new IllegalArgumentException("--input replaces all gate options except --json");
      return GateInput.load(request).call();
    }
    if (trace.toString().isEmpty() || oldPath.isEmpty() || newPath.isEmpty())
      throw new IllegalArgumentException("Gate needs a recording, old and new paths");
    if (strictRecording && generate != null)
      throw new IllegalArgumentException("Generated calls are always strict");
    if (includeThrows && generate == null)
      throw new IllegalArgumentException("--include-throws needs --generate");
    if (seed != null && generate == null)
      throw new IllegalArgumentException("--seed needs --generate");
    Path file =
        output == null
            ? Path.of(
                trace
                    + (generate == null
                        ? ".gate.adce"
                        : includeThrows ? ".generated-throws.gate.adce" : ".generated.gate.adce"))
            : output;
    if (Files.exists(file)) throw new FileAlreadyExistsException(file.toString());
    var old = Main.Execution.files(oldPath);
    var next = Main.Execution.files(newPath);
    var extra = Main.Execution.files(predicates);
    var path = new ArrayList<>(old);
    path.addAll(extra);
    var traceDigest = Binding.file(trace);
    var all = Recording.read(trace, m -> true);
    if (!traceDigest.equals(Binding.file(trace)))
      throw new IOException("Recording changed while reading");
    var targets = all.calls().stream().map(CallRecord::method).distinct().toList();
    var problems = new ArrayList<>(all.problems());
    for (String name : methods)
      if (targets.stream().noneMatch(m -> matches(m, name))) problems.add("No calls of " + name);
    var selected =
        all.calls().stream()
            .filter(
                c ->
                    methods.isEmpty()
                        || methods.stream().anyMatch(name -> matches(c.method(), name)))
            .toList();
    var recording =
        new Recording(selected, all.crossings(), all.dropped(), problems, all.immutableOrder());
    var rules = new Rules(targets, path);
    var nextPath = new ArrayList<>(next);
    nextPath.addAll(extra);
    var proposed = new Rules(targets, nextPath);
    Optional<Gate.History> history = Optional.empty();
    Path previous = known;
    if (previous != null) {
      var lines = Files.readAllLines(previous);
      if (lines.isEmpty() || !lines.get(0).matches("[a-f0-9]{64}"))
        throw new IllegalArgumentException("Expected version digest in --known");
      history = Optional.of(new Gate.History(lines.get(0), lines.subList(1, lines.size())));
    }
    Path save = saveKnown;
    if (save != null && (Files.exists(save) || save.equals(file)))
      throw new FileAlreadyExistsException(save.toString());
    var policy =
        new Contracts(
            rules.contracts(before), proposed.contracts(after), rules.permissions(grants));
    var gate = new Gate(old, next, extra, Duration.ofSeconds(30), strictRecording);
    Calls calls = Calls.from(trace, recording);
    Integer limit = generate;
    if (limit != null) {
      Long requestedSeed = seed;
      calls =
          CallGenerator.generate(
              recording,
              old,
              gate.timeout(),
              limit,
              requestedSeed == null ? 1 : requestedSeed,
              includeThrows);
    }
    var result = gate.check(calls, policy, history);
    if (!traceDigest.equals(
        limit == null ? result.report().binding().recording() : Binding.file(trace)))
      throw new IOException("Recording changed while checking");
    EvidenceWriter.write(file, result.evidence());
    Gate.Report report = result.report();
    if (save != null && report.verdict().decision() == Policy.Vote.ACCEPT) {
      List<String> lines = new ArrayList<>();
      lines.add(report.binding().to());
      report.facts().rows().forEach(r -> lines.add(r.key()));
      Files.write(save, lines, StandardOpenOption.CREATE_NEW);
    }
    if (json) {
      Map<String, Object> response = new LinkedHashMap<>();
      response.put("file", file.toString());
      response.put("report", report);
      if (calls instanceof CallGenerator.Batch batch) {
        response.put("generation", batch.summary());
        response.put("sourceDigest", traceDigest);
      }
      System.out.println(Json.encode(response));
    } else {
      if (calls instanceof CallGenerator.Batch batch)
        System.out.println(Main.safe(batch.summary()));
      show(report, file);
    }
    return report.verdict().decision() == Policy.Vote.ACCEPT ? 0 : 4;
  }

  private static boolean matches(MethodRef method, String name) {
    return name.equals(method.toString()) || name.equals(method.className() + "#" + method.name());
  }

  private record Rules(List<MethodRef> targets, List<Path> path) {
    private MethodRef resolve(String spec) {
      int split = spec.indexOf('=');
      if (split <= 0) throw new IllegalArgumentException("Expected Target#method=Rules#predicate");
      String name = spec.substring(0, split);
      int hash = name.indexOf('#'), descriptor = name.indexOf('(');
      if (hash > 0 && descriptor > hash + 1)
        return new MethodRef(
            name.substring(0, hash),
            name.substring(hash + 1, descriptor),
            name.substring(descriptor));
      var found = targets.stream().filter(m -> matches(m, name)).toList();
      if (found.size() != 1)
        throw new IllegalArgumentException("Give an explicit method descriptor for " + name);
      return found.get(0);
    }

    private JavaProperty pin(String name) throws IOException, ClassNotFoundException {
      int at = name.indexOf('@');
      var pinned = Condition.pin(path, at < 0 ? name : name.substring(0, at));
      if (at >= 0 && !pinned.sha256().equals(name.substring(at + 1)))
        throw new IllegalArgumentException("Predicate digest mismatch for " + pinned.method());
      return pinned;
    }

    List<Contracts.Contract> contracts(List<String> specs)
        throws IOException, ClassNotFoundException {
      List<Contracts.Contract> result = new ArrayList<>();
      for (String spec : specs)
        result.add(
            new Contracts.Contract(resolve(spec), pin(spec.substring(spec.indexOf('=') + 1))));
      return result;
    }

    List<Contracts.Permission> permissions(List<Grant> grants)
        throws IOException, ClassNotFoundException {
      List<Contracts.Permission> result = new ArrayList<>();
      for (var grant : grants) {
        String spec = grant.permission;
        result.add(
            new Contracts.Permission(
                resolve(spec), pin(spec.substring(spec.indexOf('=') + 1)), new Scope(grant.paths)));
      }
      return result;
    }
  }

  private static void show(Gate.Baseline baseline) {
    for (var written : baseline.written())
      System.out.println(
          Main.safe(
              written.calls().size()
                  + " calls wrote to "
                  + written.path()
                  + ". Both versions were compared in this, the recording does not say what"));
    if (baseline.count() == 0) return;
    System.out.println(
        "Under the strict rule  "
            + baseline.underStrictRule().decision()
            + "  "
            + baseline.count()
            + " calls INCOMPARABLE");
    for (String warning : baseline.warnings()) System.out.println(Main.safe("WARNING  " + warning));
    for (var method : baseline.rebased()) {
      var first = method.calls().get(0);
      System.out.println(
          Main.safe(
              "Re-based "
                  + method.calls().size()
                  + " of "
                  + method.compared()
                  + " calls of "
                  + method.method()
                  + ", compared with two equal replays of the old version instead of the recording: "
                  + method.calls().stream().map(Gate.RebasedCall::id).toList()));
      System.out.println(
          Main.safe(
              "  #"
                  + first.id()
                  + " differs first at "
                  + first.first().path()
                  + "  recorded "
                  + first.first().before()
                  + ", replayed "
                  + first.first().after()));
    }
  }

  private static void show(Gate.Report report, Path file) {
    System.out.println(report.verdict().decision() + "  " + report.totals());
    System.out.println(report.binding());
    System.out.println(report.timingsNanos());
    show(report.baseline());
    for (var use : report.permissionUse()) {
      if (use.unchanged() > 0)
        System.out.println(
            Main.safe(
                "Permission for "
                    + use.target()
                    + " left "
                    + use.unchanged()
                    + " calls unchanged, starting with #"
                    + use.firstUnchanged().orElseThrow()));
      if (!use.coveredByContract())
        System.out.println(
            Main.safe(
                "WARNING  No contract covers "
                    + use.target()
                    + ". Permission alone cannot require a repair."));
    }
    for (var reason : report.verdict().objections()) {
      String id = reason.call().isPresent() ? "#" + reason.call().getAsLong() + "  " : "";
      System.out.println(id + reason.reason() + "  " + Main.safe(reason.detail()));
    }
    report
        .example()
        .ifPresent(
            e -> {
              System.out.println(Main.safe("Call #" + e.id() + "  " + e.method()));
              System.out.println("Before  " + Main.safe(e.before()));
              System.out.println("Old  " + Main.safe(e.old()));
              System.out.println("New  " + Main.safe(e.proposed()));
              e.difference().ifPresent(d -> System.out.println(Main.safe(d)));
            });
    report.witnesses().forEach(w -> System.out.println(Main.safe(w)));
    report.structure().forEach(s -> System.out.println(Main.safe(s)));
    Main.show(report.addedFields());
    report.facts().tests().forEach(t -> System.out.println(Main.safe(t)));
    System.out.println("Evidence for comparable calls  " + Main.safe(file));
  }
}
