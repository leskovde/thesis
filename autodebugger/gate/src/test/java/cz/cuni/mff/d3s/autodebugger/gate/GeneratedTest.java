package cz.cuni.mff.d3s.autodebugger.gate;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class GeneratedTest {
  static class Example {
    static int value(Object journal, int n) {
      return n;
    }

    static boolean positive(Object journal, int n) {
      return n > 0;
    }

    static boolean reads(Object journal, int n) {
      return journal.toString().isBlank();
    }

    static boolean correct(Object[] before, Object result, Throwable thrown, Object[] after) {
      return thrown == null && before[2].equals(result);
    }
  }

  private static final MethodRef METHOD =
      new MethodRef(Example.class.getName(), "value", "(Ljava/lang/Object;I)I");
  private static final List<Path> PATH = List.of(Path.of(System.getProperty("checks")));

  private static CallRecord generated(int n) {
    var value = new Value.Primitive(PrimitiveType.INT, n);
    var state =
        new Snapshot(
            List.of(new HeapNode.Opaque("java.lang.Thread", "not recorded")),
            List.of(new Value.Null(), new Value.Ref(0), value));
    var losses =
        List.of(
            new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/arg[0]", "journal"),
            new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "after/arg[0]", "journal"));
    return new CallRecord(
        n + 1,
        OptionalLong.empty(),
        METHOD,
        1,
        "main",
        0,
        1,
        new CallSite("Test", "test", "Test.java", 1),
        new Ambient("en", "UTC", Map.of()),
        state,
        List.of(),
        new Outcome.Returned(new Snapshot(List.of(), List.of(value))),
        state,
        losses);
  }

  private static Contracts permission(String name) throws Exception {
    String owner = Example.class.getName() + "#";
    return new Contracts(
        List.of(),
        List.of(),
        Optional.of(
            new Contracts.Permission(
                METHOD,
                Condition.pin(PATH, owner + name),
                Condition.pin(PATH, owner + "correct"))));
  }

  @Test
  void onlyReadingTheGapMakesThePermissionSilent() throws Exception {
    Calls source = () -> new Recording(List.of(generated(0), generated(1)), Set.of(), 0, List.of());
    var gate = new Gate(PATH, PATH, List.of(), Duration.ofSeconds(30));
    var ignores = gate.check(source, permission("positive"));
    assertEquals(
        Policy.Decision.ACCEPT,
        ignores.report().verdict().decision(),
        () -> ignores.report().verdict().toString());
    assertInstanceOf(Claim.WithGaps.class, ignores.evidence().claims().get(0));
    var reads = gate.check(source, permission("reads")).report();
    assertEquals(Policy.Decision.STOP, reads.verdict().decision());
    var first = reads.verdict().objections().get(0);
    assertEquals(Policy.Reason.SILENT, first.reason());
    assertTrue(first.detail().contains("before/arg[0]"), first::toString);
  }
}
