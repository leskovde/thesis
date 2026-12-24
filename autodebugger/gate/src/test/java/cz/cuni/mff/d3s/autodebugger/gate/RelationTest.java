package cz.cuni.mff.d3s.autodebugger.gate;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class RelationTest {
  static class Rules {
    static boolean bill(
        Object[] before,
        Object oldResult,
        Throwable oldThrown,
        Object[] oldAfter,
        Object result,
        Throwable thrown,
        Object[] after) {
      return (int) oldResult == 100
          && (int) result == 101
          && oldThrown == null
          && thrown == null
          && ((int[]) before[1])[0] == 20
          && ((int[]) oldAfter[1])[0] == 20;
    }

    static boolean broken(
        Object[] before,
        Object oldResult,
        Throwable oldThrown,
        Object[] oldAfter,
        Object result,
        Throwable thrown,
        Object[] after) {
      if (before.length > 0) throw new IllegalStateException("no price for " + new Object());
      return true;
    }

    static boolean brokenDiagnostic(
        Object[] before, Object result, Throwable thrown, Object[] after) {
      if (before.length > 0) throw new DiagnosticException();
      return true;
    }

    private static final class DiagnosticException extends RuntimeException {
      private static final long serialVersionUID = 1L;

      @Override
      public String getMessage() {
        throw new AssertionError("diagnostics must not call application code");
      }

      @Override
      public StackTraceElement[] getStackTrace() {
        throw new AssertionError("diagnostics must not call application code");
      }
    }

    static boolean cast(Object[] before, Object result, Throwable thrown, Object[] after) {
      return ((String) before[1]).isEmpty();
    }
  }

  private static Value integer(int i) {
    return new Value.Primitive(PrimitiveType.INT, i);
  }

  private static Snapshot points(int n) {
    return new Snapshot(
        List.of(new HeapNode.Array("[I", List.of(integer(n)))),
        List.of(new Value.Null(), new Value.Ref(0)));
  }

  private static Outcome price(int n) {
    return new Outcome.Returned(new Snapshot(List.of(), List.of(integer(n))));
  }

  @Test
  void aRuleWithoutAnAnswerSaysWhy() throws Exception {
    var cp = List.of(Path.of(System.getProperty("checks")));
    var call = call();
    try (var worker = new Replayer(cp, Duration.ofSeconds(30))) {
      var contract = Condition.pin(cp, Rules.class.getName() + "#cast");
      String reason = Condition.judge(call, contract, worker).reason();
      assertTrue(reason.startsWith("The rule threw java.lang.ClassCastException: "), reason);
      assertTrue(reason.matches("(?s).*, at RelationTest.java:\\d+"), reason);

      var custom = Condition.pin(cp, Rules.class.getName() + "#brokenDiagnostic");
      assertEquals(
          "The rule threw " + Rules.DiagnosticException.class.getName(),
          Condition.judge(call, custom, worker).reason());

      var permission = Condition.pin(cp, Rules.class.getName() + "#broken");
      var scope = Optional.of(new Scope(List.of("outcome/return")));
      var challenges = new Challenges(call.method(), permission, scope, true, worker);
      challenges.unchanged(call);
      challenges.challengeUnchanged();
      var tests = challenges.summary();
      assertTrue(tests.unanswered() > 1, tests::toString);
      String silence = tests.silence().orElseThrow();
      assertTrue(
          silence.contains("IllegalStateException: no price for java.lang.Object@..., at"),
          silence);
    }
  }

  private static CallRecord call() {
    return new CallRecord(
        1,
        OptionalLong.empty(),
        new MethodRef("Store", "price", "([I)I"),
        1,
        "main",
        0,
        1,
        new CallSite("Test", "test", "Test.java", 1),
        new Ambient("en", "UTC", Map.of()),
        points(20),
        List.of(),
        price(100),
        points(20),
        List.of());
  }

  @Test
  void permissionForTheBillCannotSpendPoints() throws Exception {
    var cp = List.of(Path.of(System.getProperty("checks")));
    var relation = Condition.pin(cp, Rules.class.getName() + "#bill");
    var call = call();
    var scope = new Scope(List.of("outcome/return"));
    try (var worker = new Replayer(cp, Duration.ofSeconds(30))) {
      for (int remaining : List.of(20, 0)) {
        var updated =
            new Observation.Observed(price(101), points(remaining), CrossingPolicy.STRICT);
        var answer = Condition.answer(worker.relation(call, updated, relation));
        assertEquals(FixReport.Answer.HOLDS, answer.answer(), answer::reason);
        assertEquals(
            remaining == 20,
            scope.sameElsewhere(call.outcome(), call.after(), updated.outcome(), updated.after()));
      }
      var unchanged = new Observation.Observed(call.outcome(), call.after(), CrossingPolicy.STRICT);
      assertEquals(
          FixReport.Answer.DOES_NOT_HOLD,
          Condition.answer(worker.relation(call, unchanged, relation)).answer());
    }
  }
}
