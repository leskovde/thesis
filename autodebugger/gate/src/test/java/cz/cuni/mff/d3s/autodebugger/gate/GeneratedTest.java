package cz.cuni.mff.d3s.autodebugger.gate;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.jar.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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

    static boolean silent(Object[] before, Object result, Throwable thrown, Object[] after) {
      return before[1].toString().isBlank();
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

  private static Contracts contracts(String name) throws Exception {
    var rule =
        new Contracts.Contract(METHOD, Condition.pin(PATH, Example.class.getName() + "#" + name));
    return new Contracts(List.of(rule), List.of(rule), Optional.empty());
  }

  @Test
  void aPredicateJarCannotAddUnboundClasses(@TempDir Path dir) throws IOException {
    var jar = dir.resolve("rules.jar");
    var manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().put(Attributes.Name.CLASS_PATH, "hidden.jar");
    try (var out = new JarOutputStream(Files.newOutputStream(jar), manifest)) {
      out.finish();
    }
    var gate = new Gate(PATH, PATH, List.of(jar), Duration.ofSeconds(30));
    var exc =
        assertThrows(
            IOException.class,
            () ->
                gate.check(
                    () -> new Recording(List.of(generated(1)), Set.of(), 0, List.of()),
                    contracts("correct")));
    assertTrue(exc.toString().contains("Indirect class path"), exc::toString);
  }

  @Test
  void onlyReadingTheGapMakesAPredicateSilent() throws Exception {
    Calls source = () -> new Recording(List.of(generated(0), generated(1)), Set.of(), 0, List.of());
    try (var worker = new Replayer(PATH, Duration.ofSeconds(30))) {
      assertEquals(
          FixReport.Answer.HOLDS,
          Condition.evaluate(
                  generated(1), Condition.pin(PATH, Example.class.getName() + "#positive"), worker)
              .answer());
      assertEquals(
          FixReport.Answer.NO_ANSWER,
          Condition.evaluate(
                  generated(1), Condition.pin(PATH, Example.class.getName() + "#reads"), worker)
              .answer());
    }
    var gate = new Gate(PATH, PATH, List.of(), Duration.ofSeconds(30));
    var ignores = gate.check(source, contracts("correct"));
    assertEquals(
        Policy.Vote.ACCEPT,
        ignores.report().verdict().decision(),
        () -> ignores.report().verdict().toString());
    assertInstanceOf(Claim.WithGaps.class, ignores.evidence().claims().get(0));
    var reads = gate.check(source, contracts("silent")).report();
    assertEquals(Policy.Vote.STOP, reads.verdict().decision());
    var first = reads.verdict().objections().get(0);
    assertEquals("UNJUDGED", first.reason());
    assertTrue(first.detail().contains("before/arg[0]"), first::toString);
  }
}
