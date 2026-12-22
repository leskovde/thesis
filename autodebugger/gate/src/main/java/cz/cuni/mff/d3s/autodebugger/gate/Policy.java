package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Status.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition.Result;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Status;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;

public final class Policy {
  private Policy() {}

  public enum Decision {
    ACCEPT,
    STOP
  }

  public enum Role {
    MAY_CHANGE,
    REQUIRED,
    CONTRACT
  }

  public enum Strength {
    RETAINED,
    WEAKER,
    UNKNOWN
  }

  public record Reading(JavaProperty predicate, Result result) {}

  public record Row(
      long id,
      Status status,
      String reason,
      Optional<Reading> scope,
      Optional<Reading> required,
      List<Reading> contracts) {
    public Row {
      contracts = List.copyOf(contracts);
    }
  }

  public record Tests(
      MethodRef target,
      Role role,
      JavaProperty predicate,
      OptionalLong example,
      int observed,
      int rejected,
      int mutations,
      int rejectedMutations,
      int unanswered) {}

  public record Ratchet(
      MethodRef target, JavaProperty removed, Strength strength, OptionalLong example) {}

  public record Facts(
      List<Row> rows,
      long dropped,
      List<String> problems,
      List<Tests> tests,
      List<Ratchet> ratchet,
      List<MethodRef> changed,
      List<MethodRef> entered) {
    public Facts {
      rows = List.copyOf(rows);
      problems = List.copyOf(problems);
      tests = List.copyOf(tests);
      ratchet = List.copyOf(ratchet);
      changed = List.copyOf(changed);
      entered = List.copyOf(entered);
    }
  }

  public enum Reason {
    NO_CALLS,
    RECORDING,
    DROPPED,
    UNFAITHFUL_CALL,
    NOT_COMPARABLE,
    SILENT,
    OUTSIDE,
    REQUIRED_FAILED,
    CONTRACT_FAILED,
    WEAKER,
    UNPROVEN,
    UNTESTED,
    NO_REJECTION,
    UNEXERCISED
  }

  public record Objection(Reason reason, OptionalLong call, String detail) {}

  public record Verdict(Decision decision, List<Objection> objections) {
    public Verdict {
      objections = List.copyOf(objections);
    }
  }

  /** No search, loading, replay or evaluation here. Preserve every objection in input order. */
  public static Verdict decide(Facts facts) {
    var stops = new ArrayList<Objection>();
    for (Row row : facts.rows()) {
      var id = OptionalLong.of(row.id());
      if (row.status() == UNKNOWN || row.status() == UNFAITHFUL) {
        stops.add(
            new Objection(
                row.status() == UNKNOWN ? Reason.NOT_COMPARABLE : Reason.UNFAITHFUL_CALL,
                id,
                row.reason()));
        continue;
      }
      var scope = row.scope().map(r -> r.result().answer()).orElse(DOES_NOT_HOLD);
      if (scope == HOLDS) {
        if (row.required().isEmpty())
          stops.add(new Objection(Reason.SILENT, id, "Missing required answer"));
        row.required().ifPresent(r -> require(stops, id, r, Reason.REQUIRED_FAILED));
      } else if (scope == DOES_NOT_HOLD) {
        if (row.status() == CHANGED)
          stops.add(
              new Objection(
                  Reason.OUTSIDE,
                  id,
                  row.scope()
                      .map(r -> r.predicate().method() + " did not allow this change")
                      .orElse("No permission")));
      } else stops.add(new Objection(Reason.SILENT, id, detail(row.scope().orElseThrow())));
      for (var reading : row.contracts()) require(stops, id, reading, Reason.CONTRACT_FAILED);
    }
    for (var r : facts.ratchet())
      if (r.strength() != Strength.RETAINED)
        stops.add(
            new Objection(
                r.strength() == Strength.WEAKER ? Reason.WEAKER : Reason.UNPROVEN,
                r.example(),
                r.target() + " lost " + r.removed().method()));
    for (var t : facts.tests()) {
      String predicate = t.role() + " " + t.predicate().method() + " for " + t.target();
      if (t.observed() == 0) stops.add(new Objection(Reason.UNTESTED, t.example(), predicate));
      else if (t.rejectedMutations() == 0 && (t.role() == Role.REQUIRED || t.rejected() == 0))
        stops.add(new Objection(Reason.NO_REJECTION, t.example(), predicate));
    }
    var entered = Set.copyOf(facts.entered());
    for (var method : facts.changed())
      if (!entered.contains(method))
        stops.add(new Objection(Reason.UNEXERCISED, OptionalLong.empty(), method.toString()));
    if (facts.rows().isEmpty())
      stops.add(new Objection(Reason.NO_CALLS, OptionalLong.empty(), "No calls"));
    if (facts.dropped() != 0)
      stops.add(new Objection(Reason.DROPPED, OptionalLong.empty(), facts.dropped() + " dropped"));
    for (var problem : facts.problems())
      stops.add(new Objection(Reason.RECORDING, OptionalLong.empty(), problem));
    return new Verdict(stops.isEmpty() ? Decision.ACCEPT : Decision.STOP, stops);
  }

  private static void require(
      List<Objection> stops, OptionalLong id, Reading reading, Reason failure) {
    var answer = reading.result().answer();
    if (answer != HOLDS)
      stops.add(
          new Objection(answer == DOES_NOT_HOLD ? failure : Reason.SILENT, id, detail(reading)));
  }

  private static String detail(Reading reading) {
    return reading.predicate().method()
        + " "
        + reading.result().answer()
        + " "
        + reading.result().reason();
  }
}
