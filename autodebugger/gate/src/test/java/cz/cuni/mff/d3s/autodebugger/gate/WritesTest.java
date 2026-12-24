package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Policy.Vote.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.agent.*;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.fixcheck.*;
import cz.cuni.mff.d3s.autodebugger.gate.Contracts.*;
import cz.cuni.mff.d3s.autodebugger.scenarios.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** The shop logs some of the recorded calls to a file. Changes of this log are changes. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class WritesTest {
  static class Rules {
    static boolean sameQuote(
        Object[] before,
        Object old,
        Throwable failure,
        Object[] exit,
        Object result,
        Throwable thrown,
        Object[] after) {
      return Objects.equals(old, result) && failure == null && thrown == null;
    }
  }

  private static final Path OLD = Path.of(System.getProperty("targets"));
  private static final Path CHECKS = Path.of(System.getProperty("checks"));
  private static final Duration TIMEOUT = Duration.ofSeconds(30);
  private static final String LOG = "writes/receiver.engine.arg$1.calls";
  private static final MethodRef QUOTE =
      new MethodRef(
          "org.example.shop.CachingQuoteService",
          "quote",
          "(Ljava/lang/String;Ljava/lang/String;I)Lorg/example/shop/Quote;");
  private static final String LINE =
      """
            writer.write(String.join("\\t", fields));
            writer.write('\\n');
      """;
  @TempDir static Path dir = Path.of(".");
  private Calls calls = () -> new Recording(List.of(), Set.of(), 0, List.of(), Optional.empty());

  @BeforeAll
  void record() throws Exception {
    Path trace = dir.resolve("shop.adbg");
    try (var app = Launch.of(Scenario.SHOP, Variant.BUGGY).seeded(1).start()) {
      app.run(64);
      var config =
          new RecorderConfig(
              trace,
              List.of(MethodPattern.exactly(QUOTE)),
              new Budgets(20_000, 1_000_000, 100_000));
      try (var session = Recorder.attach(app.pid(), config)) {
        app.run(12);
        assertTrue(session.detach().notRestored().isEmpty());
      }
    }
    var all = Calls.recorded(trace, QUOTE::equals).read();
    // When the buffer of the log was full, the record has a write to an unsaved file. The checker
    // of the evidence refuses such records, so these calls stop every change.
    var checkable =
        all.calls().stream()
            .filter(c -> c.interactions().stream().allMatch(i -> i.losses().isEmpty()))
            .limit(8)
            .toList();
    assertEquals(8, checkable.size());
    calls =
        Calls.from(
            trace,
            new Recording(
                checkable, all.crossings(), all.dropped(), all.problems(), all.immutableOrder()));
  }

  /** The class path of a shop with another way to write a line. */
  private static List<Path> logging(String lines) throws IOException {
    Path file = Path.of("../scenarios/src/targets/java/org/example/support/Journal.java");
    String original = Files.readString(file);
    assertTrue(original.contains(LINE));
    Path folder = Files.createTempDirectory(dir, "patch");
    Path source =
        Files.writeString(folder.resolve("Journal.java"), original.replace(LINE, lines + "\n"));
    var javac = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler());
    // With the annotations of the original, or more methods than one would change.
    String classPath = OLD + File.pathSeparator + System.getProperty("java.class.path");
    String[] options = {
      "-proc:none", "--release", "17", "-cp", classPath, "-d", "" + folder, "" + source
    };
    assertEquals(0, javac.run(null, null, null, options));
    return List.of(folder, OLD);
  }

  private Gate.Result check(List<Path> old, List<Path> next, Contracts contracts) throws Exception {
    return new Gate(old, next, List.of(CHECKS), TIMEOUT).check(calls, contracts);
  }

  private static Contracts permitting(String... paths) throws Exception {
    var relation = Condition.pin(List.of(OLD, CHECKS), Rules.class.getName() + "#sameQuote");
    return new Contracts(
        List.of(),
        List.of(),
        Optional.of(new Permission(QUOTE, relation, new Scope(List.of(paths)))));
  }

  private static Set<String> reasons(Gate.Result result) {
    return result.report().verdict().objections().stream()
        .map(Policy.Objection::reason)
        .collect(Collectors.toSet());
  }

  private static final Contracts NONE = new Contracts(List.of(), List.of(), List.of());

  @Test
  void theSameTextInOtherPiecesIsNoChange() throws Exception {
    for (var next :
        List.of(List.of(OLD), logging("writer.append(String.join(\"\\t\", fields) + '\\n');"))) {
      var result = check(List.of(OLD), next, NONE);
      var report = result.report();
      assertEquals(ACCEPT, report.verdict().decision(), () -> report.verdict().toString());
      assertEquals(calls.read().calls().size(), report.totals().unchanged());
      var written = report.baseline().written();
      assertEquals(List.of(LOG), written.stream().map(Gate.Written::path).toList());
      assertFalse(written.get(0).calls().isEmpty());
      assertTrue(result.evidence().notes().contains(LOG + "=" + written.get(0).calls()));
    }
  }

  @Test
  void anotherLogIsAChangeThatOnlyItsOwnPermissionAllows() throws Exception {
    for (String lines :
        List.of(
            "writer.write(String.join(\";\", fields)); writer.write('\\n');",
            "writer.write(String.join(\"\\t\", fields));",
            "for (int i = 0; i < 2; i++) writer.write(String.join(\"\\t\", fields) + '\\n');")) {
      var next = logging(lines);
      var stopped = check(List.of(OLD), next, NONE);
      var report = stopped.report();
      assertEquals(Set.of("UNEXPLAINED"), reasons(stopped), lines);
      // Exactly the calls that wrote. The rest found their price in the cache.
      var wrote = report.baseline().written().get(0).calls();
      assertEquals(wrote.size(), report.totals().changed());
      assertEquals(report.facts().rows().size() - wrote.size(), report.totals().unchanged());
      assertEquals(LOG, report.example().orElseThrow().difference().orElseThrow().path());

      // The trials do not show the text, so no claim may call these calls changed or unchanged.
      assertTrue(stopped.evidence().notes().contains("no claim tells of a change in it"));
      for (var claim : stopped.evidence().claims()) {
        var plain = claim instanceof Claim.WithGaps gaps ? gaps.claim() : claim;
        var ids =
            plain instanceof Claim.ChangesExactly c
                ? c.calls()
                : ((Claim.ChangesRebased) plain).calls();
        assertTrue(Collections.disjoint(ids, wrote), claim::toString);
      }
    }
    var next = logging("writer.write(String.join(\";\", fields)); writer.write('\\n');");
    var allowed = check(List.of(OLD), next, permitting("outcome", LOG));
    assertEquals(
        ACCEPT, allowed.report().verdict().decision(), () -> "" + allowed.report().verdict());
    for (String other : List.of("writes/receiver.engine.arg$1.complaints", "after/receiver"))
      assertEquals(
          Set.of("UNEXPLAINED"), reasons(check(List.of(OLD), next, permitting("outcome", other))));
    // No relation sees the text, so nothing shows that this permission refuses anything.
    assertEquals(Set.of("TOOTHLESS"), reasons(check(List.of(OLD), next, permitting(LOG))));
  }

  @Test
  void aTimeThatNobodyRecordedStops() throws Exception {
    // The JDK reads this clock for itself, as its loggers do.
    var clock =
        logging(
            "writer.write(\"\" + new java.util.logging.LogRecord("
                + "java.util.logging.Level.INFO, \"\").getInstant());");
    // Without what other threads did, only the text can differ between two replays.
    var recorded = calls.read();
    var quiet = new ArrayList<CallRecord>();
    var wrote = new HashSet<Long>();
    new FixCheck(List.of(OLD), List.of(OLD), TIMEOUT, Optional.empty())
        .check(recorded, Set.of(), (call, row, old, next) -> quiet.add(call), true)
        .written()
        .values()
        .forEach(wrote::addAll);
    assertFalse(wrote.isEmpty());
    var recording =
        new Recording(
            quiet,
            recorded.crossings(),
            recorded.dropped(),
            recorded.problems(),
            recorded.immutableOrder());
    var report = new Gate(clock, clock, List.of(), TIMEOUT).check(() -> recording, NONE).report();
    assertEquals(0, report.totals().changed());
    for (var row : report.facts().rows())
      if (wrote.contains(row.id())) {
        assertEquals(FixReport.Status.UNKNOWN, row.status());
        assertTrue(row.reason().startsWith("Two replays of the old version differ"), row::reason);
        assertTrue(row.reason().contains(LOG), row::reason);
      } else assertEquals(FixReport.Status.UNCHANGED, row.status(), row::reason);
  }
}
