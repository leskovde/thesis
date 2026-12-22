package cz.cuni.mff.d3s.autodebugger.gate;

import java.util.*;

/** Translation of proofs/bend/gate.bend. The model uses natural numbers as opaque identities. */
public final class Decision {
  private Decision() {}

  public enum Answer {
    YES,
    NO,
    UNKNOWN
  }

  public enum Compared {
    EQUAL,
    DIFFERENT,
    NOT_COMPARABLE
  }

  public enum Reason {
    NOT_ON_HEAD,
    MISSING_CALL,
    TOOTHLESS,
    WEAKER,
    MAYBE_WEAKER,
    BROKEN,
    UNJUDGED,
    INCOMPARABLE,
    UNEXPLAINED
  }

  public record Row(
      String call, Compared compared, Answer permitted, Answer contracts, boolean approved) {}

  public record Report(
      String base,
      String to,
      Answer notWeaker,
      boolean weakeningApproved,
      Answer teeth,
      List<Row> rows) {
    public Report {
      rows = List.copyOf(rows);
    }
  }

  public record Stop(Reason why, Optional<String> call) {}

  /** The empty result means Accept. Keep all objections for the person, in model order. */
  public static Optional<Stop> decide(String head, List<String> known, Report report) {
    return objections(head, known, report).stream().findFirst();
  }

  public static List<Stop> objections(String head, List<String> known, Report report) {
    List<Stop> stops = new ArrayList<>();
    if (!head.equals(report.base())) stops.add(new Stop(Reason.NOT_ON_HEAD, Optional.empty()));
    decideCalls(known, report.rows(), stops);
    if (report.teeth() != Answer.YES) stops.add(new Stop(Reason.TOOTHLESS, Optional.empty()));
    decideRatchet(report.notWeaker(), report.weakeningApproved()).ifPresent(stops::add);
    decideRows(report.rows(), stops);
    return List.copyOf(stops);
  }

  private static void decideCalls(List<String> known, List<Row> rows, List<Stop> stops) {
    Set<String> now = new HashSet<>();
    for (Row row : rows) now.add(row.call());
    for (String call : known)
      if (!now.contains(call)) stops.add(new Stop(Reason.MISSING_CALL, Optional.of(call)));
  }

  private static Optional<Stop> decideRatchet(Answer notWeaker, boolean approved) {
    if (approved || notWeaker == Answer.YES) return Optional.empty();
    return Optional.of(
        new Stop(notWeaker == Answer.NO ? Reason.WEAKER : Reason.MAYBE_WEAKER, Optional.empty()));
  }

  private static void decideRows(List<Row> rows, List<Stop> stops) {
    for (Row row : rows) decideRow(row).ifPresent(stops::add);
  }

  private static Optional<Stop> decideRow(Row row) {
    if (row.contracts() == Answer.NO) return stop(Reason.BROKEN, row);
    if (row.approved()) return Optional.empty();
    if (row.contracts() == Answer.UNKNOWN) return stop(Reason.UNJUDGED, row);
    return explained(row);
  }

  private static Optional<Stop> explained(Row row) {
    return switch (row.compared()) {
      case EQUAL -> Optional.empty();
      case DIFFERENT ->
          row.permitted() == Answer.YES ? Optional.empty() : stop(Reason.UNEXPLAINED, row);
      case NOT_COMPARABLE -> stop(Reason.INCOMPARABLE, row);
    };
  }

  private static Optional<Stop> stop(Reason reason, Row row) {
    return Optional.of(new Stop(reason, Optional.of(row.call())));
  }
}
