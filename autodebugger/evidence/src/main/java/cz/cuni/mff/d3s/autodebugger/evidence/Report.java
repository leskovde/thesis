package cz.cuni.mff.d3s.autodebugger.evidence;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The checker's answer.
 *
 * @param rerun whether the trials were run again; if not, they are the producer's word
 * @param problems faults that make all trials unbelievable; if there are any, no claim is accepted
 */
public record Report(boolean rerun, String judgement, List<String> problems, List<Ruling> rulings) {
  public Report {
    problems = List.copyOf(problems);
    rulings = List.copyOf(rulings);
  }

  public enum Status {
    /** Follows by rules that are proven sound for the model in {@code proofs}. */
    ACCEPTED,
    /**
     * The same, from states of which something was not recorded. The model proves that it then
     * holds for the full states too, if the replayer noticed every read of a gap. So this is worth
     * something only after a rerun, and always as much as the replayer.
     */
    WITH_GAPS,
    /** Follows only if replays may skip or reorder crossings. No proof covers this. */
    RELAXED_ONLY,
    /**
     * It follows from the trials, but by a rule that is not in the proven model. Only after a rerun
     * it is confirmed.
     */
    WITHOUT_PROOF,
    REJECTED
  }

  public record Ruling(Claim claim, Status status, String reason) {}

  /**
   * Claims from states with gaps count only if the trials were run again: otherwise nothing but the
   * producer's word says that no gap was read. False also when nothing was claimed: an empty file
   * proves nothing.
   */
  public boolean allAccepted() {
    return !rulings.isEmpty()
        && rulings.stream()
            .allMatch(
                r -> r.status() == Status.ACCEPTED || (rerun && r.status() == Status.WITH_GAPS));
  }

  /** Weaker: every claim was confirmed by running it again, maybe by a rule without a proof. */
  public boolean allConfirmed() {
    return rerun
        && !rulings.isEmpty()
        && rulings.stream()
            .allMatch(
                r ->
                    r.status() == Status.ACCEPTED
                        || r.status() == Status.WITH_GAPS
                        || r.status() == Status.WITHOUT_PROOF);
  }

  @Override
  public String toString() {
    String basis;
    if (!rerun) basis = "NOTHING WAS RUN AGAIN: the trials are taken as testimony.";
    else if (!problems.isEmpty()) basis = "The trials were run again. THEY ARE NOT CREDIBLE.";
    else basis = "Every trial that showed something was run again and showed the same.";
    if (rulings.isEmpty()) basis += "\nNOTHING IS CLAIMED.";
    if (!judgement.isEmpty())
      basis += "\nJudgement: " + judgement.replaceAll("[\\p{Cc}\\p{Cf}\\u2028\\u2029]", "?");
    return basis
        + problems.stream().map(p -> "\nProblem: " + p).collect(Collectors.joining())
        + rulings.stream().map(this::line).collect(Collectors.joining());
  }

  private String line(Ruling ruling) {
    String status =
        switch (ruling.status()) {
          case ACCEPTED -> "ACCEPTED";
          case WITH_GAPS -> "ACCEPTED WITH UNTOUCHED GAPS";
          case RELAXED_ONLY -> "ACCEPTED ONLY UNDER RELAXED CROSSINGS, WITHOUT PROOF";
          case WITHOUT_PROOF ->
              rerun
                  ? "CONFIRMED BY RUNNING IT AGAIN, BY A RULE WITHOUT PROOF"
                  : "FOLLOWS BY A RULE WITHOUT PROOF";
          case REJECTED -> "REJECTED";
        };
    if (!rerun && ruling.status() != Status.REJECTED) status += " IF THE TESTIMONY IS TRUE";
    return "\n" + status + ": " + Description.of(ruling.claim()) + ruling.reason();
  }
}
