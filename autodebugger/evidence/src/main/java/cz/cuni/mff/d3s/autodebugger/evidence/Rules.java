package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The rules of {@code proofs/README.md}, one method each. They are given trials whose verdicts were
 * recomputed. Every state a claim is about is computed here, from the record and the edits.
 */
final class Rules {
  /** The only reason that the proven model does not know. */
  static final String IMPOSSIBLE_SHAPE = "an edit makes an object that Java cannot have";

  /** Why a claim does not follow. */
  static final class Unsupported extends Exception {
    Unsupported(String reason) {
      super(reason);
    }
  }

  /** A usable trial, in canonical form. */
  record Seen(
      int version,
      long call,
      Snapshot state,
      Behaviour behaviour,
      Verdict verdict,
      boolean strict) {}

  private final Map<Long, CallRecord> calls = new HashMap<>();
  private final List<Seen> trials;

  /** The most gaps in a state of a trial that the claim rests on. */
  private int gaps;

  /** What the claim says that nobody compared between versions. */
  private List<Claim.NewField> leftOut = List.of();

  private Set<String> classes = Set.of();

  Rules(List<CallRecord> calls, List<Seen> trials) {
    calls.forEach(call -> this.calls.put(call.id(), call));
    this.trials = trials;
  }

  void check(Claim claim) throws Unsupported {
    gaps = 0;
    leftOut = List.of();
    classes = Set.of();
    apply(claim instanceof Claim.WithGaps declared ? declared.claim() : claim);
    int said = claim instanceof Claim.WithGaps declared ? declared.gaps() : 0;
    require(
        gaps == said, "a state had " + gaps + " untouched gaps, but the claim declares " + said);
  }

  private void apply(Claim claim) throws Unsupported {
    if (claim instanceof Claim.Reproduces c) reproduces(c.version(), c.call());
    else if (claim instanceof Claim.Flips c) flips(c.version(), c.change());
    else if (claim instanceof Claim.FlipsMinimally c) flipsMinimally(c.version(), c.change());
    else if (claim instanceof Claim.Reverses c) reverses(c.version(), c.change(), c.other());
    else if (claim instanceof Claim.Refutes c) disagrees(c);
    else if (claim instanceof Claim.ChangesRebased c) changesRebased(c);
    else if (claim instanceof Claim.LeavingOut c) {
      leftOut = c.fields();
      classes = c.classes();
      int to =
          c.claim() instanceof Claim.ChangesRebased r
              ? r.to()
              : ((Claim.ChangesExactly) c.claim()).to();
      for (Seen trial : trials)
        if (trial.version() == to)
          require(!shows(trial.behaviour()), "a trial shows a field that the claim leaves out");
      apply(c.claim());
    } else changesExactly((Claim.ChangesExactly) claim);
  }

  private void reproduces(int version, long id) throws Unsupported {
    CallRecord call = call(id);
    require(Gaps.explainLosses(call), "the record of call " + id + " is incomplete");
    Behaviour recorded = Behaviour.recorded(call);
    require(
        shown(version, id, before(id), t -> t.strict() && t.behaviour().equals(recorded)),
        "no strict trial shows that call " + id + " reproduces in version " + version);
  }

  private void flips(int version, Change change) throws Unsupported {
    long id = change.call();
    reproduces(version, id);
    requireApplicable(change);
    require(
        shown(version, id, before(id), t -> t.strict() && t.verdict() == Verdict.MISS),
        "no strict trial shows that the recorded call " + id + " misses");
    require(ends(version, change, Verdict.HIT), "no trial shows that the changed call hits");
  }

  private void flipsMinimally(int version, Change change) throws Unsupported {
    flips(version, change);
    for (int i = 0; i < change.edits().size(); i++)
      require(
          ends(version, change.without(i), Verdict.MISS),
          "no trial shows that the call misses without edit " + i);
  }

  private void reverses(int version, Change change, long other) throws Unsupported {
    flips(version, change);
    require(
        change.edits().size() == 1
            && change.edits().get(0) instanceof Edit.Splice splice
            && isNumber(splice.old())
            && isNumber(splice.now()),
        "only one edit of one number can be reversed");
    Edit edit = change.edits().get(0);
    require(
        call(other).method().equals(call(change.call()).method())
            && new State(before(other))
                .way(edit.owner())
                .equals(new State(before(change.call())).way(edit.owner())),
        "call " + other + " has another method, or other types at the place of the edit");
    reproduces(version, other);
    Change back = new Change(other, before(other), List.of(edit.reversed()));
    requireApplicable(back);
    require(
        shown(version, other, before(other), t -> t.strict() && t.verdict() == Verdict.HIT),
        "no strict trial shows that call " + other + " hits");
    Behaviour recorded = Behaviour.recorded(call(change.call()));
    require(
        shown(
            version,
            other,
            state(back),
            t ->
                t.verdict() == Verdict.MISS
                    && Behaviour.alike(recorded.outcome(), t.behaviour().outcome())),
        "no trial shows that the reversed edit makes call " + other + " miss in the same way");
    require(!before(other).equals(state(change)), "the two calls that hit are the same");
    require(!state(back).equals(before(change.call())), "the two calls that miss are the same");
  }

  /** The half of a refutation that trials can show. The checker asks the condition itself. */
  private void disagrees(Claim.Refutes claim) throws Unsupported {
    reproduces(claim.version(), claim.change().call());
    requireApplicable(claim.change());
    Verdict wanted = claim.holds() ? Verdict.HIT : Verdict.MISS;
    require(
        shown(
            claim.version(),
            claim.change().call(),
            state(claim.change()),
            t -> t.strict() && t.verdict() == wanted),
        "no strict trial shows that the call is a " + wanted + " from this state");
  }

  private void changesExactly(Claim.ChangesExactly claim) throws Unsupported {
    require(claim.calls().containsAll(claim.changed()), "a changed call is not among the calls");
    for (long id : claim.calls()) {
      reproduces(claim.from(), id);
      Behaviour recorded = Behaviour.recorded(call(id));
      boolean changed = claim.changed().contains(id);
      require(
          shown(
              claim.to(),
              id,
              before(id),
              t -> t.strict() && alike(t.behaviour(), recorded) != changed),
          "no strict trial shows that call " + id + (changed ? " changes" : " stays the same"));
    }
  }

  /** Each call has to fail {@link #reproduces}, or the claim would hide what was recorded. */
  private void changesRebased(Claim.ChangesRebased claim) throws Unsupported {
    require(claim.calls().containsAll(claim.changed()), "a changed call is not among the calls");
    for (long id : claim.calls()) {
      CallRecord call = call(id);
      require(Gaps.explainLosses(call), "the record of call " + id + " is incomplete");
      Behaviour recorded = Behaviour.recorded(call);
      List<Behaviour> old =
          trials.stream()
              .filter(
                  t ->
                      t.strict()
                          && t.version() == claim.from()
                          && t.call() == id
                          && t.state().equals(before(id)))
              .map(Seen::behaviour)
              .toList();
      require(
          old.size() >= 2 && old.stream().allMatch(old.get(0)::equals),
          "no two strict trials show the same for call " + id + " in version " + claim.from());
      require(
          !old.get(0).equals(recorded),
          "call " + id + " reproduces in version " + claim.from() + ", so its record must be used");
      boolean changed = claim.changed().contains(id);
      require(
          shown(
              claim.to(),
              id,
              before(id),
              t -> t.strict() && alike(t.behaviour(), old.get(0)) != changed),
          "no strict trial shows that call " + id + (changed ? " changes" : " stays the same"));
    }
  }

  /** Whether the new version did the same, but for what the claim leaves out. */
  private boolean alike(Behaviour next, Behaviour old) {
    if (leftOut.isEmpty()) return next.equals(old);
    return sorted(next).equals(sorted(old));
  }

  /** Then somebody could have compared it, and it may well be the change. */
  private boolean shows(Behaviour seen) {
    return Stream.of(Behaviour.held(seen.outcome()), seen.after())
        .flatMap(state -> state.nodes().stream())
        .filter(HeapNode.Instance.class::isInstance)
        .flatMap(node -> ((HeapNode.Instance) node).fields().stream())
        .anyMatch(f -> leftOut.contains(new Claim.NewField(f.declaringClass(), f.name())));
  }

  private Behaviour sorted(Behaviour seen) {
    return Behaviour.of(
        HashOrder.without(classes, seen.outcome()), HashOrder.without(classes, seen.after()));
  }

  private boolean ends(int version, Change change, Verdict verdict) {
    return shown(version, change.call(), state(change), t -> t.verdict() == verdict);
  }

  private boolean shown(int version, long call, Snapshot state, Predicate<Seen> wanted) {
    gaps = Math.max(gaps, Gaps.count(state));
    return trials.stream()
        .anyMatch(
            t ->
                t.version() == version
                    && t.call() == call
                    && t.state().equals(state)
                    && wanted.test(t));
  }

  private void requireApplicable(Change change) throws Unsupported {
    Snapshot before = before(change.call());
    Snapshot joint = change.joint();
    int own = before.nodes().size();
    require(
        joint.nodes().size() >= own
            && joint.nodes().subList(0, own).equals(before.nodes())
            && joint.roots().equals(before.roots())
            && joint.statics().equals(before.statics()),
        "the change does not start from the recorded state");
    State state = new State(joint);
    require(state.fits(change.edits()), "an edit does not fit the recorded state");
    require(!state.changesLambda(change.edits()), "an edit changes what a lambda captured");
    Gaps missing = new Gaps(joint);
    for (Edit edit : change.edits())
      require(
          !(edit instanceof Edit.Splice splice)
              || !(missing.leadsToOne(splice.old()) || missing.leadsToOne(splice.now())),
          "an edit replaces or spreads something that was not recorded");
    require(state.keepsShapes(change.edits()), IMPOSSIBLE_SHAPE);
  }

  static Snapshot state(Change change) {
    return new State(change.joint()).after(change.edits());
  }

  private Snapshot before(long id) {
    return CanonicalForm.of(Objects.requireNonNull(calls.get(id)).before());
  }

  private CallRecord call(long id) throws Unsupported {
    CallRecord call = calls.get(id);
    if (call == null) throw new Unsupported("there is no record of call " + id);
    return call;
  }

  private static boolean isNumber(List<Value> values) {
    return values.size() == 1 && values.get(0) instanceof Value.Primitive;
  }

  private static void require(boolean condition, String otherwise) throws Unsupported {
    if (!condition) throw new Unsupported(otherwise);
  }
}
