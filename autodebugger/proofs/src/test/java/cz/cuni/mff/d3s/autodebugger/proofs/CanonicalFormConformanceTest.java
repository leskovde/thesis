package cz.cuni.mff.d3s.autodebugger.proofs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares {@link CanonicalForm} with the model that the proofs are about, on the same snapshots.
 * This is testing, not proof: it ties the laws to the Java code only as far as the inputs reach.
 */
class CanonicalFormConformanceTest {
  private static final long SEED = 20_261_222;
  private static final int SNAPSHOTS = 6_000;

  @Test
  void javaAndTheProvenModelAgree(@TempDir Path directory)
      throws IOException, InterruptedException {
    String model = System.getProperty("model");
    assumeTrue(model != null, "Bend is not installed: Java was NOT compared with the model");
    RandomSnapshots random = new RandomSnapshots(new Random(SEED));
    Notation notation = new Notation();
    List<Snapshot> snapshots = new ArrayList<>();
    for (int i = 0; i < SNAPSHOTS; i++) {
      snapshots.add(random.next());
    }

    Path input = directory.resolve("snapshots.txt");
    Path output = directory.resolve("canonical.txt");
    Files.write(input, snapshots.stream().map(notation::write).toList());
    run(model, input, output, directory.resolve("log.txt"));
    List<String> results = Files.readAllLines(output);

    assertEquals(SNAPSHOTS, results.size());
    int changed = 0;
    for (int i = 0; i < SNAPSHOTS; i++) {
      Snapshot java = CanonicalForm.of(snapshots.get(i));
      Snapshot expected = notation.read(results.get(i));
      int number = i;
      assertEquals(expected, java, () -> "seed " + SEED + ", snapshot " + number);
      changed += java.equals(snapshots.get(i)) ? 0 : 1;
    }
    // Guards against a generator that only makes snapshots that are canonical already.
    assertTrue(changed > SNAPSHOTS / 2, () -> "too few snapshots needed any work");
  }

  private static void run(String model, Path input, Path output, Path log)
      throws IOException, InterruptedException {
    Process process =
        new ProcessBuilder(
                javaScript(),
                System.getProperty("runner"),
                model,
                input.toString(),
                output.toString())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
    if (!process.waitFor(2, TimeUnit.MINUTES)) {
      process.destroyForcibly();
      throw new AssertionError("the model did not finish");
    }
    assertEquals(0, process.exitValue(), Files.readString(log));
  }

  /** Bend is present, so a missing JavaScript runtime is an error, not a reason to skip. */
  private static String javaScript() {
    return Stream.of("node", "bun")
        .flatMap(
            name ->
                Stream.concat(
                        Stream.of(System.getenv("PATH").split(File.pathSeparator, -1)),
                        Stream.of(
                            "/opt/homebrew/bin", System.getProperty("user.home") + "/.bun/bin"))
                    .map(folder -> Path.of(folder, name)))
        .filter(Files::isExecutable)
        .findFirst()
        .orElseThrow(() -> new AssertionError("neither node nor bun is installed"))
        .toString();
  }
}
