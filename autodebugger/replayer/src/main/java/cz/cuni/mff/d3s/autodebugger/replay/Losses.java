package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.List;
import java.util.Optional;

/**
 * Tells losses that are gaps in a state from losses that make a record unusable. An unsaved object
 * is a place in the state, and matters only when the replay reads it. Nothing in the state shows
 * the others: a missing crossing, a setting, or an object saved incompletely.
 */
final class Losses {
  private Losses() {}

  /** The first loss that no gap stands for. */
  static Optional<String> refusal(CallRecord call) {
    if (call.outcome() instanceof Outcome.Unfinished) return Optional.of("Unfinished outcome");
    for (Loss loss : call.losses())
      if (!isGap(loss, call.before(), call.outcome(), call.after())) return refuse(loss);
    for (Interaction crossing : call.interactions()) {
      if (crossing.outcome() instanceof Outcome.Unfinished)
        return Optional.of("Unfinished crossing " + crossing.method());
      for (Loss loss : crossing.losses())
        if (!isGap(loss, crossing.arguments(), crossing.outcome(), crossing.after()))
          return refuse(loss);
    }
    return Optional.empty();
  }

  private static Optional<String> refuse(Loss loss) {
    return Optional.of("Incomplete recording: " + loss);
  }

  private static boolean isGap(Loss loss, Snapshot before, Outcome outcome, Snapshot after) {
    if (loss.kind() == Loss.Kind.RECORDER_ERROR) return false;
    List<String> path = List.of(loss.where().split("/", 2));
    if (path.size() != 2) return false;
    return switch (path.get(0)) {
      case "before" -> Places.leadsToOpaque(before, path.get(1));
      case "outcome" -> Places.leadsToOpaque(outcome, path.get(1));
      case "after" -> Places.leadsToOpaque(after, path.get(1));
      default -> false;
    };
  }
}
