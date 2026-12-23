package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Policy.Vote.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixCheck;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** Two calls fill a shared cache. During the second one another thread adds a price. */
class RebaseTest {
  static class Rules {
    static boolean tenfold(Object[] before, Object result, Throwable thrown, Object[] after) {
      return result instanceof Integer price && price == 10 * (int) before[1];
    }
  }

  private static final Duration TIMEOUT = Duration.ofSeconds(30);
  private static final Path CHECKS = Path.of(System.getProperty("checks"));
  private static final MethodRef PRICE = new MethodRef("Prices", "price", "(I)I");
  private static final Contracts NONE = new Contracts(List.of(), List.of(), List.of());
  @TempDir Path dir = Path.of(".");

  private Path program(String name, String body) throws Exception {
    Path folder = Files.createDirectory(dir.resolve(name));
    Path source =
        Files.writeString(
            folder.resolve("Prices.java"),
            """
            public final class Prices {
              private final java.util.Map<Integer, Integer> cache =
                  new java.util.concurrent.ConcurrentHashMap<>();

              public int price(int key) {
                %s
              }
            }
            """
                .formatted(body));
    assertEquals(
        0,
        ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "-proc:none", "--release", "17", source.toString()));
    return folder;
  }

  private static Snapshot capture(Object prices, int key) throws IllegalAccessException {
    return ReflectiveCapture.snapshot(
        new Class<?>[] {prices.getClass(), int.class}, new Object[] {prices, key});
  }

  private Path record(Path program) throws Exception {
    Path trace = dir.resolve(program.getFileName() + ".adbg");
    try (var loader = new URLClassLoader(new URL[] {program.toUri().toURL()});
        var sink = TraceFile.create(trace)) {
      Class<?> type = loader.loadClass("Prices");
      Object prices = type.getConstructor().newInstance();
      var price = type.getMethod("price", int.class);
      var entered = new CountDownLatch(1);
      var added = new CountDownLatch(1);
      var other =
          new Thread(
              () -> {
                try {
                  entered.await();
                  price.invoke(prices, 7);
                  added.countDown();
                } catch (ReflectiveOperationException | InterruptedException e) {
                  throw new IllegalStateException(e);
                }
              });
      other.start();
      sink.accept(new TraceEvent.SessionStarted(TraceFile.VERSION, "test", 1, false));
      for (int key = 1; key <= 2; key++) {
        Snapshot before = capture(prices, key);
        if (key == 2) {
          // The recorder has saved the state at entry, and the other thread is faster.
          entered.countDown();
          assertTrue(added.await(30, java.util.concurrent.TimeUnit.SECONDS));
        }
        Object result = price.invoke(prices, key);
        sink.accept(
            new TraceEvent.CallRecorded(
                new CallRecord(
                    key,
                    OptionalLong.empty(),
                    PRICE,
                    1,
                    "main",
                    0,
                    1,
                    new CallSite("Test", "test", "Test.java", 1),
                    new Ambient("en", "UTC", Map.of()),
                    before,
                    List.of(),
                    new Outcome.Returned(
                        ReflectiveCapture.snapshot(
                            new Class<?>[] {int.class}, new Object[] {result})),
                    capture(prices, key),
                    List.of())));
      }
      sink.accept(new TraceEvent.SessionEnded(2, 0));
      other.join();
    }
    return trace;
  }

  private static final String CACHED = "return cache.computeIfAbsent(key, k -> k * 10);";

  private static Gate gate(Path old, Path next, boolean strict) {
    return new Gate(List.of(old), List.of(next), List.of(CHECKS), TIMEOUT, strict);
  }

  private static List<String> reasons(Policy.Verdict verdict) {
    return verdict.objections().stream().map(o -> o.reason() + o.call()).toList();
  }

  private static Report rerun(Evidence evidence, Path old, Path next) {
    try (var first = new Replayer(List.of(old), TIMEOUT);
        var second = new Replayer(List.of(next), TIMEOUT)) {
      return Checker.check(
          evidence,
          (version, call, state, policy) -> {
            var worker = version.equals("old") ? first : second;
            var seen =
                assertInstanceOf(
                    Observation.Observed.class, worker.observe(new Neighbour(call, state)));
            return new Trial.Observed(seen.outcome(), seen.after());
          });
    }
  }

  private static Report.Status claiming(Evidence e, List<Trial> trials, Claim claim, Path program) {
    var forged =
        new Evidence(e.versions(), e.order(), e.calls(), e.rule(), trials, List.of(claim), "");
    return rerun(forged, program, program).rulings().get(0).status();
  }

  @Test
  void aCallThatAnotherThreadDisturbedIsComparedFromItsInput() throws Exception {
    Path old = program("old", CACHED);
    Path same =
        program("same", "int price = key * 10; cache.putIfAbsent(key, price); return price;");
    Path trace = record(old);
    var calls = Calls.recorded(trace, PRICE::equals);
    var recorded = calls.read().calls();

    var result = gate(old, same, false).check(calls, NONE);
    var report = result.report();
    assertEquals(ACCEPT, report.verdict().decision(), () -> report.verdict().toString());
    assertEquals(new Gate.Counts(2, 0, 0, 0, 0), report.totals());
    var rebased = report.baseline().rebased();
    assertEquals(1, rebased.size());
    assertEquals(PRICE, rebased.get(0).method());
    assertEquals(2, rebased.get(0).compared());
    assertEquals(List.of(2L), rebased.get(0).calls().stream().map(Gate.RebasedCall::id).toList());
    var first = rebased.get(0).calls().get(0).first();
    assertTrue(first.path().startsWith("after/receiver.cache"), first::toString);
    assertNotEquals(first.before(), first.after());

    // The strict rule gives the same objections, whether it is asked on the side or in force.
    var strict = gate(old, same, true).check(calls, NONE).report();
    assertEquals(STOP, strict.verdict().decision());
    assertEquals(List.of("INCOMPARABLE" + OptionalLong.of(2)), reasons(strict.verdict()));
    assertTrue(strict.verdict().objections().get(0).detail().startsWith("UNFAITHFUL"));
    assertEquals(strict.verdict(), report.baseline().underStrictRule());
    assertEquals(strict.verdict(), strict.baseline().underStrictRule());
    assertEquals(0, strict.baseline().count());

    // Neither the default of fixcheck nor a batch that is no recording has this exception.
    var plain = new FixCheck(List.of(old), List.of(same), TIMEOUT, Optional.empty());
    assertEquals(
        1,
        plain
            .check(calls.read(), Set.of(), (call, row, a, b) -> {})
            .report()
            .totals()
            .unfaithful());
    var recording = calls.read();
    var batch = gate(old, same, false).check(() -> recording, NONE).report();
    assertEquals(strict.verdict(), batch.verdict());

    // The evidence keeps the record, and says that the old version does something else.
    var evidence = result.evidence();
    assertEquals(recorded, evidence.calls());
    assertTrue(evidence.notes().contains("Re-based"));
    assertEquals(
        List.of(
            new Claim.ChangesExactly(0, 1, List.of(1L), List.of()),
            new Claim.ChangesRebased(0, 1, List.of(2L), List.of())),
        evidence.claims());
    assertFalse(Checker.check(evidence).allConfirmed());
    var confirmed = rerun(evidence, old, same);
    assertTrue(confirmed.allConfirmed(), confirmed::toString);
    assertFalse(confirmed.allAccepted());
    assertTrue(confirmed.toString().contains("what was recorded, but"), confirmed::toString);

    // Both replays that ran are in the evidence, and not one of them twice.
    var twoReplays = plain.check(calls.read(), Set.of(), (call, row, a, b) -> {}, true);
    var again = twoReplays.rebased().get(0).again();
    var written = twoReplays.evidence().trials();
    var one = assertInstanceOf(Trial.Observed.class, written.get(2).result());
    var other = assertInstanceOf(Trial.Observed.class, written.get(3).result());
    assertEquals(List.of(0, 1, 0, 0, 1), written.stream().map(Trial::version).toList());
    assertSame(again.after(), other.after());
    assertSame(again.outcome(), other.outcome());
    assertNotSame(again.after(), one.after());

    // One of two calls is not most of them. If it is the only one, the report warns, and accepts.
    assertEquals(List.of(), report.baseline().warnings());
    var second =
        new Recording(
            recorded.subList(1, 2),
            recording.crossings(),
            recording.dropped(),
            recording.problems(),
            recording.immutableOrder());
    var alone = gate(old, same, false).check(Calls.from(trace, second), NONE).report();
    assertEquals(ACCEPT, alone.verdict().decision());
    assertTrue(alone.baseline().warnings().get(0).contains("(1 of 1)"));

    var trials = evidence.trials();
    var honest = new Claim.ChangesRebased(0, 0, List.of(2L), List.of());
    assertEquals(Report.Status.WITHOUT_PROOF, claiming(evidence, trials, honest, old));
    var once = Stream.of(trials.get(0), trials.get(2)).toList();
    for (var claim :
        List.of(
            new Claim.Reproduces(0, 2),
            new Claim.ChangesExactly(0, 0, List.of(2L), List.of()),
            new Claim.ChangesRebased(0, 0, List.of(2L), List.of(2L)),
            new Claim.ChangesRebased(0, 0, List.of(), List.of(2L)),
            new Claim.WithGaps(1, honest)))
      assertEquals(Report.Status.REJECTED, claiming(evidence, trials, claim, old), claim::toString);
    assertEquals(Report.Status.REJECTED, claiming(evidence, once, honest, old));
    // A call that reproduces has to be compared with its record, however often it was replayed.
    var twice = Stream.concat(trials.stream(), Stream.of(trials.get(0))).toList();
    var evasive = new Claim.ChangesRebased(0, 0, List.of(1L), List.of());
    assertEquals(Report.Status.REJECTED, claiming(evidence, twice, evasive, old));
  }

  @Test
  void twoDifferentReplaysStillStop() throws Exception {
    // Numbers of threads come from a counter in the JDK, which other calls advance, too.
    Path old =
        program(
            "old",
            """
            long number = new Thread(() -> {}).getId();
            cache.put(key, 0);
            return key == 1 ? 0 : (int) number;
            """);
    var report =
        gate(old, old, false).check(Calls.recorded(record(old), PRICE::equals), NONE).report();
    assertEquals(List.of("INCOMPARABLE" + OptionalLong.of(2)), reasons(report.verdict()));
    assertEquals(new Gate.Counts(1, 0, 0, 1, 0), report.totals());
    assertEquals(0, report.baseline().count());
  }

  @Test
  void aNewVersionThatBreaksADisturbedCallIsStopped() throws Exception {
    Path old = program("old", CACHED);
    var calls = Calls.recorded(record(old), PRICE::equals);
    var rule =
        new Contracts.Contract(
            PRICE, Condition.pin(List.of(old, CHECKS), Rules.class.getName() + "#tenfold"));
    var rules = new Contracts(List.of(rule), List.of(rule), List.of());
    Path free = program("free", "return cache.computeIfAbsent(key, k -> k == 2 ? 0 : k * 10);");
    var broken = gate(old, free, false).check(calls, rules);
    assertEquals(
        List.of("BROKEN" + OptionalLong.of(2), "UNEXPLAINED" + OptionalLong.of(2)),
        reasons(broken.report().verdict()));
    var example = broken.report().example().orElseThrow().difference().orElseThrow();
    assertEquals(List.of("20", "0"), List.of(example.before(), example.after()));
    assertTrue(
        broken
            .evidence()
            .claims()
            .contains(new Claim.ChangesRebased(0, 1, List.of(2L), List.of(2L))));

    // This one does itself what the other thread did, so it ends exactly as was recorded.
    Path imitation = program("imitation", "if (key == 2) cache.put(7, 70);" + CACHED);
    var hidden = gate(old, imitation, false).check(calls, rules);
    assertEquals(List.of("UNEXPLAINED" + OptionalLong.of(2)), reasons(hidden.report().verdict()));
    assertTrue(rerun(hidden.evidence(), old, imitation).allConfirmed());
  }
}
