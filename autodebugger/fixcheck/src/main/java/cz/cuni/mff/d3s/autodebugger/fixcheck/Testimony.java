package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/**
 * A claim speaks only about the IDs listed in it. Never claim anything for the others. Re-based
 * calls get a claim of their own, which says that their records do not reproduce.
 */
final class Testimony {
  private final Optional<TraceEvent.ImmutableOrder> order;
  private static final Rule RULE = new Rule.Returns();
  private final List<Trial> trials = new ArrayList<>();
  private final List<Group> groups = new ArrayList<>();
  private int unclaimed;

  private static final class Group {
    private final boolean moved;
    private final Set<Claim.NewField> leftOut = new LinkedHashSet<>();
    private final List<Long> compared = new ArrayList<>();
    private final List<Long> changed = new ArrayList<>();
    private int mostGaps;

    Group(boolean moved) {
      this.moved = moved;
    }

    /** What was left out turns a claim into one without proof, so other calls keep theirs. */
    boolean suits(boolean moved, Set<Claim.NewField> leftOut) {
      return this.moved == moved && this.leftOut.isEmpty() == leftOut.isEmpty();
    }

    Claim claim(
        List<Long> calls, List<Long> differing, int gaps, Collection<Claim.NewField> leftOut) {
      Claim claim =
          moved
              ? new Claim.ChangesRebased(0, 1, calls, differing)
              : new Claim.ChangesExactly(0, 1, calls, differing);
      if (!leftOut.isEmpty()) claim = new Claim.LeavingOut(List.copyOf(leftOut), claim);
      return gaps == 0 ? claim : new Claim.WithGaps(gaps, claim);
    }
  }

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
      CallRecord call,
      Optional<Observation.Observed> again,
      Observation.Observed old,
      Observation.Observed next,
      boolean differs) {
    boolean moved = again.isPresent();
    Set<Claim.NewField> leftOut = new LinkedHashSet<>();
    next.added().forEach(f -> leftOut.add(new Claim.NewField(f.declaringClass(), f.name())));
    var group = group(moved, leftOut);
    var before = trial(0, call, old);
    var after = trial(1, call, next);
    // The checker sees more than the replayer, so it must see for itself that two replays agree.
    var replays =
        again
            .map(second -> List.of(before, trial(0, call, second), after))
            .orElse(List.of(before, after));
    // Only the replayer knows that unsaved objects changed places, or what was written. The checker
    // can still tell that all else is as recorded, but nothing may be claimed.
    boolean hidden = differs && looksLike(FixCheck.sorted(old, next), FixCheck.sorted(next, next));
    int gaps = Claim.WithGaps.in(call.before());
    var one = List.of(call.id());
    // The checker uses the wire graph, while replay can normalize JDK iteration order
    // and opaque descriptions. Require support under both semantics for every claim.
    var claim = group.claim(one, differs && !hidden ? one : List.of(), gaps, leftOut);
    var report = Checker.check(evidence(List.of(call), replays, List.of(claim), ""));
    var ruling = report.rulings().get(0);
    boolean supported =
        (moved || !leftOut.isEmpty())
            ? ruling.status() == Report.Status.WITHOUT_PROOF
            : ruling.status() == Report.Status.ACCEPTED
                || ruling.status() == Report.Status.WITH_GAPS;
    if (!supported)
      return Optional.of(
          "Independent checker could not establish this comparison" + ruling.reason());
    if (hidden) {
      unclaimed++;
      return Optional.empty();
    }
    trials.addAll(replays);
    group.compared.add(call.id());
    group.leftOut.addAll(leftOut);
    if (differs) group.changed.add(call.id());
    group.mostGaps = Math.max(group.mostGaps, gaps);
    return Optional.empty();
  }

  private Group group(boolean moved, Set<Claim.NewField> leftOut) {
    for (Group group : groups) if (group.suits(moved, leftOut)) return group;
    var group = new Group(moved);
    // An empty group suits calls that leave out nothing, so this set must be known from the start.
    group.leftOut.addAll(leftOut);
    groups.add(group);
    return group;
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

  Evidence finish(List<CallRecord> calls, FixReport report, SortedMap<String, List<Long>> written) {
    List<Claim> claims =
        groups.stream()
            .filter(g -> !g.compared.isEmpty())
            .map(g -> g.claim(g.compared, g.changed, g.mostGaps, g.leftOut))
            .toList();
    String notes =
        "Only the listed comparable calls are claimed. Coverage and condition are unchecked. "
            + (unclaimed == 0
                ? ""
                : "Changes not claimed, because trials do not say which unsaved object is which, "
                    + "nor what was written: "
                    + unclaimed
                    + ". ")
            + (written.isEmpty()
                ? ""
                : "Neither the recording nor a trial says what was written. Only replays of the two "
                    + "versions were compared in this: "
                    + written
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
