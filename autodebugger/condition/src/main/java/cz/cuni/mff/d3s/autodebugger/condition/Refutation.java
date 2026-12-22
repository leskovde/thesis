package cz.cuni.mff.d3s.autodebugger.condition;

import java.util.Optional;

/**
 * What became of the claim "a call goes wrong exactly when the condition holds". It is never
 * proven.
 *
 * @param counterexample the smallest one found, present exactly if REFUTED
 * @param recorded calls that really happened
 * @param created inputs that the refuter made by changing recorded ones, each counted once
 * @param replays that were spent on created inputs
 * @param firstAt how many recorded calls, then replays of created inputs, it took to find the first
 *     counterexample, or 0
 */
public record Refutation(
    Status status,
    Optional<Counterexample> counterexample,
    Tally recorded,
    Tally created,
    int replays,
    int firstAt) {
  public enum Status {
    REFUTED,
    /** No counterexample was found. That is not a proof; the counts say how hard it was tried. */
    SURVIVED,
    /** No counterexample, but only one outcome or only one value of the condition was seen. */
    UNTESTED
  }
}
