package cz.cuni.mff.d3s.autodebugger.server;

import cz.cuni.mff.d3s.autodebugger.contrast.*;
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

  public Evidence explain(long id, OptionalLong like) {
    CallRecord source = session.call(id);
    Rule target = new Rule.Returns();
    if (like.isPresent()) {
      CallRecord example = session.call(like.getAsLong());
      if (!example.method().equals(source.method()) || !example.isComplete())
        throw new IllegalArgumentException("Choose a complete call to the same method");
      target = new Rule.Same(example.outcome());
    }
    try (var worker = worker();
        var calls = session.calls()) {
      var candidates =
          calls.filter(c -> c.id() != id && c.method().equals(source.method())).limit(500).toList();
      return Evidence.search(
          source,
          candidates,
          target,
          new IsolatedReplay(worker, CrossingPolicy.STRICT),
          new ContrastSearch.Limits(100, 1, 100, 71));
    }
  }

  public static List<Edit> changes(Snapshot left, Snapshot right) {
    return Difference.between(left, right).edits();
  }

  public static Map<String, Object> report(Evidence e) {
    return Map.of(
        "source",
        e.source().id(),
        "candidates",
        e.recording().size(),
        "target",
        e.judgement(),
        "limits",
        e.limits(),
        "status",
        e.status(),
        "strength",
        e.strength(),
        "trials",
        e.trials(),
        "bestIndex",
        e.bestIndex(),
        "changes",
        e.bestIndex() < 0
            ? List.of()
            : changes(e.source().before(), e.trials().get(e.bestIndex()).before()));
  }
}
