package cz.cuni.mff.d3s.autodebugger.contrast;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Trial;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Verdict;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.List;
import java.util.Optional;

/** Does the same primitive transition also separate the two classes in a second context? */
final class Specificity {
  static final int CANDIDATES = 16;

  private Specificity() {}

  record Control(CallRecord call, Edit.Primitive inverse, Snapshot changed) {}

  /** Select before observing any control replays. Never retry after an unfavourable response. */
  static Optional<Control> select(Snapshot source, Trial best, List<Donors.Ranked> candidates) {
    if (best.edits().size() != 1
        || !(best.edits().get(0) instanceof Edit.Primitive edit)
        || edit.from().type() != edit.to().type()) return Optional.empty();
    Edit.Primitive inverse = new Edit.Primitive(edit.path(), edit.to(), edit.from());
    for (Donors.Ranked ranked : candidates.subList(0, Math.min(CANDIDATES, candidates.size()))) {
      CallRecord call = ranked.call();
      if (best.donorId().orElseThrow() == call.id()
          || CanonicalForm.equivalent(call.before(), best.before())) continue;
      Difference plan = Difference.between(call.before(), source);
      int index = plan.edits().indexOf(inverse);
      if (index < 0 || plan.edits().lastIndexOf(inverse) != index) continue;
      if (!plan.keepsObjectsWhole(List.of(index))) continue;
      Snapshot changed = plan.apply(List.of(index));
      if (!CanonicalForm.equivalent(changed, source)
          && Difference.between(call.before(), changed).edits().equals(List.of(inverse)))
        return Optional.of(new Control(call, inverse, changed));
    }
    return Optional.empty();
  }

  /** A different exception (or a new throw instead of a wrong return) cannot confirm transfer. */
  static boolean reversed(Trial best, List<Trial> trials) {
    if (trials.size() < 4) return false;
    Trial baseline = trials.get(0);
    Trial control = trials.get(trials.size() - 2);
    Trial inverse = trials.get(trials.size() - 1);
    if (baseline.origin() != Origin.BASELINE
        || baseline.verdict() != Verdict.MISS
        || best.origin() != Origin.DONOR
        || best.verdict() != Verdict.HIT
        || !trials.contains(best)
        || best.edits().size() != 1
        || !(best.edits().get(0) instanceof Edit.Primitive edit)
        || edit.from().type() != edit.to().type()
        || control.origin() != Origin.CONTROL
        || !control.edits().isEmpty()
        || control.donorId().isEmpty()
        || !control.donorId().equals(inverse.donorId())
        || control.donorId().equals(best.donorId())
        || control.verdict() != Verdict.HIT
        || inverse.origin() != Origin.INVERSE
        || inverse.verdict() != Verdict.MISS
        || !(trials.get(0).replay() instanceof Replay.Observed source)
        || !(inverse.replay() instanceof Replay.Observed changed)) return false;
    Edit.Primitive expected = new Edit.Primitive(edit.path(), edit.to(), edit.from());
    if (!inverse.edits().equals(List.of(expected))
        || CanonicalForm.equivalent(control.before(), best.before())
        || CanonicalForm.equivalent(inverse.before(), baseline.before())
        || !Difference.between(baseline.before(), best.before()).edits().equals(best.edits())
        || !Difference.between(control.before(), inverse.before()).edits().equals(inverse.edits()))
      return false;
    if (source.outcome() instanceof Outcome.Returned)
      return changed.outcome() instanceof Outcome.Returned;
    return OutcomeClass.exact().same(source.outcome(), changed.outcome());
  }
}
