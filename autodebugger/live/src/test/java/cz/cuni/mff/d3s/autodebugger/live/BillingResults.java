package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.*;
import cz.cuni.mff.d3s.autodebugger.contrast.Edit;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.example.billing.Order;

/** Rows are produced during measurement, without selecting cases after seeing the results. */
final class BillingResults {
  private final List<String> invoices =
      new ArrayList<>(
          List.of(
              "seed\tjudge\tinvoice\ttrials\tstop\tdonors\tflips\tminimal\taccepted\tacceptedMinimal\tpayment\tamount\tboth\tother\tbaselineVerdict\tbaselineEdits\tbaselineScore"));
  private final List<String> details =
      new ArrayList<>(
          List.of(
              "seed\tjudge\tinvoice\tkind\ttrial\tdonorCall\tverdict\tscore\tsource\tactual\tchanged\tobserved\tpaths"));

  void write(Path path) throws IOException {
    Files.createDirectories(path);
    Files.write(path.resolve("invoices.tsv"), invoices);
    Files.write(path.resolve("contrasts.tsv"), details);
  }

  int add(int seed, String mode, CallRecord source, Result result, Report report) {
    var order = new BillingInputs(source.before()).order();
    String key = seed + "\t" + mode + "\t" + order.number();
    assertTrue(result.donors() > 0, key);
    Trial full = result.trials().get(1);
    assertEquals(Origin.DONOR, full.origin());
    String baseline = describe(key, "full", 2, source, full);
    var rulings =
        report.rulings().stream()
            .filter(
                r -> r.claim() instanceof Claim.Flips || r.claim() instanceof Claim.FlipsMinimally)
            .toList();
    assertEquals(result.contrasts().size(), rulings.size());
    var scores = EnumSet.noneOf(BillingScore.class);
    int minimal = 0;
    int accepted = 0;
    int certified = 0;
    for (int i = 0; i < rulings.size(); i++) {
      var contrast = result.contrasts().get(i);
      var ruling = rulings.get(i);
      assertEquals(contrast.minimal(), ruling.claim() instanceof Claim.FlipsMinimally);
      if (contrast.minimal()) minimal++;
      boolean ok = ruling.status() == Report.Status.ACCEPTED;
      if (ok) accepted++;
      String kind = (contrast.minimal() ? "minimal" : "flip") + "-" + ruling.status();
      Trial hit = contrast.hit();
      String score = describe(key, kind, result.trials().indexOf(hit) + 1, source, hit);
      if (ok && contrast.minimal()) {
        certified++;
        scores.add(BillingScore.valueOf(score));
      }
    }
    boolean payment = scores.contains(BillingScore.PAYMENT) || scores.contains(BillingScore.BOTH);
    boolean amount = scores.contains(BillingScore.AMOUNT) || scores.contains(BillingScore.BOTH);
    invoices.add(
        String.join(
            "\t",
            key,
            "" + result.trials().size(),
            result.stop().name(),
            "" + result.donors(),
            "" + rulings.size(),
            "" + minimal,
            "" + accepted,
            "" + certified,
            "" + payment,
            "" + amount,
            "" + (payment && amount),
            "" + scores.contains(BillingScore.OTHER),
            full.verdict().name(),
            "" + full.edits().size(),
            baseline));
    return accepted;
  }

  private String describe(String key, String kind, int number, CallRecord source, Trial trial) {
    Order order = new BillingInputs(source.before()).order();
    List<String> paths = trial.edits().stream().map(Edit::path).toList();
    String score = "OTHER";
    String changed;
    String observed;
    if (trial.replay() instanceof Replay.Observed actual
        && actual.outcome() instanceof Outcome.Returned) {
      Order replacement = new BillingInputs(trial.before()).order();
      changed = replacement.toString();
      observed = BillingInputs.totals(actual.outcome()).toString();
      score = BillingScore.of(order, replacement, paths).name();
    } else {
      changed = trial.before().toString();
      observed = trial.replay().toString();
    }
    if (trial.verdict() != Verdict.HIT) score = "NO_FLIP";
    details.add(
        String.join(
            "\t",
            key,
            kind,
            "" + number,
            "" + trial.donorId().orElseThrow(),
            trial.verdict().name(),
            score,
            order.toString(),
            BillingInputs.totals(source.outcome()).toString(),
            changed,
            observed,
            paths.toString()));
    return score;
  }
}
