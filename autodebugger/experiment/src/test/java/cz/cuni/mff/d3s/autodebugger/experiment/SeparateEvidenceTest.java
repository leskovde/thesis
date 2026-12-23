package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class SeparateEvidenceTest {
  public static class Program {
    public static boolean allowed(boolean enabled, boolean admin, boolean owner) {
      return enabled && (admin || owner);
    }
  }

  private static Value bit(boolean value) {
    return new Value.Primitive(PrimitiveType.BOOLEAN, value ? 1 : 0);
  }

  private static CallRecord record(long id, boolean value) {
    var context = IsolatedCheckoutTest.data(CheckoutCases.TAX).source();
    var before =
        new Snapshot(List.of(), List.of(new Value.Null(), bit(value), bit(value), bit(value)));
    return new CallRecord(
        id,
        OptionalLong.empty(),
        new MethodRef(Program.class.getName(), "allowed", "(ZZZ)Z"),
        1,
        "main",
        0,
        1,
        context.caller(),
        context.ambient(),
        before,
        List.of(),
        new Outcome.Returned(new Snapshot(List.of(), List.of(bit(value)))),
        before,
        List.of());
  }

  @Test
  void removingOneWitnessInvalidatesJustItsOwnClaim() throws Exception {
    var cp =
        List.of(Path.of(Program.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
    var source = record(1, false);
    var donor = record(2, true);
    try (var primary = new Replayer(cp, Duration.ofSeconds(15));
        var fresh = new Replayer(cp, Duration.ofSeconds(15))) {
      var search =
          PortableSearch.run(
              "one",
              source,
              List.of(donor),
              new Rule.Same(donor.outcome()),
              new IsolatedReplay(primary, CrossingPolicy.STRICT),
              new ContrastSearch.Limits(30, 1, 10, 71, ContrastSearch.Mode.SEPARATE));
      var evidence = search.evidence();
      assertEquals(
          2, evidence.claims().stream().filter(Claim.FlipsMinimally.class::isInstance).count());
      var runtime = new IsolatedRerun(Map.of("one", fresh));
      assertTrue(Checker.check(evidence, runtime).allAccepted());
      var trials = new ArrayList<>(evidence.trials());
      trials.remove(search.result().trials().indexOf(search.result().contrasts().get(0).hit()));
      var incomplete =
          new Evidence(
              evidence.versions(),
              evidence.order(),
              evidence.calls(),
              evidence.rule(),
              trials,
              evidence.claims(),
              evidence.notes());
      assertEquals(
          List.of(Report.Status.ACCEPTED, Report.Status.REJECTED, Report.Status.ACCEPTED),
          Checker.check(incomplete, runtime).rulings().stream()
              .map(Report.Ruling::status)
              .toList());
    }
  }
}
