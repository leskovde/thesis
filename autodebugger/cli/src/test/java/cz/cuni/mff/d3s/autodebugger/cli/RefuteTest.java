package cz.cuni.mff.d3s.autodebugger.cli;

import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The installed program, as a person or an agent would use it. */
@Timeout(120)
class RefuteTest {
  /** The trusted judgement: checkout has to return. */
  static boolean returns(Object[] before, Object result, Throwable thrown, Object[] after) {
    return thrown == null;
  }

  private static Path condition(Path directory, String body) throws Exception {
    Path file = Files.createTempFile(directory, "Condition", ".java");
    return Files.writeString(
        file,
        """
        import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram.Order;
        class Guess {
          static boolean wrong(Order order, int[] picked, int[] reserved) { return %s; }
        }
        """
            .formatted(body));
  }

  private static String[] with(List<String> judgement, String... args) {
    List<String> all = new ArrayList<>(List.of(args));
    all.addAll(judgement);
    return all.toArray(String[]::new);
  }

  @Test
  void refuteCheckAndRefuse(@TempDir Path directory) throws Exception {
    Path trace = directory.resolve("checkout.adbg");
    CheckoutTrace.write(trace, 60);
    Path later = directory.resolve("later.adbg");
    CheckoutTrace.write(later, 90);
    String file = trace.toString();
    Path tests =
        Path.of(RefuteTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    List<String> judgement =
        List.of(
            "--classpath",
            CheckoutTrace.program().toString(),
            "--property",
            RefuteTest.class.getName()
                + "#returns([Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Throwable;"
                + "[Ljava/lang/Object;)Z",
            "--property-classpath",
            tests.toString());

    String always = condition(directory, "true").toString();
    Path evidence = directory.resolve("always.adce");
    String refuted =
        InstalledTest.expect(
            0,
            with(
                judgement,
                "refute",
                file,
                "first",
                "--condition",
                always,
                "--held-out",
                later.toString(),
                "--output",
                evidence.toString(),
                "--json"));
    assertTrue(refuted.contains("\"status\":\"REFUTED\""), refuted);
    assertTrue(refuted.contains("\"kind\":\"TOO_WIDE\""), refuted);
    assertTrue(refuted.contains("\"confirmed\":true"), refuted);
    assertTrue(refuted.contains("\"alreadySeen\":60"), refuted);
    assertTrue(EvidenceReader.read(evidence).claims().size() == 1);
    String adce = evidence.toString();
    String confirmed =
        InstalledTest.expect(0, with(judgement, "check", adce, "--condition", always));
    assertTrue(confirmed.contains("WITHOUT PROOF"), confirmed);
    InstalledTest.expect(4, with(judgement, "check", adce));
    InstalledTest.expect(4, "check", adce);

    String empty = condition(directory, "picked.length == 0").toString();
    String survived =
        InstalledTest.expect(
            4, with(judgement, "refute", file, "first", "--condition", empty, "--replays", "40"));
    assertTrue(survived.contains("SURVIVED"), survived);
    assertTrue(survived.contains("may be impossible"), survived);
    InstalledTest.expect(4, with(judgement, "check", adce, "--condition", empty));

    String clock = condition(directory, "System.nanoTime() > 0").toString();
    InstalledTest.expect(2, with(judgement, "refute", file, "first", "--condition", clock));
    InstalledTest.expect(2, "refute", file, "first", "--condition", empty);
    InstalledTest.expect(2, with(judgement, "refute", file, "nothing", "--condition", empty));
  }
}
