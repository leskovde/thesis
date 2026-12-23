package cz.cuni.mff.d3s.autodebugger.cli;

import static cz.cuni.mff.d3s.autodebugger.cli.InstalledTest.expect;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** Every command replays, and checks what it wrote, in the order that the recorded JVM had. */
@Timeout(180)
class IterationOrderTest {
  private static final MethodRef PICK = new MethodRef("Shelf", "pick", "(I)I");

  /** On JDK 17 and 21 the set starts with 3 under this order, and with 5 if none is known. */
  private static final Optional<TraceEvent.ImmutableOrder> RECORDED =
      Optional.of(new TraceEvent.ImmutableOrder(0x40000000L, true));

  @TempDir Path dir = Path.of(".");
  private String program = "";

  @BeforeEach
  void compile() throws Exception {
    Path source =
        Files.writeString(
            dir.resolve("Shelf.java"),
            """
            public final class Shelf {
              public static int pick(int amount) {
                int first = java.util.Set.of(1, 3, 5).iterator().next();
                if (amount == 0) throw new IllegalStateException("nothing from shelf " + first);
                return first;
              }

              public static boolean returned(
                  Object[] before, Object result, Throwable thrown, Object[] after) {
                return thrown == null;
              }
            }
            """);
    assertEquals(
        0,
        ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "-proc:none", "--release", "17", source.toString()));
    program = dir.toString();
  }

  private static CallRecord call(long id, int amount, Outcome outcome) {
    var state =
        new Snapshot(
            List.of(), List.of(new Value.Null(), new Value.Primitive(PrimitiveType.INT, amount)));
    return new CallRecord(
        id,
        OptionalLong.empty(),
        PICK,
        1,
        "main",
        0,
        1,
        new CallSite("Test", "test", "Test.java", 1),
        new Ambient("en", "UTC", Map.of()),
        state,
        List.of(),
        outcome,
        state,
        List.of());
  }

  /** What the program does under this order. Three calls with rising amounts. */
  private String record(String name, Optional<TraceEvent.ImmutableOrder> order, int from) {
    Path trace = dir.resolve(name);
    var nothing = new Outcome.Returned(new Snapshot(List.of(), List.of(new Value.Null())));
    try (var worker =
            new Replayer(
                List.of(dir), Set.of(), Duration.ofSeconds(30), List.of(dir), Set.of(), order);
        var sink = TraceFile.create(trace)) {
      sink.accept(new TraceEvent.SessionStarted(TraceFile.VERSION, "test", 1, false, order));
      for (int i = 0; i < 3; i++) {
        var seen =
            assertInstanceOf(
                Observation.Observed.class, worker.observe(call(i, from + i, nothing)));
        sink.accept(new TraceEvent.CallRecorded(call(i, from + i, seen.outcome())));
      }
      sink.accept(new TraceEvent.SessionEnded(3, 0));
    }
    return trace.toString();
  }

  @Test
  void replayAndComparisonsUseTheRecordedOrder() throws Exception {
    String trace = record("shelf.adbg", RECORDED, 0);
    String replayed = expect(0, "replay", trace, "--classpath", program);
    assertEquals(3, replayed.lines().filter(l -> l.contains("REPRODUCED")).count(), replayed);
    for (String command : List.of("fixcheck", "gate")) {
      expect(0, command, trace, "--old", program, "--new", program);
      String evidence = trace + "." + command + ".adce";
      assertEquals(RECORDED, EvidenceReader.read(Path.of(evidence)).order());
      expect(0, "check", evidence, "--old", program, "--new", program);
    }
  }

  @Test
  void contrastUsesTheRecordedOrder() throws Exception {
    String trace = record("shelf.adbg", RECORDED, 0);
    expect(0, "explain", trace, "0", "--classpath", program);
    expect(0, "check", trace + ".0.adce", "--classpath", program);
  }

  @Test
  void conditionsAreAskedInTheOrderOfTheirOwnRecording() throws Exception {
    String trace = record("shelf.adbg", RECORDED, 0);
    String other = record("other.adbg", Optional.empty(), 10);
    String condition =
        Files.writeString(
                dir.resolve("Condition.java"),
                """
                class Condition {
                  static boolean wrong(int amount) {
                    return java.util.Set.of(1, 3, 5).iterator().next() == 3;
                  }
                }
                """)
            .toString();
    String[] judgement = {
      "--classpath",
      program,
      "--property",
      "Shelf#returned([Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Throwable;"
          + "[Ljava/lang/Object;)Z",
      "--property-classpath",
      program,
      "--condition",
      condition
    };
    var refute = new ArrayList<>(List.of("refute", trace, "pick", "--held-out", other, "--json"));
    refute.addAll(List.of(judgement));
    String refuted = expect(0, refute.toArray(String[]::new));
    assertTrue(refuted.contains("\"kind\":\"TOO_WIDE\""), refuted);
    // In the other JVM the set started with 5, so the condition was false for all three calls.
    String heldOut = refuted.substring(refuted.indexOf("\"heldOut\""));
    assertTrue(heldOut.contains("\"rightFalse\":3"), refuted);
    var check = new ArrayList<>(List.of("check", trace + ".refuted.adce"));
    check.addAll(List.of(judgement));
    assertTrue(expect(0, check.toArray(String[]::new)).contains("WITHOUT PROOF"));
  }
}
