package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReferenceTest {
  @Test
  void bothVersionsMustRunAndStateAfterMatters(@TempDir Path dir) throws Exception {
    CallRecord call = IsolatedCheckoutTest.data(CheckoutCases.TAX).source();
    Rule.Agrees rule = new Rule.Agrees("last");
    Trial.Observed actual = new Trial.Observed(call.outcome(), call.after());
    Trial trial =
        new Trial(0, call.id(), call.before(), Trial.Policy.STRICT, actual, Verdict.HIT, "");
    Evidence evidence =
        new Evidence(
            List.of("current"),
            Optional.empty(),
            List.of(call),
            rule,
            List.of(trial),
            List.of(new Claim.Reproduces(0, call.id())),
            "");
    Path file = dir.resolve("version.adce");
    EvidenceWriter.write(file, evidence);
    Evidence loaded = EvidenceReader.read(file);
    assertEquals(evidence, loaded);
    assertFalse(Checker.check(loaded).allAccepted());
    try (Replayer current = IsolatedCheckoutTest.worker();
        Replayer last = IsolatedCheckoutTest.worker()) {
      assertFalse(
          Checker.check(loaded, new IsolatedRerun(Map.of("current", current))).allAccepted());
      assertFalse(Checker.check(loaded, new IsolatedRerun(Map.of("last", last))).allAccepted());
      var runtime = new IsolatedRerun(Map.of("current", current, "last", last));
      assertTrue(Checker.check(loaded, runtime).allAccepted());
      assertEquals(
          Verdict.MISS,
          rule.evaluate(
              runtime,
              call,
              call.before(),
              new Trial.Observed(call.outcome(), new Snapshot(List.of(), List.of()))));
    }
  }
}
