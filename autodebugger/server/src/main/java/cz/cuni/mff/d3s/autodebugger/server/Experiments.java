package cz.cuni.mff.d3s.autodebugger.server;

import cz.cuni.mff.d3s.autodebugger.contrast.*;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.experiment.*;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

public record Experiments(Session session, List<Path> classpath, Set<MethodRef> catalogue) {
  public Replayer worker() {
    if (classpath.isEmpty())
      throw new IllegalArgumentException(
          "Restart with --classpath to enable replay of trusted code");
    Set<MethodRef> boundary = new HashSet<>(session.crossings());
    boundary.addAll(catalogue);
    return new Replayer(classpath, boundary, Duration.ofSeconds(10));
  }

  private static final String PROGRAM = "the given class path";
  private static final ContrastSearch.Limits LIMITS = new ContrastSearch.Limits(100, 1, 100, 71);

  /** What a search found, and what the independent checker says to it after its own replays. */
  public record Explanation(PortableSearch search, int candidates, Report check) {}

  /** Runs every trial again and closes the worker, which must be one the search has not used. */
  public static Report check(Evidence evidence, Replayer fresh) {
    try (fresh) {
      if (evidence.versions().size() != 1)
        throw new IllegalArgumentException("The evidence is not about one program version");
      return Checker.check(evidence, new IsolatedRerun(Map.of(evidence.versions().get(0), fresh)));
    }
  }

  public Explanation explain(long id, OptionalLong like) {
    CallRecord source = session.call(id);
    Rule target = new Rule.Returns();
    if (like.isPresent()) {
      CallRecord example = session.call(like.getAsLong());
      if (!example.method().equals(source.method()) || !example.isComplete())
        throw new IllegalArgumentException("Choose a complete call to the same method");
      target = new Rule.Same(example.outcome());
    }
    List<CallRecord> candidates;
    try (var calls = session.calls()) {
      candidates =
          calls.filter(c -> c.id() != id && c.method().equals(source.method())).limit(500).toList();
    }
    PortableSearch search;
    try (var worker = worker()) {
      search =
          PortableSearch.run(
              PROGRAM,
              source,
              candidates,
              target,
              new IsolatedReplay(worker, CrossingPolicy.STRICT),
              LIMITS);
    }
    return new Explanation(search, candidates.size(), check(search.evidence(), worker()));
  }

  public static List<Edit> changes(Snapshot left, Snapshot right) {
    return Difference.between(left, right).edits();
  }

  public static Map<String, Object> report(Explanation e) {
    var result = e.search().result();
    var source = e.search().evidence().calls().get(0).before();
    return Map.of(
        "limits",
        LIMITS,
        "candidates",
        e.candidates(),
        "status",
        result.status(),
        "strength",
        result.strength(),
        "trials",
        result.trials(),
        "bestIndex",
        result.best().map(result.trials()::indexOf).orElse(-1),
        "changes",
        result.best().map(best -> changes(source, best.before())).orElse(List.of()),
        "accepted",
        e.check().allAccepted(),
        "check",
        e.check().toString());
  }
}
