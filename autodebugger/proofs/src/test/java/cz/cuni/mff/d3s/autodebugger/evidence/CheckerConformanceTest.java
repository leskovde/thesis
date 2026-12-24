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
    RandomEvidence random = new RandomEvidence(new Random(SEED), false);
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
    assertBothAnswersAreCommon(counts);
    for (String edit : List.of("text", "insertion", "removal", "replacement", "static field"))
      assertTrue(counts.getOrDefault("edit: " + edit, 0) > EXAMPLES / 60, counts::toString);
  }

  /**
   * The model does not count gaps, and Java refuses more: edits that move a gap, and records whose
   * losses the gaps do not explain. Otherwise both must agree.
   */
  @Test
  void theyAgreeOnStatesWithGaps(@TempDir Path directory) throws IOException, InterruptedException {
    Model.require();
    RandomEvidence random = new RandomEvidence(new Random(SEED), true);
    List<Example> examples = new ArrayList<>();
    List<String> lines = new ArrayList<>();
    for (int i = 0; i < EXAMPLES; i++) {
      Example example = random.next();
      Claim declared = new Claim.WithGaps(1, example.claim());
      examples.add(new Example(example.calls(), example.trials(), declared, example.faults()));
      lines.add(new ModelNotation(example.calls()).write(declared, example.trials()));
    }
    List<String> answers = Model.run("evidence", "check", lines, directory);
    assertEquals(EXAMPLES, answers.size());

    Map<String, Integer> counts = new TreeMap<>();
    for (int i = 0; i < EXAMPLES; i++) {
      Example example = examples.get(i);
      String java = java(example);
      // Another number than the declared one is the last thing that Java looks at.
      boolean follows = java.isEmpty() || java.startsWith("a state had");
      boolean stricter =
          java.equals(Rules.IMPOSSIBLE_SHAPE)
              || java.contains("was not recorded")
              || java.endsWith("is incomplete");
      if (!stricter) {
        int number = i;
        assertEquals(
            answers.get(i),
            String.valueOf(follows),
            () -> "seed " + SEED + ", example " + number + ", Java: " + java + ", " + example);
      }
      String kind = ((Claim.WithGaps) example.claim()).claim().getClass().getSimpleName();
      String answer = follows ? " accepted" : stricter ? " refused by Java only" : " rejected";
      counts.merge(kind + answer, 1, Integer::sum);
    }
    System.out.println("with gaps: " + counts);
    assertBothAnswersAreCommon(counts);
  }

  /** Agreement means little unless both answers are common for every kind of claim. */
  private static void assertBothAnswersAreCommon(Map<String, Integer> counts) {
    for (Class<?> kind : Claim.class.getPermittedSubclasses())
      // The model has neither conditions nor re-based calls nor fields that nobody compared, so the
      // rules for these have no proof, and the checker never says ACCEPTED to them.
      if (!List.of(
              Claim.WithGaps.class,
              Claim.Refutes.class,
              Claim.ChangesRebased.class,
              Claim.LeavingOut.class)
          .contains(kind))
        for (String answer : List.of(" accepted", " rejected"))
          assertTrue(
              counts.getOrDefault(kind.getSimpleName() + answer, 0) > EXAMPLES / 40,
              counts::toString);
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
