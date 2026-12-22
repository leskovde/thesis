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
     * Follows if the replays read none of the declared gaps, and noticing that is up to the
     * replayer. The model proves the rules and the harmlessness of gaps, but not both together.
     */
    WITH_GAPS,
    /** Follows only if replays may skip or reorder crossings. No proof covers this. */
    RELAXED_ONLY,
    /** Everything it needs was run again and agrees, but the rule is not in the proven model. */
    WITHOUT_PROOF,
    REJECTED
  }

  public record Ruling(Claim claim, Status status, String reason) {}

  /** False also when nothing was claimed: an empty file proves nothing. */
  public boolean allAccepted() {
    return !rulings.isEmpty() && rulings.stream().allMatch(r -> r.status() == Status.ACCEPTED);
  }

  /** Weaker: every claim was confirmed by running it again, maybe by a rule without a proof. */
  public boolean allConfirmed() {
    return rerun
        && !rulings.isEmpty()
        && rulings.stream()
            .allMatch(r -> r.status() == Status.ACCEPTED || r.status() == Status.WITHOUT_PROOF);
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
          case WITHOUT_PROOF -> "CONFIRMED BY RUNNING IT AGAIN, BY A RULE WITHOUT PROOF";
          case REJECTED -> "REJECTED";
        };
    if (!rerun && ruling.status() != Status.REJECTED) status += " IF THE TESTIMONY IS TRUE";
    return "\n" + status + ": " + Description.of(ruling.claim()) + ruling.reason();
  }
}
