package cz.cuni.mff.d3s.autodebugger.proofs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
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
    Model.require();
    RandomSnapshots random = new RandomSnapshots(new Random(SEED));
    Notation notation = new Notation();
    List<Snapshot> snapshots = new ArrayList<>();
    for (int i = 0; i < SNAPSHOTS; i++) {
      snapshots.add(random.next());
    }

    List<String> lines = snapshots.stream().map(notation::write).toList();
    List<String> results = Model.run("snapshot", "canonicalise", lines, directory);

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
}
