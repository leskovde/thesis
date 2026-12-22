package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.*;

/**
 * End-to-end throughput including IPC, a fresh application loader and both canonical comparisons.
 */
public final class Throughput {
  private Throughput() {}

  public static void main(String[] args) throws Exception {
    Path cp = Path.of(Example.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    CallRecord invoice =
        Recordings.record(
            "invoice",
            new ArrayList<>(List.of(new BigDecimal("1.39"), BigDecimal.TEN)),
            LocalDate.of(2024, 2, 28),
            new LinkedHashSet<>(List.of("a", "b")));
    try (Replayer worker = new Replayer(List.of(cp), Set.of(), Duration.ofSeconds(5))) {
      run(worker, invoice, 100);
      long start = System.nanoTime();
      run(worker, invoice, 1000);
      long elapsed = System.nanoTime() - start;
      System.out.printf(
          Locale.ROOT,
          "JDK %s, 1000 invoice replays in %.3f s, %.1f replays/s%n",
          Runtime.version(),
          elapsed / 1e9,
          1e12 / elapsed);
    }
  }

  private static void run(Replayer worker, CallRecord call, int count) {
    for (int i = 0; i < count; i++) {
      Verdict verdict = worker.replay(call);
      if (!(verdict instanceof Verdict.Reproduced)) throw new AssertionError(verdict);
    }
  }
}
