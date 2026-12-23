package cz.cuni.mff.d3s.autodebugger.server;

import cz.cuni.mff.d3s.autodebugger.contrast.*;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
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
    return new Replayer(
        classpath, boundary, Duration.ofSeconds(10), classpath, Set.of(), session.immutableOrder());
  }

  private static final String PROGRAM = "the given class path";
  private static final ContrastSearch.Limits LIMITS = new ContrastSearch.Limits(100, 1, 100, 71);

  private static final ContrastSearch.Limits SEPARATE =
      new ContrastSearch.Limits(48, 24, 100, 71, ContrastSearch.Mode.SEPARATE);

  /** One measured change. All its edits were applied together. */
  public record Alternative(
      int trialIndex, List<Edit> changes, boolean minimal, Report.Status ruling) {}

  /** What a search found, and what the independent checker says to it after its own replays. */
  public record Explanation(
      PortableSearch search, int candidates, Report check, ContrastSearch.Limits limits) {
    public Explanation(PortableSearch search, int candidates, Report check) {
      this(search, candidates, check, LIMITS);
    }

    public List<Alternative> contrasts() {
      var result = search.result();
      // The writer emits one flip per contrast, with separate reproduction and reversal claims.
      var rulings =
          check.rulings().stream()
              .filter(
                  r ->
                      r.claim() instanceof Claim.Flips || r.claim() instanceof Claim.FlipsMinimally)
              .toList();
      List<Alternative> views = new ArrayList<>();
      for (var c : result.contrasts()) {
        views.add(
            new Alternative(
                result.trials().indexOf(c.hit()),
                c.hit().edits(),
                c.minimal(),
                rulings.get(views.size()).status()));
      }
      return List.copyOf(views);
    }

    public String summary() {
      if (search.result().contrasts().isEmpty()) return "No flip was measured.";
      if (!check.allAccepted())
        return "Some claims failed the independent check. See the individual rulings.";
      return "Each of these changes alone makes this call come out right for the selected target. That does not make each one a cause. Edits within a trial were applied together.";
    }

    public String testimony() {
      var result = search.result();
      String stop =
          switch (result.stop()) {
            case REPLAY_LIMIT -> "Replay budget ended.";
            case BLOCK_LIMIT -> "Block limit reached.";
            case BASELINE_FAILED -> "No usable baseline.";
            case DONOR_PLANS_FINISHED ->
                "No further separate flip observed among these donor plans.";
            case NEIGHBOURS_FINISHED -> "Finished the generated single edits at unblocked places.";
            case FIRST_SEARCH -> "Single contrast search.";
          };
      return "Search testimony only. "
          + result.donors()
          + " donor plans selected. "
          + stop
          + " Other changes may work.";
    }
  }

  /** Runs every trial again and closes the worker, which must be one the search has not used. */
  public static Report check(Evidence evidence, Replayer fresh) {
    try (fresh) {
      if (evidence.versions().size() != 1)
        throw new IllegalArgumentException("The evidence is not about one program version");
      return Checker.check(evidence, new IsolatedRerun(Map.of(evidence.versions().get(0), fresh)));
    }
  }

  public Explanation explain(long id, OptionalLong like) {
    return explain(id, like, false);
  }

  public Explanation explain(long id, OptionalLong like, boolean separate) {
    var limits = separate ? SEPARATE : LIMITS;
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
              limits);
    }
    return new Explanation(search, candidates.size(), check(search.evidence(), worker()), limits);
  }

  public static List<Edit> changes(Snapshot left, Snapshot right) {
    return Difference.between(left, right).edits();
  }

  public static Map<String, Object> report(Explanation e) {
    var result = e.search().result();
    var source = e.search().evidence().calls().get(0).before();
    Map<String, Object> report = new LinkedHashMap<>();
    report.put("limits", e.limits());
    report.put("candidates", e.candidates());
    report.put("status", result.status());
    report.put("strength", result.strength());
    report.put("trials", result.trials());
    report.put("bestIndex", result.best().map(result.trials()::indexOf).orElse(-1));
    report.put(
        "changes", result.best().map(best -> changes(source, best.before())).orElse(List.of()));
    report.put("accepted", e.check().allAccepted());
    report.put("check", e.check().toString());
    report.put("contrasts", e.contrasts());
    report.put("summary", e.summary());
    if (e.limits().mode() == ContrastSearch.Mode.SEPARATE) {
      report.put("testimony", e.testimony());
      report.put("stop", result.stop());
      report.put("donors", result.donors());
    }
    return report;
  }
}
