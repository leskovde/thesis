package cz.cuni.mff.d3s.autodebugger.cli;

import cz.cuni.mff.d3s.autodebugger.condition.ConditionCompiler;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.PropertyWorker;
import cz.cuni.mff.d3s.autodebugger.replay.JavaCondition;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent.ImmutableOrder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Fresh child JVMs: one each for the program, the judgement and the condition. */
final class Workers implements AutoCloseable {
  static final String PROGRAM = "the given class path";
  static final String FIXED = "the fixed class path";

  private final List<Replayer> all = new ArrayList<>();
  private final Optional<ImmutableOrder> order;
  private final IsolatedRerun runtime;

  Workers(
      Main.Execution options,
      Judging judging,
      String version,
      Set<MethodRef> observed,
      Optional<ImmutableOrder> order,
      @Nullable JavaCondition condition)
      throws IOException {
    this.order = order;
    List<Path> program = Main.Execution.files(options.path);
    if (program.isEmpty())
      throw new IllegalArgumentException("Give the trusted program with --classpath");
    Map<String, Replayer> versions = new HashMap<>();
    versions.put(version, start(options, program, observed));
    Optional<PropertyWorker> property = Optional.empty();
    if (judging.isGiven()) {
      if (!judging.fixed.isEmpty())
        versions.put(FIXED, start(options, Main.Execution.files(judging.fixed), observed));
      else {
        List<Path> path = new ArrayList<>(program);
        path.addAll(judging.propertyFiles());
        var pinned = JavaProperty.of(Main.Execution.method(judging.property), path);
        property = Optional.of(new PropertyWorker(pinned, start(options, path, observed)));
      }
    }
    runtime =
        new IsolatedRerun(
            versions,
            property,
            condition == null
                ? Optional.empty()
                : Optional.of(new ConditionWorker(condition, start(options, program, observed))));
  }

  /** The condition is compiled from the reader's own file, never from what the evidence says. */
  Workers(Main.Execution options, Judging judging, Evidence evidence, @Nullable Path condition)
      throws IOException {
    this(
        options,
        judging,
        only(evidence),
        Set.of(),
        evidence.order(),
        compile(options, evidence, condition));
  }

  private static String only(Evidence evidence) {
    if (evidence.versions().size() != 1)
      throw new IllegalArgumentException("The evidence is not about one program version");
    return evidence.versions().get(0);
  }

  private static @Nullable JavaCondition compile(
      Main.Execution options, Evidence evidence, @Nullable Path condition) throws IOException {
    if (condition == null) return null;
    for (Claim claim : evidence.claims())
      if (claim instanceof Claim.Refutes refutes)
        for (var call : evidence.calls())
          if (call.id() == refutes.change().call())
            return ConditionCompiler.compile(
                Files.readString(condition), Main.Execution.files(options.path), call.method());
    throw new IllegalArgumentException("The evidence does not refute a condition");
  }

  private Replayer start(Main.Execution options, List<Path> path, Set<MethodRef> observed)
      throws IOException {
    Replayer worker = options.worker(path, observed, order);
    all.add(worker);
    return worker;
  }

  IsolatedRerun runtime() {
    return runtime;
  }

  Rule rule() {
    return runtime
        .propertyWorker()
        .<Rule>map(PropertyWorker::rule)
        .orElseGet(() -> new Rule.Agrees(FIXED));
  }

  @Override
  public void close() {
    all.forEach(Replayer::close);
  }
}
