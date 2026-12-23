package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.contrast.Edit;
import cz.cuni.mff.d3s.autodebugger.evidence.Change;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.experiment.PortableSearch;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * A call on which the condition and the outcome disagree.
 *
 * @param call the recorded call that was run, with its surroundings and crossings
 * @param before the state it was run from
 * @param seen what the program did
 */
public record Counterexample(
    Kind kind, Input input, CallRecord call, Snapshot before, Trial.Observed seen) {
  public enum Kind {
    /** The condition holds and the call goes right. */
    TOO_WIDE,
    /** The condition does not hold and the call goes wrong. */
    TOO_NARROW
  }

  /** Where the input comes from, most convincing first. */
  public enum Input {
    /** The call really happened. */
    RECORDED,
    /** Made by putting values of one recorded call into another. */
    BORROWED,
    /** Holds a value that was made up. */
    INVENTED
  }

  /** How the state differs from the recorded one. Empty for a call that really happened. */
  public List<Edit> edits() {
    return Difference.between(call.before(), before).edits();
  }

  /** A created input may be one that the real program never sees. */
  public boolean created() {
    return input != Input.RECORDED;
  }

  /** Everything the independent checker needs to run this disagreement again. */
  public Evidence evidence(Program program, ConditionWorker condition) {
    Change change = PortableSearch.change(call, before);
    List<Trial> trials = new ArrayList<>();
    trials.add(
        trial(
            call.before(),
            new Trial.Observed(call.outcome(), call.after()),
            program.recorded(call)));
    if (created())
      trials.add(trial(before, seen, kind == Kind.TOO_WIDE ? Verdict.HIT : Verdict.MISS));
    Claim claim =
        Claim.WithGaps.ifAny(
            before, new Claim.Refutes(0, change, condition.pinned(), kind == Kind.TOO_WIDE));
    return new Evidence(
        List.of(program.version()),
        program.worker().immutableOrder(),
        List.of(call),
        program.rule(),
        trials,
        List.of(claim),
        created() ? "a created input, which may be impossible in the real program" : "");
  }

  private Trial trial(Snapshot state, Trial.Observed result, Verdict verdict) {
    return new Trial(0, call.id(), state, Trial.Policy.STRICT, result, verdict, kind.toString());
  }
}
