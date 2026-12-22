package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.*;
import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.JavaProperty;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PropertyTest {
  private static JavaProperty method(String name) throws Exception {
    return JavaProperty.of(
        Arrays.stream(TaxProperty.class.getDeclaredMethods())
            .filter(m -> m.getName().equals(name))
            .findFirst()
            .orElseThrow());
  }

  private static Replayer properties() throws Exception {
    List<Path> paths = new ArrayList<>();
    for (Class<?> entry : List.of(CheckoutProgram.class, TaxProperty.class))
      paths.add(Path.of(entry.getProtectionDomain().getCodeSource().getLocation().toURI()));
    return new Replayer(paths, Duration.ofSeconds(15));
  }

  @Test
  void requirePinnedPropertyAndRejudgeEveryChangedInput(@TempDir Path dir) throws Exception {
    var data = IsolatedCheckoutTest.data(CheckoutCases.TAX);
    try (var primary = IsolatedCheckoutTest.worker();
        var property = properties()) {
      var binding = new IsolatedRerun.PropertyWorker(method("holds"), property);
      var workers = Map.of("tax", primary);
      var runtime = new IsolatedRerun(workers, Optional.of(binding));
      var search =
          PortableSearch.run(
              "tax",
              data.source(),
              data.donors().subList(0, 8),
              binding.rule(),
              new IsolatedReplay(primary, CrossingPolicy.STRICT),
              runtime,
              new ContrastSearch.Limits(30, 1, 100, 71));
      assertEquals(
          ContrastSearch.Status.ONE_MINIMAL,
          search.result().status(),
          () -> search.result().trials().toString());
      Path file = dir.resolve("tax.adce");
      EvidenceWriter.write(file, search.evidence());
      var loaded = EvidenceReader.read(file);
      assertEquals(search.evidence(), loaded);
      assertFalse(Checker.check(loaded).allAccepted());
      assertFalse(Checker.check(loaded, new IsolatedRerun(workers)).allAccepted());
      var wrong = new IsolatedRerun.PropertyWorker(method("throwsError"), property);
      assertFalse(
          Checker.check(loaded, new IsolatedRerun(workers, Optional.of(wrong))).allAccepted());
      var report = Checker.check(loaded, runtime);
      assertTrue(report.allAccepted(), report::toString);
      assertTrue(report.toString().contains(binding.trusted().sha256()));
      assertTrue(report.toString().contains("TaxProperty#holds"));
    }
  }

  @Test
  void voidOmitsTheTypedResultAndFullSignatureGetsBothGraphs() throws Exception {
    var data = IsolatedCheckoutTest.data(CheckoutCases.TAX);
    var call = data.source();
    var changed =
        new Trial.Observed(
            new Outcome.Returned(new Snapshot(List.of(), List.of())),
            data.donors().get(0).before());
    try (var worker = properties()) {
      for (String name : List.of("noResult", "changed")) {
        var binding = new IsolatedRerun.PropertyWorker(method(name), worker);
        var runtime = new IsolatedRerun(Map.of(), Optional.of(binding));
        assertEquals(
            Verdict.HIT, binding.rule().evaluate(runtime, call, call.before(), changed), name);
      }
    }
  }

  @Test
  void failuresAndCaughtCrossingsCannotSupplyAnAnswer() throws Exception {
    var call = IsolatedCheckoutTest.data(CheckoutCases.TAX).source();
    try (var worker = properties()) {
      var bad = new JavaProperty(method("holds").method(), "0".repeat(64));
      for (var pin : List.of(bad, method("throwsError"), method("caughtClock"))) {
        var binding = new IsolatedRerun.PropertyWorker(pin, worker);
        var runtime = new IsolatedRerun(Map.of(), Optional.of(binding));
        assertEquals(
            Verdict.NOT_COMPARABLE,
            binding
                .rule()
                .evaluate(
                    runtime, call, call.before(), new Trial.Observed(call.outcome(), call.after())),
            pin.toString());
      }
      var empty = IsolatedCheckoutTest.data(CheckoutCases.EMPTY).source();
      assertInstanceOf(Observation.NotComparable.class, worker.property(empty, method("holds")));
      var binding = new IsolatedRerun.PropertyWorker(method("thrown"), worker);
      var runtime = new IsolatedRerun(Map.of(), Optional.of(binding));
      assertEquals(
          Verdict.HIT,
          binding
              .rule()
              .evaluate(
                  runtime,
                  empty,
                  empty.before(),
                  new Trial.Observed(empty.outcome(), empty.after())));
    }
  }
}
