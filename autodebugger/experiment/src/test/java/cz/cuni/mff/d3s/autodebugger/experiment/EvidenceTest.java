package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Strength;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvidenceTest {
  private static final Limits LIMITS = new Limits(100, 1, 100, 71);

  public static void main(String[] args) throws Exception {
    Path directory = Files.createTempDirectory(Files.createDirectories(Path.of(args[0])), "run-");
    Path path = directory.resolve("tax.adce");
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      IsolatedCheckoutTest.Data data = IsolatedCheckoutTest.data(CheckoutCases.TAX);
      Evidence evidence =
          Evidence.search(
              data.source(),
              data.donors(),
              tax(),
              new IsolatedReplay(worker, CrossingPolicy.STRICT),
              LIMITS);
      assertEquals(Strength.REVERSED, evidence.strength());
      EvidenceFile.write(path, evidence);
      assertEquals(evidence, EvidenceFile.read(path));
      System.out.println(path);
    }
  }

  private static Rule tax() {
    String order = CheckoutProgram.Order.class.getName();
    return new Rule.IntResult(
        new IntExpression.IfZero(
            new IntExpression.Field(1, order, "customer"),
            new IntExpression.Literal(0),
            new IntExpression.Divide(
                new IntExpression.Add(
                    new IntExpression.Field(1, order, "cents"), new IntExpression.Literal(5)),
                new IntExpression.Literal(10))));
  }

  private static Rule rule(CheckoutCases.Case scenario, IsolatedCheckoutTest.Data data) {
    if (scenario.equals(CheckoutCases.TAX)) return tax();
    if (scenario.equals(CheckoutCases.EMPTY)) return new Rule.Returns();
    return new Rule.Same(data.donors().get(0).outcome());
  }

  @Test
  void portableClaimsForEveryCheckoutCase(@TempDir Path dir) throws Exception {
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      IsolatedReplay replay = new IsolatedReplay(worker, CrossingPolicy.STRICT);
      for (CheckoutCases.Case scenario : CheckoutCases.CASES) {
        IsolatedCheckoutTest.Data data = IsolatedCheckoutTest.data(scenario);
        Evidence evidence =
            Evidence.search(data.source(), data.donors(), rule(scenario, data), replay, LIMITS);
        ContrastSearch.Result local = data.search(CheckoutCases.adapter(scenario));
        assertEquals(local.status(), evidence.status());
        assertEquals(local.strength(), evidence.strength());
        assertEquals(local.trials().size(), evidence.trials().size());
        assertEquals(local.best().map(local.trials()::indexOf).orElse(-1), evidence.bestIndex());
        assertEquals(500, evidence.recording().size());
        if (scenario.equals(CheckoutCases.TAX)) {
          assertEquals(Strength.REVERSED, evidence.strength());
          assertEquals(
              Origin.INVERSE, evidence.trials().get(evidence.trials().size() - 1).origin());
          assertEquals(
              "arg[0].cents", evidence.trials().get(evidence.bestIndex()).edits().get(0).path());
        }
        Path file = dir.resolve(scenario.name() + ".adce");
        EvidenceFile.write(file, evidence);
        Evidence loaded = EvidenceFile.read(file);
        if (scenario.equals(CheckoutCases.TAX)) {
          // Frozen v1 tax transcript for cross-language readers. No timing data enters this file.
          byte[] bytes = Files.readAllBytes(file);
          assertEquals(0x3eebb5e2, ByteBuffer.wrap(bytes).getInt(bytes.length - 4));
        }
        assertEquals(evidence, loaded);
        Path copy = dir.resolve(scenario.name() + "-copy.adce");
        EvidenceFile.write(copy, loaded);
        assertEquals(-1L, Files.mismatch(file, copy));
      }
    }
  }

  @Test
  void failedBaselineSurvivesAndCorruptFilesAreRejected(@TempDir Path dir) throws Exception {
    CallRecord source = IsolatedCheckoutTest.data(CheckoutCases.TAX).source();
    Evidence evidence;
    try (Replayer worker =
        new Replayer(List.of(), Set.of(source.method()), java.time.Duration.ofSeconds(15))) {
      evidence =
          Evidence.search(
              source,
              List.of(),
              tax(),
              new IsolatedReplay(worker, CrossingPolicy.MATCH_RECORDED),
              LIMITS);
    }
    assertEquals(Status.BASELINE_FAILED, evidence.status());
    assertInstanceOf(Replay.NotComparable.class, evidence.trials().get(0).observation());
    Path file = dir.resolve("failed.adce");
    EvidenceFile.write(file, evidence);
    assertEquals(evidence, EvidenceFile.read(file));
    assertThrows(IOException.class, () -> EvidenceFile.write(file, evidence));
    byte[] valid = Files.readAllBytes(file);
    byte[] damaged = valid.clone();
    damaged[valid.length - 1] ^= 1;
    byte[] future = valid.clone();
    future[7] = 2;
    for (byte[] bytes :
        List.of(
            damaged,
            future,
            Arrays.copyOf(valid, valid.length + 1),
            Arrays.copyOf(valid, valid.length - 1),
            Arrays.copyOf(valid, 80))) {
      Files.write(file, bytes);
      assertThrows(IOException.class, () -> EvidenceFile.read(file));
    }
  }

  @Test
  void changedPolicyAndSyntheticTrialsSurvive(@TempDir Path dir) throws Exception {
    IsolatedCheckoutTest.Data data = IsolatedCheckoutTest.data(CheckoutCases.TAX);
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      IsolatedReplay replay = new IsolatedReplay(worker, CrossingPolicy.MATCH_RECORDED);
      for (int count : List.of(0, 1)) {
        Evidence evidence =
            Evidence.search(
                data.source(),
                data.donors().subList(0, count),
                tax(),
                replay,
                new Limits(8, 0, 0, 71));
        assertEquals(
            count == 0 ? Origin.INVENTED : Origin.OBSERVED_VALUE,
            evidence.trials().get(1).origin());
        assertEquals(Replay.Policy.MATCH_RECORDED, evidence.trials().get(1).observation().policy());
        Path file = dir.resolve("synthetic" + count + ".adce");
        EvidenceFile.write(file, evidence);
        assertEquals(evidence, EvidenceFile.read(file));
      }
    }
  }
}
