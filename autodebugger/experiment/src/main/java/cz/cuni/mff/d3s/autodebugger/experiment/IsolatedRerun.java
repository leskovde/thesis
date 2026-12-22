package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.evidence.Rerun;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.Neighbour;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Lets the checker run trials again. The caller owns the workers, one for each version. */
public record IsolatedRerun(Map<String, Replayer> workers) implements Rerun {
  public IsolatedRerun {
    workers = Map.copyOf(workers);
    if (workers.values().stream().distinct().count() != workers.size())
      throw new IllegalArgumentException("each version needs its own worker");
  }

  @Override
  public Trial.Result run(String version, CallRecord call, Snapshot state, Trial.Policy policy) {
    Replayer worker = workers.get(version);
    if (worker == null) return new Trial.NotComparable("version " + version + " is not at hand");
    Observation seen =
        worker.observe(new Neighbour(call, state), CrossingPolicy.valueOf(policy.name()));
    return seen instanceof Observation.Observed actual
        ? new Trial.Observed(actual.outcome(), actual.after())
        : new Trial.NotComparable(((Observation.NotComparable) seen).reason());
  }

  /** Arguments: the evidence file, then the class path of its only version. */
  public static void main(String[] args) throws IOException {
    var evidence = EvidenceReader.read(Path.of(args[0]));
    if (evidence.versions().size() != 1) throw new IOException("expected one program version");
    List<Path> program = Stream.of(args[1].split(File.pathSeparator, -1)).map(Path::of).toList();
    Report report;
    try (Replayer worker = new Replayer(program, Duration.ofSeconds(15))) {
      report =
          Checker.check(evidence, new IsolatedRerun(Map.of(evidence.versions().get(0), worker)));
    }
    System.out.println(report);
    System.exit(report.allAccepted() ? 0 : 1);
  }
}
