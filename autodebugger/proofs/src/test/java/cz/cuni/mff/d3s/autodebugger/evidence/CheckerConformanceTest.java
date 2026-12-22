package cz.cuni.mff.d3s.autodebugger.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.evidence.RandomEvidence.Example;
import cz.cuni.mff.d3s.autodebugger.evidence.Rules.Unsupported;
import cz.cuni.mff.d3s.autodebugger.proofs.Model;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares the Java rules with the proven checker on the same sound and spoiled evidence. This is
 * testing, not proof. In package {@code evidence} to reach the rules without the judgement.
 */
class CheckerConformanceTest {
  private static final long SEED = 20_261_222;
  private static final int EXAMPLES = 6_000;

  @Test
  void javaAndTheProvenCheckerAgree(@TempDir Path directory)
      throws IOException, InterruptedException {
    Model.require();
    RandomEvidence random = new RandomEvidence(new Random(SEED));
    List<Example> examples = new ArrayList<>();
    List<String> lines = new ArrayList<>();
    for (int i = 0; i < EXAMPLES; i++) {
      Example example = random.next();
      examples.add(example);
      lines.add(new ModelNotation(example.calls()).write(example.claim(), example.trials()));
    }
    List<String> answers = Model.run("evidence", "check", lines, directory);
    assertEquals(EXAMPLES, answers.size());

    Map<String, Integer> counts = new TreeMap<>();
    for (int i = 0; i < EXAMPLES; i++) {
      Example example = examples.get(i);
      String java = java(example);
      if (!java.equals(Rules.IMPOSSIBLE_SHAPE)) {
        int number = i;
        assertEquals(
            answers.get(i),
            String.valueOf(java.isEmpty()),
            () -> "seed " + SEED + ", example " + number + ", Java: " + java + ", " + example);
      }
      String kind = example.claim().getClass().getSimpleName();
      counts.merge(kind + (java.isEmpty() ? " accepted" : " rejected"), 1, Integer::sum);
      changes(example.claim()).forEach(edit -> counts.merge(edit, 1, Integer::sum));
      if (example.faults() == 0) counts.merge("without faults", 1, Integer::sum);
      if (java.equals(Rules.IMPOSSIBLE_SHAPE)) counts.merge("only Java has types", 1, Integer::sum);
      else if (!java.isEmpty())
        counts.merge("because " + java.replaceAll("\\d+", "N"), 1, Integer::sum);
    }
    System.out.println(counts);
    // Agreement means little unless both answers are common for every kind of claim. The model has
    // no
    // evidence about states with gaps, so there is nothing to compare a declaration of them with.
    List<Class<?>> kinds = new ArrayList<>(List.of(Claim.class.getPermittedSubclasses()));
    assertTrue(kinds.remove(Claim.WithGaps.class));
    // The model has no conditions yet, so the rule for refuting one has no proof.
    assertTrue(kinds.remove(Claim.Refutes.class));
    for (Class<?> kind : kinds)
      for (String answer : List.of(" accepted", " rejected"))
        assertTrue(
            counts.getOrDefault(kind.getSimpleName() + answer, 0) > EXAMPLES / 40,
            counts::toString);
    for (String edit : List.of("text", "insertion", "removal", "replacement", "static field"))
      assertTrue(counts.getOrDefault("edit: " + edit, 0) > EXAMPLES / 60, counts::toString);
  }

  private static List<String> changes(Claim claim) {
    Change change =
        claim instanceof Claim.Flips c
            ? c.change()
            : claim instanceof Claim.FlipsMinimally m ? m.change() : null;
    if (change == null) return List.of();
    List<Integer> statics = List.of(change.joint().roots().size());
    return change.edits().stream().map(edit -> "edit: " + kind(edit, statics)).toList();
  }

  private static String kind(Edit edit, List<Integer> statics) {
    if (!(edit instanceof Edit.Splice splice)) return "text";
    if (splice.owner().equals(statics)) return "static field";
    if (splice.old().isEmpty()) return "insertion";
    return splice.now().isEmpty() ? "removal" : "replacement";
  }

  /** Empty if the rules accept, else the reason. */
  private static String java(Example example) {
    try {
      new Rules(example.calls(), example.trials()).check(example.claim());
      return "";
    } catch (Unsupported reason) {
      return String.valueOf(reason.getMessage());
    }
  }
}
