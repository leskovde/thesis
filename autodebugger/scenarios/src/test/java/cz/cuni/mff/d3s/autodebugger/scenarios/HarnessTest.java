package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

class HarnessTest {
  @Test
  void aContinuousWorkloadCanBePausedAndIsStoppedByClose() {
    ProcessHandle process;
    try (RunningTarget target = Launch.of(Scenario.SHOP, Variant.BUGGY).start()) {
      process = target.process();
      assertEquals(target.pid(), process.pid());
      target.startWorkload();
      long first = target.pause();
      assertEquals(first, target.pause(), "nothing runs while paused");
      assertFalse(target.groundTruth().isEmpty());
      target.startWorkload();
    }
    assertFalse(process.isAlive());
  }

  @Test
  void aTargetEndsByItselfWhenItsControllerGoesAway()
      throws InterruptedException, ExecutionException, TimeoutException {
    try (RunningTarget target = Launch.of(Scenario.WAREHOUSE, Variant.BUGGY).start()) {
      target.startWorkload();
      target.abandon();
      target.process().onExit().get(30, TimeUnit.SECONDS);
    }
  }

  @Test
  void aStoppedTargetExitsNormallySoThatShutdownHooksRun() throws InterruptedException {
    try (RunningTarget target = Launch.of(Scenario.LIBRARY, Variant.BUGGY).start()) {
      target.startWorkload();
      assertTrue(target.stopCleanly(), target::log);
    }
  }

  @Test
  void theSeedChangesTheWorkload() {
    assertTrue(!run(1).equals(run(2)));
  }

  private static String run(long seed) {
    try (RunningTarget target = Launch.of(Scenario.BILLING, Variant.BUGGY).seeded(seed).start()) {
      target.run(8);
      return target.groundTruth().stream()
          .map(GroundTruthCall::withoutScheduling)
          .sorted()
          .toList()
          .toString();
    }
  }
}
