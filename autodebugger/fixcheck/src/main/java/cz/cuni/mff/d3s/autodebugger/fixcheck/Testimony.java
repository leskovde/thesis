package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/** ChangesExactly speaks only about the IDs listed in it. Never claim anything for the others. */
final class Testimony {
  private final Optional<TraceEvent.ImmutableOrder> order;
  private static final Rule RULE = new Rule.Returns();
  private final List<Trial> trials = new ArrayList<>();
  private final List<Long> compared = new ArrayList<>();
  private final List<Long> changed = new ArrayList<>();
  private int mostGaps;
  private int unclaimed;

  Testimony(Optional<TraceEvent.ImmutableOrder> order) {
    this.order = order;
  }

  private static Trial trial(int version, CallRecord call, Observation.Observed seen) {
    return new Trial(
        version,
        call.id(),
        call.before(),
        Trial.Policy.STRICT,
        new Trial.Observed(seen.outcome(), seen.after()),
        RULE.judge(call.before(), seen.outcome()),
        "");
  }

  Optional<String> include(
      CallRecord call, Observation.Observed old, Observation.Observed next, boolean differs) {
    var pair = List.of(trial(0, call, old), trial(1, call, next));
    // Only the replayer knows that unsaved objects changed places. The checker can still tell that
    // all else is as recorded, but nothing may be claimed.
    boolean hidden = differs && looksLike(old, next);
    int gaps = Claim.WithGaps.in(call.before());
    var one = List.of(call.id());
    // The checker uses the wire graph, while replay can normalize JDK iteration order
    // and opaque descriptions. Require support under both semantics for every claim.
    var claim = claim(one, differs && !hidden ? one : List.of(), gaps);
    var report = Checker.check(evidence(List.of(call), pair, List.of(claim), ""));
    var ruling = report.rulings().get(0);
    if (ruling.status() != Report.Status.ACCEPTED && ruling.status() != Report.Status.WITH_GAPS)
      return Optional.of(
          "Independent checker could not establish this comparison" + ruling.reason());
    if (hidden) {
      unclaimed++;
      return Optional.empty();
    }
    trials.addAll(pair);
    compared.add(call.id());
    if (differs) changed.add(call.id());
    mostGaps = Math.max(mostGaps, gaps);
    return Optional.empty();
  }

  private static boolean looksLike(Observation.Observed old, Observation.Observed next) {
    return CanonicalForm.of(old.after()).equals(CanonicalForm.of(next.after()))
        && result(old).equals(result(next));
  }

  private static Snapshot result(Observation.Observed seen) {
    return CanonicalForm.of(
        seen.outcome() instanceof Outcome.Threw threw
            ? threw.throwable()
            : ((Outcome.Returned) seen.outcome()).result());
  }

  private static Claim claim(List<Long> calls, List<Long> changed, int gaps) {
    Claim claim = new Claim.ChangesExactly(0, 1, calls, changed);
    return gaps == 0 ? claim : new Claim.WithGaps(gaps, claim);
  }

  Evidence finish(List<CallRecord> calls, FixReport report) {
    List<Claim> claims =
        compared.isEmpty() ? List.of() : List.of(claim(compared, changed, mostGaps));
    String notes =
        "Only the listed comparable calls are claimed. Coverage and condition are unchecked. "
            + (unclaimed == 0
                ? ""
                : "Changes not claimed, because trials do not say which unsaved object is which: "
                    + unclaimed
                    + ". ")
            + report.totals()
            + " "
            + report.explanation()
            + " "
            + report.problems();
    return evidence(calls, trials, claims, notes);
  }

  private Evidence evidence(
      List<CallRecord> calls, List<Trial> trials, List<Claim> claims, String notes) {
    return new Evidence(List.of("old", "new"), order, calls, RULE, trials, claims, notes);
  }
}
