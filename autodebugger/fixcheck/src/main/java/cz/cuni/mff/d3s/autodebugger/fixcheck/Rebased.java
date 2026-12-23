package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.Optional;

/**
 * A call whose recorded behaviour the old version does not show again, for example because another
 * thread changed a shared object meanwhile. Two replays of the old version agreed, so what they
 * show takes the place of the recorded behaviour. It says nothing about the recorded run.
 *
 * @param call the record with the observed outcome and state after
 * @param path where the old version first differs from the recording
 * @param difference the values there, as recorded and then as observed
 */
public record Rebased(CallRecord call, String path, FixReport.Change difference) {
  /** Empty if the old version reproduced the call, or gave no answer, or two answers. */
  static Optional<Rebased> of(CallRecord call, Observation first, Replayer another) {
    if (!(Replayer.compare(call, first) instanceof Verdict.Diverged diverged)
        || !(first instanceof Observation.Observed seen)) return Optional.empty();
    CallRecord observed =
        new CallRecord(
            call.id(),
            call.parent(),
            call.method(),
            call.threadId(),
            call.threadName(),
            call.startNanos(),
            call.durationNanos(),
            call.caller(),
            call.ambient(),
            call.before(),
            call.interactions(),
            seen.outcome(),
            seen.after(),
            call.losses());
    if (!(another.observe(call) instanceof Observation.Observed second)
        || !(Replayer.compare(seen, second) instanceof Verdict.Reproduced)) return Optional.empty();
    var recorded = new Observation.Observed(call.outcome(), call.after(), CrossingPolicy.STRICT);
    return Optional.of(
        new Rebased(
            observed, diverged.path(), FirstChange.between(recorded, seen, diverged.path())));
  }
}
