package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Policy.Vote.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.fixcheck.*;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.*;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/** The new version of a cache files its prices under a key with one more component. */
class NewFieldTest {
  private static final MethodRef PRICE = new MethodRef("Prices", "price", "(I)I");
  private static final String PRICES =
      """
      public final class Prices {
        public record Key(int band%s) {}
        public Key last;
        public final java.util.Map<Key, Integer> cache = new java.util.concurrent.ConcurrentHashMap<>();
        public int price(int band) {
          last = new Key(band%s);
          return cache.computeIfAbsent(last, k -> k.band() * %s);
        }
      }
      """;
  private static final String RULES =
      """
      public final class Rules {
        static boolean tenfold(Object[] before, Object result, Throwable thrown, Object[] after) {
          return (int) result == 10 * (int) before[1];
        }
        static boolean allow(Object[] before, Object old, Throwable failure, Object[] exit,
                             Object result, Throwable thrown, Object[] after) {
          return ((Prices) after[0]).last.tier() == 0;
        }
        static boolean noTier(Object[] before, Object result, Throwable thrown, Object[] after) {
          return ((Prices) after[0]).last.tier() == 0 && (int) result == 10 * (int) before[1];
        }
      }
      """;

  @TempDir Path dir = Path.of(".");

  private Path compile(String folder, String name, String source, Path... classPath)
      throws Exception {
    Path home = Files.createDirectories(dir.resolve(folder));
    Path file = Files.writeString(home.resolve(name + ".java"), source);
    String path = Stream.of(classPath).map(Path::toString).collect(Collectors.joining(":"));
    var javac = ToolProvider.getSystemJavaCompiler();
    String[] arguments = {
      "-proc:none", "--release", "17", "-cp", path + ":" + home, "-d", "" + home, "" + file
    };
    assertEquals(0, javac.run(null, null, null, arguments));
    return home;
  }

  private static Snapshot capture(Class<?> type, Object prices, int band) throws Exception {
    return ReflectiveCapture.snapshot(
        new Class<?>[] {type, int.class}, new Object[] {prices, band});
  }

  private static Recording record(Path program, int... bands) throws Exception {
    List<CallRecord> calls = new ArrayList<>();
    try (var loader = new URLClassLoader(new URL[] {program.toUri().toURL()})) {
      Class<?> type = loader.loadClass("Prices");
      Object prices = type.getConstructor().newInstance();
      for (int band : bands) {
        var before = capture(type, prices, band);
        Object result = type.getMethod("price", int.class).invoke(prices, band);
        calls.add(
            new CallRecord(
                calls.size() + 1L,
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
                    ReflectiveCapture.snapshot(new Class<?>[] {int.class}, new Object[] {result})),
                capture(type, prices, band),
                List.of()));
      }
    }
    return new Recording(calls, Set.of(), 0, List.of());
  }

  private Gate.Report check(Recording recording, Path old, Path next, String... rules)
      throws Exception {
    Path folder = compile("rules", "Rules", RULES, next);
    List<Contracts.Contract> contracts = new ArrayList<>();
    for (String rule : rules)
      contracts.add(
          new Contracts.Contract(PRICE, Condition.pin(List.of(next, folder), "Rules#" + rule)));
    return new Gate(List.of(old), List.of(next), List.of(folder), Duration.ofSeconds(30))
        .check(() -> recording, new Contracts(List.of(), contracts, List.of()))
        .report();
  }

  @Test
  void aKeyWithOneMoreComponent() throws Exception {
    Path old = compile("old", "Prices", PRICES.formatted("", "", "10"));
    Path next = compile("next", "Prices", PRICES.formatted(", int tier", ", 0", "10"));
    var report = check(record(old, 1, 2, 3), old, next, "tenfold");
    assertEquals(ACCEPT, report.verdict().decision(), () -> report.verdict().toString());
    assertEquals(new Gate.Counts(3, 0, 0, 0, 0), report.totals());
    assertEquals(List.of(new FixReport.AddedUse("Prices$Key", "tier", 3)), report.addedFields());
    assertTrue(
        report.structure().stream().anyMatch(s -> s.contains("Prices$Key#equals")),
        () -> report.structure().toString());

    // The recording does not say which tier the first price was for.
    var hit = check(record(old, 1, 2, 1), old, next, "tenfold");
    assertEquals(STOP, hit.verdict().decision());
    assertEquals(new Gate.Counts(2, 0, 1, 0, 0), hit.totals());
    assertTrue(hit.verdict().objections().get(0).detail().contains("Prices$Key.tier"));

    Path wrong = compile("wrong", "Prices", PRICES.formatted(", int tier", ", 0", "11"));
    var broken = check(record(old, 1, 2), old, wrong, "tenfold");
    assertEquals(new Gate.Counts(0, 2, 0, 0, 0), broken.totals());
    assertEquals(STOP, broken.verdict().decision());
  }

  @Test
  void aContractThatReadsTheNewComponentHasNoAnswer() throws Exception {
    Path old = compile("old", "Prices", PRICES.formatted("", "", "10"));
    Path next = compile("next", "Prices", PRICES.formatted(", int tier", ", 0", "10"));
    var report = check(record(old, 1, 2), old, next, "noTier");
    assertEquals(new Gate.Counts(2, 0, 0, 0, 0), report.totals());
    assertEquals(STOP, report.verdict().decision());
    for (var row : report.facts().rows())
      assertEquals(Decision.Answer.UNKNOWN, row.contracts().get(0).answer(), row::toString);
  }

  @Test
  void aPermissionThatReadsTheNewComponentHasNoAnswer() throws Exception {
    Path old = compile("old", "Prices", PRICES.formatted("", "", "10"));
    Path next = compile("next", "Prices", PRICES.formatted(", int tier", ", 0", "11"));
    Path folder = compile("rules", "Rules", RULES, next);
    var permission =
        new Contracts.Permission(
            PRICE,
            Condition.pin(List.of(next, folder), "Rules#allow"),
            new Scope(List.of("outcome", "after/receiver.cache")));
    var recording = record(old, 1);
    var report =
        new Gate(List.of(old), List.of(next), List.of(folder), Duration.ofSeconds(30))
            .check(() -> recording, new Contracts(List.of(), List.of(), List.of(permission)))
            .report();
    assertEquals(STOP, report.verdict().decision());
    var row = report.facts().rows().get(0);
    assertEquals(Decision.Answer.UNKNOWN, row.permission().orElseThrow().answer(), row::toString);
  }
}
