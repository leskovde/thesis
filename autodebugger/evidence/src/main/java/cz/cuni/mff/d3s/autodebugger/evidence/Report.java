package cz.cuni.mff.d3s.autodebugger.evidence;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The checker's answer.
 *
 * @param rerun whether the trials were run again; if not, they are the producer's word
 * @param problems faults that make all trials unbelievable; if there are any, no claim is accepted
 */
public record Report(boolean rerun, List<String> problems, List<Ruling> rulings) {
  public Report {
    problems = List.copyOf(problems);
    rulings = List.copyOf(rulings);
  }

  public enum Status {
    /** Follows by rules that are proven sound for the model in {@code proofs}. */
    ACCEPTED,
    /** Follows only if replays may skip or reorder crossings. No proof covers this. */
    RELAXED_ONLY,
    REJECTED
  }

  public record Ruling(Claim claim, Status status, String reason) {}

  @Override
  public String toString() {
    String basis =
        rerun
            ? "Every trial was run again and showed the same."
            : "NOTHING WAS RUN AGAIN: the trials are taken as testimony.";
    return basis
        + problems.stream().map(p -> "\nProblem: " + p).collect(Collectors.joining())
        + rulings.stream().map(this::line).collect(Collectors.joining());
  }

  private String line(Ruling ruling) {
    String status =
        switch (ruling.status()) {
          case ACCEPTED -> "ACCEPTED";
          case RELAXED_ONLY -> "ACCEPTED ONLY UNDER RELAXED CROSSINGS, WITHOUT PROOF";
          case REJECTED -> "REJECTED";
        };
    if (!rerun && ruling.status() != Status.REJECTED) status += " IF THE TESTIMONY IS TRUE";
    return "\n" + status + ": " + Description.of(ruling.claim()) + ruling.reason();
  }
}
