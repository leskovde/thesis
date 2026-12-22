package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer.*;
import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Status.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Policy.*;
import static cz.cuni.mff.d3s.autodebugger.gate.Policy.Reason.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition.Result;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Status;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.*;
import org.junit.jupiter.api.Test;

class PolicyTest {
  private static final MethodRef METHOD = new MethodRef("Shop", "unit", "()I");
  private static final JavaProperty RULE =
      new JavaProperty(new MethodRef("Rules", "positive", "(I)Z"), "a".repeat(64));
  private static final OptionalLong ID = OptionalLong.of(1);

  private static Reading reading(Answer answer) {
    return new Reading(RULE, new Result(answer, ""));
  }

  private static Optional<Reading> optional(Answer answer) {
    return answer == NOT_REQUESTED ? Optional.empty() : Optional.of(reading(answer));
  }

  private static Row row(Status status, Answer scope, Answer required, Answer contract) {
    return new Row(
        1, status, "", optional(scope), optional(required), optional(contract).stream().toList());
  }

  @Test
  void eachMissingObligationStopsAndAllReasonsSurviveTogether() {
    var ok = row(UNCHANGED, NOT_REQUESTED, NOT_REQUESTED, HOLDS);
    var inside = row(CHANGED, HOLDS, HOLDS, HOLDS);
    var outside = row(CHANGED, DOES_NOT_HOLD, NOT_REQUESTED, HOLDS);
    var silent = row(UNCHANGED, NO_ANSWER, NOT_REQUESTED, HOLDS);
    var missed = row(UNCHANGED, HOLDS, DOES_NOT_HOLD, HOLDS);
    var unfaithful = row(UNFAITHFUL, NOT_REQUESTED, NOT_REQUESTED, NOT_REQUESTED);
    var unknown = row(UNKNOWN, NOT_REQUESTED, NOT_REQUESTED, NOT_REQUESTED);
    var broken = row(UNCHANGED, NOT_REQUESTED, NOT_REQUESTED, DOES_NOT_HOLD);
    var vacuous = new Tests(METHOD, Role.REQUIRED, RULE, ID, 1, 1, 2, 0, 0);
    var missing = new Tests(METHOD, Role.CONTRACT, RULE, ID, 0, 0, 0, 0, 0);
    var weak = new Ratchet(METHOD, RULE, Strength.WEAKER, ID);
    var maybe = new Ratchet(METHOD, RULE, Strength.UNKNOWN, ID);
    var all =
        new Facts(
            List.of(ok, inside, outside, silent, missed, unfaithful, unknown, broken),
            1,
            List.of("probe"),
            List.of(vacuous, missing),
            List.of(weak, maybe),
            List.of(METHOD),
            List.of());
    var verdict = decide(all);
    assertEquals(Policy.Decision.STOP, verdict.decision());
    assertEquals(
        List.of(
            OUTSIDE,
            SILENT,
            REQUIRED_FAILED,
            UNFAITHFUL_CALL,
            NOT_COMPARABLE,
            CONTRACT_FAILED,
            WEAKER,
            UNPROVEN,
            NO_REJECTION,
            UNTESTED,
            UNEXERCISED,
            DROPPED,
            RECORDING),
        verdict.objections().stream().map(Objection::reason).toList());
    for (var r :
        List.of(
            ok,
            inside,
            outside,
            silent,
            missed,
            unfaithful,
            unknown,
            broken,
            row(CHANGED, NOT_REQUESTED, NOT_REQUESTED, NOT_REQUESTED),
            row(CHANGED, HOLDS, NO_ANSWER, HOLDS),
            row(CHANGED, HOLDS, NOT_REQUESTED, HOLDS),
            row(UNCHANGED, NOT_REQUESTED, NOT_REQUESTED, NO_ANSWER))) {
      var decision =
          decide(
              new Facts(
                  List.of(r),
                  0,
                  List.of(),
                  List.of(),
                  List.of(),
                  List.of(METHOD),
                  List.of(METHOD)));
      assertEquals(
          List.of(ok, inside).contains(r) ? Policy.Decision.ACCEPT : Policy.Decision.STOP,
          decision.decision(),
          r::toString);
    }
    assertEquals(
        Policy.Decision.STOP,
        decide(new Facts(List.of(), 0, List.of(), List.of(), List.of(), List.of(), List.of()))
            .decision());
  }
}
