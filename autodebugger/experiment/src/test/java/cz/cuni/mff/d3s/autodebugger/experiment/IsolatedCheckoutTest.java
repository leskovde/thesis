package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.Judgement;
import cz.cuni.mff.d3s.autodebugger.contrast.OutcomeClass;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.ReflectiveCapture;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IsolatedCheckoutTest {
  static Replayer worker() throws URISyntaxException {
    Path program =
        Path.of(CheckoutProgram.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    return new Replayer(List.of(program), Set.of(CheckoutCases.TIME), Duration.ofSeconds(15));
  }

  private static Outcome capture(Throwable error) {
    try {
      return ReflectiveCapture.threw(error);
    } catch (IllegalAccessException ex) {
      throw new AssertionError(ex);
    }
  }

  record Data(CallRecord source, List<CallRecord> donors, Judgement judgement) {
    ContrastSearch.Result search(Replay replay) {
      return ContrastSearch.find(
          source, donors, judgement, replay, new ContrastSearch.Limits(100, 1, 100, 71));
    }
  }

  static Data data(CheckoutCases.Case scenario) {
    Random random = new Random(71);
    CallRecord source = CheckoutCases.record(scenario, 0, random, IsolatedCheckoutTest::capture);
    List<CallRecord> donors = new ArrayList<>();
    for (int id = 1; id <= 500; id++)
      donors.add(CheckoutCases.record(scenario, id, random, IsolatedCheckoutTest::capture));
    Judgement target =
        scenario.equals(CheckoutCases.TAX)
            ? CheckoutCases.TAX_REFERENCE
            : OutcomeClass.exact().like(donors.get(0).outcome());
    return new Data(source, donors, target);
  }

  @Test
  void sameExperimentsAcrossProcessBoundary() throws URISyntaxException {
    try (Replayer worker = worker()) {
      Replay isolated = new IsolatedReplay(worker, CrossingPolicy.STRICT);
      for (CheckoutCases.Case scenario : CheckoutCases.CASES) {
        Data data = data(scenario);
        Replay local = CheckoutCases.adapter(scenario);
        ContrastSearch.Result expected = data.search(local);
        check(expected, data.search(isolated));
        long[] jvm = new long[3];
        long[] inProcess = new long[3];
        for (int i = 0; i < jvm.length; i++) {
          long start = System.nanoTime();
          ContrastSearch.Result actual = data.search(isolated);
          jvm[i] = System.nanoTime() - start;
          check(expected, actual);
          start = System.nanoTime();
          ContrastSearch.Result repeated = data.search(local);
          inProcess[i] = System.nanoTime() - start;
          assertEquals(expected, repeated);
        }
        Arrays.sort(jvm);
        Arrays.sort(inProcess);
        System.out.printf(
            "%s trials=%d result=%s strength=%s child_us=%d local_us=%d%n",
            scenario.name(),
            expected.trials().size(),
            expected.status(),
            expected.strength(),
            jvm[1] / 1000,
            inProcess[1] / 1000);
      }
    }
  }

  private static void check(ContrastSearch.Result expected, ContrastSearch.Result actual) {
    assertEquals(expected.status(), actual.status(), () -> actual.trials().toString());
    assertEquals(expected.strength(), actual.strength());
    assertEquals(
        expected.best().map(ContrastSearch.Trial::edits),
        actual.best().map(ContrastSearch.Trial::edits));
    assertEquals(expected.trials().size(), actual.trials().size());
    for (int i = 0; i < expected.trials().size(); i++) {
      ContrastSearch.Trial a = expected.trials().get(i);
      ContrastSearch.Trial b = actual.trials().get(i);
      assertEquals(a.origin(), b.origin());
      assertEquals(a.donorId(), b.donorId());
      assertEquals(a.edits(), b.edits());
      assertEquals(a.before(), b.before());
      assertEquals(a.verdict(), b.verdict());
      Replay.Observed observation = assertInstanceOf(Replay.Observed.class, b.replay());
      assertTrue(observation.after().isPresent());
      assertEquals(Replay.Policy.STRICT, observation.policy());
      assertTrue(
          OutcomeClass.exact()
              .same(((Replay.Observed) a.replay()).outcome(), observation.outcome()));
    }
  }

  @Test
  void policyAndReasonsSurviveTheAdapter() throws URISyntaxException {
    try (Replayer worker = worker()) {
      Data data = data(CheckoutCases.TAX);
      Replay replay = new IsolatedReplay(worker, CrossingPolicy.MATCH_RECORDED);
      ContrastSearch.Result result = data.search(replay);
      assertEquals(ContrastSearch.Strength.REVERSED, result.strength());
      for (ContrastSearch.Trial trial : result.trials()) {
        assertEquals(
            trial.edits().isEmpty() ? Replay.Policy.STRICT : Replay.Policy.MATCH_RECORDED,
            trial.replay().policy());
      }
      Replay.NotComparable failure =
          assertInstanceOf(
              Replay.NotComparable.class,
              replay.run(data.source(), new Snapshot(List.of(), List.of())));
      assertEquals(Replay.Policy.MATCH_RECORDED, failure.policy());
      assertFalse(failure.reason().isBlank());
    }
  }
}
