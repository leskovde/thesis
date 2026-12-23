package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Decision.Answer.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition.Result;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Rebased;
import cz.cuni.mff.d3s.autodebugger.gate.Decision.Answer;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;

public final class Policy {
  private Policy() {}

  public enum Vote {
    ACCEPT,
    STOP
  }

  public enum Role {
    PERMISSION,
    CONTRACT
  }

  public record Reading(JavaProperty predicate, Result result) {
    Answer answer() {
      return switch (result.answer()) {
        case HOLDS -> YES;
        case DOES_NOT_HOLD -> NO;
        default -> UNKNOWN;
      };
    }

    String detail() {
      return predicate.method() + " " + result.answer() + " " + result.reason();
    }
  }

  public record Row(
      long id,
      String key,
      FixReport.Status status,
      String reason,
      Optional<Reading> permission,
      List<Reading> contracts) {
    public Row {
      contracts = List.copyOf(contracts);
    }

    Decision.Row model() {
      var compared =
          switch (status) {
            case CHANGED -> Decision.Compared.DIFFERENT;
            case UNCHANGED -> Decision.Compared.EQUAL;
            default -> Decision.Compared.NOT_COMPARABLE;
          };
      return new Decision.Row(
          key,
          compared,
          permission.map(Reading::answer).orElse(NO),
          all(contracts.stream().map(Reading::answer).toList()),
          false);
    }
  }

  /** Silence says why the predicate first gave no answer. It has no part in the decision. */
  public record Tests(
      MethodRef target,
      Role role,
      JavaProperty predicate,
      OptionalLong example,
      int observed,
      int rejected,
      int mutations,
      int rejectedMutations,
      int outside,
      int escaped,
      int unanswered,
      Optional<String> silence,
      boolean added) {
    Answer teeth() {
      if (escaped > 0) return NO;
      if (observed == 0) return UNKNOWN;
      if (!added || rejectedMutations > 0 || (role == Role.CONTRACT && rejected > 0)) return YES;
      return unanswered > 0 || mutations == 0 ? UNKNOWN : NO;
    }
  }

  public record Ratchet(
      MethodRef target,
      JavaProperty previous,
      Answer strength,
      OptionalLong example,
      String detail) {}

  public record Shortfall(MethodRef method, int requested, int generated) {}

  public record Facts(
      List<Row> rows,
      long dropped,
      List<String> problems,
      List<Tests> tests,
      List<Ratchet> ratchet,
      List<MethodRef> changed,
      List<MethodRef> entered,
      List<Shortfall> shortfalls) {
    public Facts {
      rows = List.copyOf(rows);
      problems = List.copyOf(problems);
      tests = List.copyOf(tests);
      ratchet = List.copyOf(ratchet);
      changed = List.copyOf(changed);
      entered = List.copyOf(entered);
      shortfalls = List.copyOf(shortfalls);
    }

    /** The same findings if the old version had to show the recorded behaviour of every call. */
    Facts strict(List<Rebased> rebased) {
      Map<Long, FixReport.Row> refused = new HashMap<>();
      rebased.forEach(r -> refused.put(r.strict().id(), r.strict()));
      return new Facts(
          rows.stream()
              .map(
                  r -> {
                    var strict = refused.get(r.id());
                    return strict == null
                        ? r
                        : new Row(
                            r.id(),
                            r.key(),
                            strict.status(),
                            strict.reason(),
                            Optional.empty(),
                            List.of());
                  })
              .toList(),
          dropped,
          problems,
          tests,
          ratchet,
          changed,
          entered,
          shortfalls);
    }

    Decision.Report model(Binding binding) {
      return new Decision.Report(
          binding.base(),
          binding.to(),
          all(ratchet.stream().map(Ratchet::strength).toList()),
          false,
          all(tests.stream().map(Tests::teeth).toList()),
          rows.stream().map(Row::model).toList());
    }
  }

  public record Objection(String reason, OptionalLong call, String detail) {}

  public record Verdict(Vote decision, List<Objection> objections) {
    public Verdict {
      objections = List.copyOf(objections);
    }
  }

  private static Answer all(List<Answer> answers) {
    return answers.contains(NO) ? NO : answers.contains(UNKNOWN) ? UNKNOWN : YES;
  }

  public static Verdict decide(Facts facts, Binding binding, Gate.History history) {
    List<Objection> stops = new ArrayList<>();
    preconditions(facts, stops);
    Map<String, Row> rows = new HashMap<>();
    facts.rows().forEach(r -> rows.put(r.key(), r));
    for (var stop : Decision.objections(history.head(), history.known(), facts.model(binding))) {
      String why = stop.why().name();
      switch (stop.why()) {
        case NOT_ON_HEAD ->
            stops.add(
                new Objection(
                    why, OptionalLong.empty(), binding.base() + " expected " + history.head()));
        case MISSING_CALL ->
            stops.add(new Objection(why, OptionalLong.empty(), stop.call().orElseThrow()));
        case TOOTHLESS -> {
          for (var t : facts.tests())
            if (t.teeth() != YES)
              stops.add(
                  new Objection(
                      why,
                      t.example(),
                      t.role()
                          + " "
                          + t.predicate().method()
                          + " for "
                          + t.target()
                          + " "
                          + t.teeth()));
        }
        case WEAKER, MAYBE_WEAKER -> {
          for (var strength : List.of(NO, UNKNOWN))
            for (var r : facts.ratchet())
              if (r.strength() == strength)
                stops.add(
                    new Objection(
                        strength == NO ? "WEAKER" : "MAYBE_WEAKER",
                        r.example(),
                        r.target() + " " + r.previous().method() + " " + r.detail()));
        }
        default -> {
          var row = Objects.requireNonNull(rows.get(stop.call().orElseThrow()));
          var id = OptionalLong.of(row.id());
          for (var answer : List.of(NO, UNKNOWN))
            for (var r : row.contracts())
              if (r.answer() == answer)
                stops.add(new Objection(answer == NO ? "BROKEN" : "UNJUDGED", id, r.detail()));
          if (row.model().compared() == Decision.Compared.NOT_COMPARABLE)
            stops.add(new Objection("INCOMPARABLE", id, row.status() + " " + row.reason()));
          if (row.status() == FixReport.Status.CHANGED && row.model().permitted() != YES)
            stops.add(
                new Objection(
                    "UNEXPLAINED",
                    id,
                    row.permission().map(Reading::detail).orElse("No permission")));
        }
      }
    }
    return new Verdict(stops.isEmpty() ? Vote.ACCEPT : Vote.STOP, stops);
  }

  /** Additional operational checks. The laws in Bend do not cover these. */
  private static void preconditions(Facts facts, List<Objection> stops) {
    for (var shortfall : facts.shortfalls())
      stops.add(
          new Objection(
              "GENERATION_SHORTFALL",
              OptionalLong.empty(),
              "Generated only "
                  + shortfall.generated()
                  + " of "
                  + shortfall.requested()
                  + " calls of "
                  + shortfall.method()));
    if (facts.rows().isEmpty())
      stops.add(new Objection("NO_CALLS", OptionalLong.empty(), "No calls"));
    if (facts.dropped() != 0)
      stops.add(new Objection("DROPPED", OptionalLong.empty(), facts.dropped() + " dropped"));
    for (var problem : facts.problems())
      stops.add(new Objection("RECORDING", OptionalLong.empty(), problem));
    var entered = Set.copyOf(facts.entered());
    for (var method : facts.changed())
      if (!entered.contains(method))
        stops.add(new Objection("UNEXERCISED", OptionalLong.empty(), method.toString()));
    for (var test : facts.tests())
      if (test.observed() == 0)
        stops.add(
            new Objection(
                "UNJUDGED",
                OptionalLong.empty(),
                "No applicable calls for " + test.target() + " " + test.predicate().method()));
  }
}
