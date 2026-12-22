package cz.cuni.mff.d3s.autodebugger.fixcheck;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.agent.*;
import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.experiment.EvidenceWriter;
import cz.cuni.mff.d3s.autodebugger.scenarios.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.math.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.example.billing.Totals;
import org.example.support.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BillingTest {
  private static final Launch OLD = Launch.of(Scenario.BILLING, Variant.BUGGY).seeded(1);
  private static final MethodRef TOTALS =
      new MethodRef(
          "org.example.billing.VatTotalsCalculator",
          "totals",
          "(Lorg/example/billing/Order;)Lorg/example/billing/Totals;");
  private static final Pattern LINE =
      Pattern.compile("quantity=([0-9]+),sku=\"[^\"]+\",unitHellers=([0-9]+),vatPercent=([0-9]+)");

  @Test
  void checkLiveInvoices(@TempDir Path dir) throws Exception {
    boolean full = Boolean.getBoolean("fixcheckStudy");
    Path output = dir;
    if (full) {
      Path reports = Files.createDirectories(Path.of("build/reports/fixcheck"));
      output = Files.createTempDirectory(reports, "seed1-");
      System.out.println("Billing evidence  " + output.toAbsolutePath());
    }
    Path trace = output.resolve("seed1.adbg");
    Map<String, String> journal = new HashMap<>();
    try (var app = OLD.start()) {
      app.run(64);
      int warmup = app.groundTruth().size();
      var config =
          new RecorderConfig(
              trace,
              List.of(MethodPattern.exactly(TOTALS)),
              new Budgets(20_000, 1_000_000, 100_000));
      try (var session = Recorder.attach(app.pid(), config)) {
        assertTrue(session.started().failed().isEmpty());
        app.run(full ? 2400 : 160);
        assertTrue(session.detach().notRestored().isEmpty());
      }
      app.groundTruth().stream()
          .skip(warmup)
          .filter(c -> c.method().equals(TOTALS))
          .forEach(c -> assertNull(journal.put(c.arguments(), c.outcome())));
    }
    List<Path> old = new ArrayList<>(OLD.classPath());
    old.add(
        Path.of(
            BillingCondition.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
    var condition = Condition.pin(old, BillingCondition.class.getName() + "#affected");
    for (String variant : List.of("fixed", "refactor", "wrong")) {
      List<Path> next = new ArrayList<>();
      if (variant.equals("fixed"))
        next.addAll(Launch.of(Scenario.BILLING, Variant.FIXED).classPath());
      else {
        next.add(Path.of(System.getProperty(variant)));
        next.addAll(OLD.classPath());
      }
      long start = System.nanoTime();
      var result =
          new FixCheck(old, next, Duration.ofSeconds(30), Optional.of(condition))
              .check(trace, TOTALS::equals);
      long compared = System.nanoTime();
      Path file = output.resolve(variant + ".adce");
      EvidenceWriter.write(file, result.evidence());
      long written = System.nanoTime();
      var proof = EvidenceReader.read(file);
      var checked = Checker.check(proof);
      long verified = System.nanoTime();
      var report = result.report();
      System.out.printf(
          Locale.ROOT,
          "%s %s %s compare %.3fs per 1000, including write %.3fs per 1000, read/check %.3fs%n",
          variant,
          report.totals(),
          report.explanation(),
          (compared - start) / 1e6 / report.calls().size(),
          (written - start) / 1e6 / report.calls().size(),
          (verified - written) / 1e9);
      assertEquals(journal.size(), report.calls().size() + report.totals().dropped());
      assertFalse(report.calls().isEmpty());
      assertEquals(
          0,
          report.totals().unknown() + report.totals().unfaithful(),
          () ->
              report.calls().stream()
                  .filter(c -> !c.reason().isEmpty())
                  .limit(2)
                  .toList()
                  .toString());
      assertTrue(checked.allAccepted(), checked::toString);
      verify(variant, journal, report, proof, full);
      if (full) {
        List<String> rows =
            new ArrayList<>(List.of("call\tstatus\tcondition\tunexplained\tpath\tbefore\tafter"));
        for (var row : report.calls()) {
          String change =
              row.difference()
                  .map(d -> d.path() + "\t" + d.before() + "\t" + d.after())
                  .orElse("\t\t");
          rows.add(
              row.id()
                  + "\t"
                  + row.status()
                  + "\t"
                  + row.condition()
                  + "\t"
                  + row.unexplained()
                  + "\t"
                  + change);
        }
        Files.write(output.resolve(variant + ".tsv"), rows);
      }
    }
  }

  private static void verify(
      String variant,
      Map<String, String> journal,
      FixReport report,
      Evidence evidence,
      boolean full) {
    Set<String> seen = new HashSet<>();
    List<Long> differences = new ArrayList<>();
    int complaints = 0, repaired = 0, broken = 0;
    int changedHolds = 0, changedOutside = 0, sameHolds = 0, sameOutside = 0;
    for (int i = 0; i < report.calls().size(); i++) {
      var row = report.calls().get(i);
      var call = evidence.calls().get(i);
      var record = RecordingText.of(call, 0);
      String order = record.arguments();
      assertTrue(seen.add(order));
      assertEquals(journal.get(order), record.outcome());
      Totals old = bill(order, "refactor");
      Totals correct = bill(order, "fixed");
      Totals proposed = bill(order, variant);
      assertEquals("returned " + Text.of(old), record.outcome());
      boolean changed = !old.equals(proposed);
      boolean affected = !old.equals(correct);
      if (changed) {
        differences.add(call.id());
        if (affected) changedHolds++;
        else changedOutside++;
      } else if (affected) sameHolds++;
      else sameOutside++;
      var trial = evidence.trials().get(2 * i + 1);
      assertEquals(call.id(), trial.call());
      var shown = assertInstanceOf(Trial.Observed.class, trial.result());
      var output = assertInstanceOf(Outcome.Returned.class, shown.outcome()).result();
      var amounts = assertInstanceOf(HeapNode.Instance.class, output.nodes().get(0));
      assertEquals(
          List.of(
              proposed.netHellers(),
              proposed.vatHellers(),
              proposed.roundingHellers(),
              proposed.payableHellers()),
          amounts.fields().stream().map(f -> ((Value.Primitive) f.value()).bits()).toList());
      assertEquals(call.id(), row.id());
      assertEquals(
          changed ? FixReport.Status.CHANGED : FixReport.Status.UNCHANGED, row.status(), order);
      assertEquals(
          affected ? FixReport.Answer.HOLDS : FixReport.Answer.DOES_NOT_HOLD,
          row.condition(),
          row.conditionFailure());
      assertEquals(changed && !affected, row.unexplained());
      if (changed) {
        var change = row.difference().orElseThrow();
        boolean net = old.netHellers() != proposed.netHellers();
        assertEquals("outcome/return." + (net ? "netHellers" : "vatHellers"), change.path());
        assertEquals(Long.toString(net ? old.netHellers() : old.vatHellers()), change.before());
        assertEquals(
            Long.toString(net ? proposed.netHellers() : proposed.vatHellers()), change.after());
      }
      if (old.payableHellers() != correct.payableHellers()) {
        complaints++;
        if (proposed.payableHellers() == correct.payableHellers()) repaired++;
      } else if (proposed.payableHellers() != correct.payableHellers()) broken++;
    }
    System.out.printf(
        "%s complaints=%d repaired=%d newlyWrong=%d%n", variant, complaints, repaired, broken);
    var explanation = report.explanation().orElseThrow();
    assertEquals(
        new FixReport.Explanation(
            explanation.predicate(), changedHolds, changedOutside, sameHolds, sameOutside, 0),
        explanation);
    assertEquals(
        new FixReport.Totals(
            sameHolds + sameOutside,
            changedHolds + changedOutside,
            0,
            0,
            journal.size() - seen.size(),
            changedOutside),
        report.totals());
    var claim = assertInstanceOf(Claim.ChangesExactly.class, evidence.claims().get(0));
    assertEquals(differences, claim.changed());
    assertEquals(report.calls().size(), claim.calls().size());
    if (variant.equals("wrong") && full) {
      assertTrue(repaired * 2 > complaints);
      assertTrue(broken > 0);
      assertTrue(report.totals().unexplained() > 0);
    }
  }

  // Parse the caller's journal spelling, then do decimal arithmetic independently of both workers.
  private static Totals bill(String order, String variant) {
    boolean cash = order.contains("Payment.CASH");
    var lines = LINE.matcher(order);
    Map<Integer, BigDecimal> groups = new HashMap<>();
    while (lines.find()) {
      BigDecimal value = new BigDecimal(lines.group(1)).multiply(new BigDecimal(lines.group(2)));
      if (cash && variant.equals("refactor")) value = value.setScale(-2, RoundingMode.HALF_UP);
      groups.merge(Integer.valueOf(lines.group(3)), value, BigDecimal::add);
    }
    assertFalse(groups.isEmpty(), order);
    long net = 0, tax = 0;
    for (var entry : groups.entrySet()) {
      net += entry.getValue().longValueExact();
      tax +=
          entry
              .getValue()
              .multiply(BigDecimal.valueOf(entry.getKey(), 2))
              .setScale(0, variant.equals("wrong") ? RoundingMode.HALF_EVEN : RoundingMode.HALF_UP)
              .longValueExact();
    }
    long gross = net + tax;
    long due =
        cash
            ? BigDecimal.valueOf(gross).setScale(-2, RoundingMode.HALF_UP).longValueExact()
            : gross;
    return new Totals(net, tax, due - gross, due);
  }
}
