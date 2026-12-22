package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Strength;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.CRC32C;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvidenceTest {
  public static void main(String[] args) throws Exception {
    Path directory = Files.createTempDirectory(Files.createDirectories(Path.of(args[0])), "run-");
    Path path = directory.resolve("tax.adce");
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      EvidenceWriter.write(path, Searches.search(CheckoutCases.TAX, worker).evidence());
      System.out.println(path);
      System.out.println(Checker.check(EvidenceReader.read(path), rerun(worker)));
    }
  }

  static IsolatedRerun rerun(Replayer worker) {
    return new IsolatedRerun(Map.of(Searches.VERSION, worker));
  }

  static List<Report.Status> statuses(Report report) {
    return report.rulings().stream().map(Report.Ruling::status).toList();
  }

  @Test
  void theCheckerAcceptsWhatTheSearchFound(@TempDir Path dir) throws Exception {
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      for (CheckoutCases.Case scenario : CheckoutCases.CASES) {
        PortableSearch search = Searches.search(scenario, worker);
        ContrastSearch.Result local =
            IsolatedCheckoutTest.data(scenario).search(CheckoutCases.adapter(scenario));
        assertEquals(local.status(), search.result().status());
        assertEquals(local.strength(), search.result().strength());

        Path file = dir.resolve(scenario.name() + ".adce");
        EvidenceWriter.write(file, search.evidence());
        Evidence loaded = EvidenceReader.read(file);
        assertEquals(search.evidence(), loaded);

        Report testimony = Checker.check(loaded);
        Report rerun = Checker.check(loaded, rerun(worker));
        System.out.println(scenario.name() + " (" + Files.size(file) + " bytes): " + rerun);
        assertFalse(testimony.rerun());
        assertTrue(testimony.toString().startsWith("NOTHING WAS RUN AGAIN"));
        assertTrue(rerun.rerun());
        List<Report.Status> all =
            loaded.claims().stream().map(c -> Report.Status.ACCEPTED).toList();
        assertEquals(all, statuses(testimony), testimony::toString);
        assertEquals(all, statuses(rerun), rerun::toString);
        assertEquals(
            local.status() == Status.ONE_MINIMAL,
            loaded.claims().stream().anyMatch(Claim.FlipsMinimally.class::isInstance));
        assertEquals(
            local.strength() == Strength.REVERSED,
            loaded.claims().stream().anyMatch(Claim.Reverses.class::isInstance));
      }
    }
  }

  @Test
  void aFailedBaselineSupportsNoClaim(@TempDir Path dir) throws Exception {
    CallRecord source = IsolatedCheckoutTest.data(CheckoutCases.TAX).source();
    PortableSearch search;
    try (Replayer worker =
        new Replayer(List.of(), Set.of(source.method()), Duration.ofSeconds(15))) {
      search =
          Searches.search(
              CheckoutCases.TAX, worker, CrossingPolicy.MATCH_RECORDED, 0, Searches.LIMITS);
    }
    assertEquals(Status.BASELINE_FAILED, search.result().status());
    assertEquals(List.of(), search.evidence().claims());
    assertInstanceOf(Trial.NotComparable.class, search.evidence().trials().get(0).result());
    Path file = dir.resolve("failed.adce");
    EvidenceWriter.write(file, search.evidence());
    assertEquals(search.evidence(), EvidenceReader.read(file));
    assertThrows(IOException.class, () -> EvidenceWriter.write(file, search.evidence()));
  }

  @Test
  void relaxedCrossingsNeverGetTheProvenStatus(@TempDir Path dir) throws Exception {
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      for (int donors : List.of(0, 1, 500)) {
        Limits limits = donors == 500 ? Searches.LIMITS : new Limits(8, 0, 0, 71);
        Evidence evidence =
            Searches.search(
                    CheckoutCases.TAX, worker, CrossingPolicy.MATCH_RECORDED, donors, limits)
                .evidence();
        Path file = dir.resolve(donors + ".adce");
        EvidenceWriter.write(file, evidence);
        assertEquals(evidence, EvidenceReader.read(file));
        Report report = Checker.check(evidence, rerun(worker));
        for (Report.Ruling ruling : report.rulings())
          assertEquals(
              ruling.claim() instanceof Claim.Reproduces
                  ? Report.Status.ACCEPTED
                  : Report.Status.RELAXED_ONLY,
              ruling.status(),
              report::toString);
        assertTrue(donors == 0 || report.toString().contains("WITHOUT PROOF"), report::toString);
      }
    }
  }

  @Test
  void damagedFilesAreRefusedWithoutHarm(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("tax.adce");
    try (Replayer worker = IsolatedCheckoutTest.worker()) {
      EvidenceWriter.write(file, Searches.search(CheckoutCases.TAX, worker).evidence());
    }
    byte[] valid = Files.readAllBytes(file);
    byte[] damaged = valid.clone();
    damaged[valid.length - 1] ^= 1;
    byte[] old = valid.clone();
    old[7] = 1;
    for (byte[] bytes :
        List.of(
            damaged,
            checksummed(old),
            Arrays.copyOf(valid, valid.length + 1),
            Arrays.copyOf(valid, valid.length - 1),
            Arrays.copyOf(valid, 80))) {
      Files.write(file, bytes);
      assertThrows(IOException.class, () -> EvidenceReader.read(file));
    }

    // With a right checksum any byte may be wrong. The checker must answer, not crash.
    Random random = new Random(71);
    int read = 0;
    int refused = 0;
    for (int i = 0; i < 3_000; i++) {
      byte[] bytes = valid.clone();
      bytes[random.nextInt(bytes.length - 4)] = (byte) random.nextInt(4);
      Files.write(file, checksummed(bytes));
      try {
        assertNotNull(Checker.check(EvidenceReader.read(file)).toString());
        read++;
      } catch (IOException expected) {
        refused++;
      }
    }
    System.out.println("one wrong byte: " + refused + " refused, " + read + " read and checked");
    assertTrue(read > 300 && refused > 300);
  }

  private static byte[] checksummed(byte[] bytes) {
    CRC32C crc = new CRC32C();
    crc.update(bytes, 0, bytes.length - 4);
    ByteBuffer.wrap(bytes).putInt(bytes.length - 4, (int) crc.getValue());
    return bytes;
  }
}
