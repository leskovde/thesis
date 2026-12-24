package cz.cuni.mff.d3s.autodebugger.gate;

import static cz.cuni.mff.d3s.autodebugger.gate.Policy.Vote.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.agent.*;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.fixcheck.*;
import cz.cuni.mff.d3s.autodebugger.gate.Contracts.*;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.scenarios.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import javax.tools.ToolProvider;
import org.example.shop.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScenarioTest {
  private static final Path OLD = Path.of(System.getProperty("targets"));
  private static final Path CHECKS = Path.of(System.getProperty("checks"));
  private static final Duration TIMEOUT = Duration.ofSeconds(30);
  private static final MethodRef TOTALS =
      new MethodRef(
          "org.example.billing.VatTotalsCalculator",
          "totals",
          "(Lorg/example/billing/Order;)Lorg/example/billing/Totals;");
  private static final MethodRef BAND =
      new MethodRef("org.example.shop.VolumeDiscount", "band", "(I)I");
  @TempDir Path dir = Path.of(".");

  private Path record(Scenario scenario, MethodRef target, int n) throws Exception {
    var trace = dir.resolve("session.adbg");
    try (var app = Launch.of(scenario, Variant.BUGGY).seeded(1).start()) {
      app.run(64);
      var config =
          new RecorderConfig(
              trace,
              List.of(MethodPattern.exactly(target)),
              new Budgets(20_000, 1_000_000, 100_000));
      try (var session = Recorder.attach(app.pid(), config)) {
        assertTrue(session.started().failed().isEmpty());
        app.run(n);
        assertTrue(session.detach().notRestored().isEmpty());
      }
    }
    return trace;
  }

  private Gate overlay(MethodRef target, String from, String to) throws IOException {
    Path file =
        Path.of("../scenarios/src/targets/java", target.className().replace('.', '/') + ".java");
    Path folder = Files.createTempDirectory(dir, "patch");
    String original = Files.readString(file);
    String changed = original.replace(from, to);
    assertNotEquals(original, changed);
    var source = Files.writeString(folder.resolve(file.getFileName()), changed);
    assertEquals(
        0,
        ToolProvider.getSystemJavaCompiler()
            .run(
                null,
                null,
                null,
                "-proc:none",
                "--release",
                "17",
                "-cp",
                OLD.toString(),
                "-d",
                folder.toString(),
                source.toString()));
    return new Gate(List.of(OLD), List.of(folder, OLD), List.of(CHECKS), TIMEOUT);
  }

  private static JavaProperty pin(Class<?> rules, String name) throws Exception {
    return Condition.pin(List.of(OLD, CHECKS), rules.getName() + "#" + name);
  }

  private static void stopped(Gate.Report report, String... reasons) {
    assertEquals(STOP, report.verdict().decision());
    var observed =
        report.verdict().objections().stream().map(Policy.Objection::reason).distinct().toList();
    assertEquals(
        List.of(reasons),
        observed,
        () -> report.verdict().objections().stream().limit(2).toList().toString());
  }

  @Test
  void permissionIsNotEnoughEvenWhenItExplainsEveryDifference() throws Exception {
    Path trace = record(Scenario.BILLING, TOTALS, 160);
    var calls = Calls.recorded(trace, TOTALS::equals);
    var permission =
        new Permission(
            TOTALS, pin(BillingRules.class, "fix"), new Scope(List.of("outcome/return")));
    var balance = new Contract(TOTALS, pin(BillingRules.class, "balanced"));
    var contracts = new Contracts(List.of(balance), List.of(balance), Optional.of(permission));
    String round = "tender(order.payment(), line.netHellers())";
    var correct = overlay(TOTALS, round, "line.netHellers()");
    var allowed = correct.check(calls, contracts);
    assertEquals(
        ACCEPT, allowed.report().verdict().decision(), () -> allowed.report().verdict().toString());
    assertTrue(Checker.check(allowed.evidence()).allAccepted());
    assertEquals(5, allowed.report().totals().changed());
    assertTrue(
        allowed.report().facts().tests().stream()
            .anyMatch(
                t ->
                    t.role() == Policy.Role.PERMISSION
                        && t.rejected() >= 5
                        && t.rejectedMutations() > 0));

    var batch = CallGenerator.generate(calls.read(), List.of(OLD), TIMEOUT, 5, 1);
    var counts = batch.summary().methods().get(0);
    assertEquals(5, counts.examples().size());
    assertEquals(allowed.report().facts().rows().size(), counts.generated(), counts::toString);
    assertTrue(counts.novel() > 100, counts::toString);
    var onGenerated = correct.check(batch, contracts).report();
    assertEquals(ACCEPT, onGenerated.verdict().decision(), () -> onGenerated.verdict().toString());
    assertTrue(onGenerated.totals().changed() > 0);

    var wrong =
        overlay(TOTALS, round, "line.netHellers() + (order.payment()==Payment.CASH ? 1 : 0)");
    var comparison =
        new FixCheck(
                List.of(OLD, CHECKS),
                wrong.newPath(),
                TIMEOUT,
                Optional.of(pin(BillingRules.class, "cash")))
            .check(trace, TOTALS::equals);
    assertTrue(comparison.report().totals().changed() > 0);
    assertEquals(0, comparison.report().exitCode());
    var blocked = wrong.check(calls, contracts).report();
    stopped(blocked, "UNEXPLAINED");
    var example = blocked.example().orElseThrow();
    assertEquals("outcome/return.netHellers", example.difference().orElseThrow().path());
    assertEquals(blocked.verdict().objections().get(0).call().orElseThrow(), example.id());
    assertInstanceOf(Observation.Observed.class, example.proposed());

    // A counterexample to treating one rejection as proof that a predicate is adequate.
    var weak =
        new Permission(TOTALS, pin(BillingRules.class, "returns"), new Scope(List.of("outcome")));
    var missed =
        wrong
            .check(calls, new Contracts(List.of(balance), List.of(balance), Optional.of(weak)))
            .report();
    assertEquals(ACCEPT, missed.verdict().decision());
    assertEquals(blocked.totals(), missed.totals());
    var test =
        missed.facts().tests().stream()
            .filter(t -> t.role() == Policy.Role.PERMISSION)
            .findFirst()
            .orElseThrow();
    assertEquals(0, test.rejected());
    assertTrue(test.rejectedMutations() > 0);

    var noop = new Gate(List.of(OLD), List.of(OLD), List.of(CHECKS), TIMEOUT);
    var post = new Contract(TOTALS, pin(BillingRules.class, "bill"));
    var unfixed =
        noop.check(calls, new Contracts(List.of(balance), List.of(balance, post), Optional.empty()))
            .report();
    assertEquals(0, unfixed.totals().changed());
    stopped(unfixed, "BROKEN");

    var empty =
        new Permission(
            TOTALS, pin(BillingRules.class, "always"), new Scope(List.of("outcome/return")));
    var vacuous =
        wrong.check(calls, new Contracts(List.of(), List.of(), Optional.of(empty))).report();
    stopped(vacuous, "TOOTHLESS");
    assertEquals(1, vacuous.verdict().objections().size());

    var incompatible =
        overlay(
            TOTALS,
            "@Override\n  public Totals totals(Order order) {",
            "int rounding; @Override public Totals totals(Order order) { if (rounding != 0) throw new IllegalStateException();");
    var impossible = incompatible.check(calls, contracts).report();
    assertTrue(impossible.totals().unknown() > 0);
    assertTrue(
        impossible.facts().rows().stream()
            .allMatch(row -> row.reason().contains("VatTotalsCalculator.rounding")));
    assertTrue(impossible.structure().stream().anyMatch(s -> s.contains("rounding")));
    assertTrue(
        impossible.verdict().objections().stream()
            .anyMatch(o -> o.reason().equals("INCOMPARABLE")));
  }

  @Test
  void shopChecksChangedHelpersAndSearchesForAWeakerContract() throws Exception {
    Path trace = record(Scenario.SHOP, BAND, 16);
    var recording = Recording.read(trace, BAND::equals);
    Calls calls = () -> recording;
    assertFalse(recording.calls().isEmpty());
    String original = "return quantity >= 10 ? 1 : 0;";
    var refactor =
        overlay(
            BAND,
            original,
            "return small(quantity); } private static int small(int n) { return n<10 ? 0 : 1;");
    var rule = new Contract(BAND, pin(ShopRules.class, "band"));
    var range = new Contract(BAND, pin(ShopRules.class, "range"));
    var stronger = new Contracts(List.of(range), List.of(range, rule), Optional.empty());
    var accepted = refactor.check(calls, stronger).report();
    assertEquals(ACCEPT, accepted.verdict().decision(), () -> accepted.verdict().toString());
    assertEquals(
        List.of("band", "small"),
        accepted.facts().entered().stream().map(MethodRef::name).toList());

    var indirect = new Contract(BAND, pin(ShopRules.class, "delegates"));
    var meaning =
        refactor
            .check(calls, new Contracts(List.of(indirect), List.of(indirect), Optional.empty()))
            .report();
    stopped(meaning, "MAYBE_WEAKER");
    assertTrue(meaning.facts().ratchet().get(0).detail().contains("reachable"));
    var mistake = overlay(BAND, original, "return quantity >= 10 ? 2 : 1;");
    stopped(mistake.check(calls, stronger).report(), "BROKEN", "UNEXPLAINED");
    var dead = overlay(BAND, original, original + " } private static int obsolete(){return -1;");
    var missed = dead.check(calls, stronger).report();
    stopped(missed, "UNEXERCISED");
    assertTrue(missed.verdict().objections().get(0).detail().contains("obsolete"));

    var weaker =
        refactor
            .check(calls, new Contracts(List.of(rule), List.of(range), Optional.empty()))
            .report();
    stopped(weaker, "WEAKER");
    assertTrue(weaker.witnesses().get(0).mutated());
    assertEquals(weaker.example().orElseThrow().id(), weaker.witnesses().get(0).id());
    var renamed = new Contract(BAND, pin(ShopRules.class, "same"));
    stopped(
        refactor
            .check(calls, new Contracts(List.of(rule), List.of(renamed), Optional.empty()))
            .report(),
        "MAYBE_WEAKER");
  }

  private static CallRecord shopCall(int id, String name, Class<?> result, Object... roots)
      throws Exception {
    var types = Arrays.stream(roots).map(Object::getClass).toArray(Class<?>[]::new);
    types[3] = int.class;
    var method = types[0].getMethod(name, types[1], types[2], types[3]);
    var ref =
        new MethodRef(
            types[0].getName(),
            name,
            java.lang.invoke.MethodType.methodType(result, method.getParameterTypes())
                .descriptorString());
    var before = ReflectiveCapture.snapshot(types, roots);
    var answer = method.invoke(roots[0], roots[1], roots[2], roots[3]);
    return new CallRecord(
        id,
        OptionalLong.empty(),
        ref,
        1,
        "shop",
        0,
        0,
        new CallSite("Shop", "run", "Shop.java", 1),
        new Ambient("en", "UTC", Map.of()),
        before,
        List.of(),
        new Outcome.Returned(
            ReflectiveCapture.snapshot(new Class<?>[] {result}, new Object[] {answer})),
        ReflectiveCapture.snapshot(types, roots),
        List.of());
  }

  @Test
  void bothThePriceAndTheCachedQuoteNeedPermission() throws Exception {
    var engine = new RuleBasedPriceEngine(List.of(new VolumeDiscount()));
    var customer = new Customer("A", Tier.STANDARD, 0);
    var product = new Product("B", 1234);
    var service = new CachingQuoteService(Map.of("A", customer), Map.of("B", product), engine);
    var unit = shopCall(1, "unitCents", long.class, engine, customer, product, 12);
    var quote = shopCall(2, "quote", Quote.class, service, "A", "B", 12);
    Calls calls = () -> new Recording(List.of(unit, quote), Set.of(), 0, List.of());
    var price =
        new Permission(
            unit.method(), pin(ShopRules.class, "unit"), new Scope(List.of("outcome/return")));
    var cached =
        new Permission(
            quote.method(),
            pin(ShopRules.class, "quote"),
            new Scope(
                List.of(
                    "outcome/return.unitCents",
                    "outcome/return.totalCents",
                    "after/receiver.unitPrices")));
    var patch = overlay(unit.method(), "return unit;", "return unit+1;");
    var rules = new Contracts(List.of(), List.of(), List.of(price, cached));
    var both = patch.check(calls, rules).report();
    assertEquals(ACCEPT, both.verdict().decision(), () -> both.verdict().toString());
    assertEquals(2, both.totals().changed());
    assertEquals(
        2, both.facts().tests().stream().filter(test -> test.rejectedMutations() > 0).count());
    assertTrue(both.permissionUse().stream().noneMatch(Gate.PermissionUse::coveredByContract));
    var one = patch.check(calls, new Contracts(List.of(), List.of(), List.of(price))).report();
    stopped(one, "UNEXPLAINED");
    assertEquals(quote.method(), one.example().orElseThrow().method());
    assertNotEquals(one.binding().permission(), both.binding().permission());
    assertThrows(
        IllegalArgumentException.class,
        () -> new Contracts(List.of(), List.of(), List.of(price, price)));
  }
}
