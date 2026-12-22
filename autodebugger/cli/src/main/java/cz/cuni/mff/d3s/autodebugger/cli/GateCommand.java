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
  @Parameters(index = "0")
  Path trace = Path.of("");

  @Option(names = "--old", required = true)
  String oldPath = "";

  @Option(names = "--new", required = true)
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

  @Option(names = "--json")
  boolean json;

  @Override
  public Integer call() throws IOException, ClassNotFoundException {
    Path file = output == null ? Path.of(trace + ".gate.adce") : output;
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
    var recording = new Recording(selected, all.crossings(), all.dropped(), problems);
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
    var result =
        new Gate(old, next, extra, Duration.ofSeconds(30))
            .check(Calls.from(trace, recording), policy, history);
    if (!traceDigest.equals(result.report().binding().recording()))
      throw new IOException("Recording changed while checking");
    EvidenceWriter.write(file, result.evidence());
    Gate.Report report = result.report();
    if (save != null && report.verdict().decision() == Policy.Vote.ACCEPT) {
      List<String> lines = new ArrayList<>();
      lines.add(report.binding().to());
      report.facts().rows().forEach(r -> lines.add(r.key()));
      Files.write(save, lines, StandardOpenOption.CREATE_NEW);
    }
    if (json) System.out.println(Json.encode(Map.of("file", file.toString(), "report", report)));
    else show(report, file);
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

  private static void show(Gate.Report report, Path file) {
    System.out.println(report.verdict().decision() + "  " + report.totals());
    System.out.println(report.binding());
    System.out.println(report.timingsNanos());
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
    report.facts().tests().forEach(t -> System.out.println(Main.safe(t)));
    System.out.println("Evidence for comparable calls  " + Main.safe(file));
  }
}
