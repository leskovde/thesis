package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases.*;
import static cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Small checkout regressions. All methods run on freshly reconstructed Java objects. */
class ExperimentsTest {
  private record Count(int replays, boolean hit) {}

  private static Count naive(CallRecord source, CallRecord donor, Judgement target, Replay replay) {
    assertEquals(new Replay.Observed(source.outcome()), replay.run(source));
    int count = 1;
    Difference plan = Difference.between(source.before(), donor.before());
    for (int i : plan.indices()) {
      CallRecord changed =
          call(
              source.id(),
              source.method(),
              plan.apply(List.of(i)),
              source.outcome(),
              source.interactions(),
              source.after());
      count++;
      if (replay.run(changed) instanceof Replay.Observed observation
          && target.judge(changed.before(), observation.outcome()) == ContrastSearch.Verdict.HIT)
        return new Count(count, true);
    }
    return new Count(count, false);
  }

  // Test-only ablation. Reuse singleton observations when partitioning the same plan.
  private static Count hybrid(
      CallRecord source, CallRecord donor, Judgement target, Replay replay) {
    assertEquals(new Replay.Observed(source.outcome()), replay.run(source));
    Difference plan = Difference.between(source.before(), donor.before());
    Map<List<Integer>, ContrastSearch.Verdict> cache = new HashMap<>();
    Function<List<Integer>, ContrastSearch.Verdict> test =
        indices ->
            cache.computeIfAbsent(
                indices,
                subset -> {
                  Snapshot before = plan.apply(subset);
                  CallRecord changed =
                      call(
                          source.id(),
                          source.method(),
                          before,
                          source.outcome(),
                          source.interactions(),
                          source.after());
                  Replay.Result observation = replay.run(changed);
                  return observation instanceof Replay.Observed actual
                      ? target.judge(before, actual.outcome())
                      : ContrastSearch.Verdict.NOT_COMPARABLE;
                });
    if (plan.edits().size() <= 8) {
      for (int index : plan.indices()) {
        if (test.apply(List.of(index)) == ContrastSearch.Verdict.HIT)
          return new Count(1 + cache.size(), true);
      }
    }
    Minimizer.Result result = new Minimizer(99 - cache.size(), test).minimize(plan.indices());
    return new Count(1 + cache.size(), !result.indices().isEmpty());
  }

  @Test
  void isolatesTheKnownTriggerOrReportsNoHit() {
    for (Case scenario : CASES) {
      Random random = new Random(71);
      CallRecord source = record(scenario, 0, random);
      Judgement target =
          scenario.name().equals("tax")
              ? TAX_REFERENCE
              : Judgement.outcome(result(scenario.expected())::equals);
      assertEquals(
          ContrastSearch.Verdict.MISS,
          target.judge(source.before(), source.outcome()),
          scenario.name());
      List<CallRecord> recording = new ArrayList<>();
      for (int i = 1; i <= 500; i++) {
        CallRecord passing = record(scenario, i, random);
        assertEquals(
            ContrastSearch.Verdict.HIT,
            target.judge(passing.before(), passing.outcome()),
            scenario.name());
        recording.add(passing);
      }
      Replay replay = adapter(scenario);
      ContrastSearch.Result found =
          ContrastSearch.find(source, recording, target, replay, new Limits(100, 1, 100, 71));
      CallRecord donor = Donors.nearest(source, recording, target, 1, 100).get(0).call();
      Count naive = naive(source, donor, target, replay);
      Count hybrid = hybrid(source, donor, target, replay);
      assertEquals(!scenario.paths().isEmpty(), hybrid.hit());
      System.out.printf(
          "%s size=%d hybrid=%d%n",
          scenario.name(),
          Difference.between(source.before(), donor.before()).edits().size(),
          hybrid.replays());
      long extra =
          found.trials().stream()
              .filter(
                  t ->
                      t.origin() == ContrastSearch.Origin.CONTROL
                          || t.origin() == ContrastSearch.Origin.INVERSE)
              .count();
      System.out.printf(
          "%s search=%d %s naive=%d hit=%b extra=%d strength=%s%n",
          scenario.name(),
          found.trials().size() - extra,
          found.status(),
          naive.replays(),
          naive.hit(),
          extra,
          found.strength());
      assertEquals(scenario.paths().size() == 1, naive.hit());
      if (scenario.paths().isEmpty()) {
        assertEquals(Status.NO_HIT, found.status());
        assertTrue(found.best().isEmpty());
        assertTrue(
            found.trials().stream().allMatch(t -> t.verdict() == ContrastSearch.Verdict.MISS));
        continue;
      }
      assertEquals(Status.ONE_MINIMAL, found.status());
      ContrastSearch.Trial best = found.best().orElseThrow();
      assertEquals(
          scenario.paths(), best.edits().stream().map(Edit::path).collect(Collectors.toSet()));
      assertEquals(scenario.paths().size(), best.edits().size());
      assertEquals(new Replay.Observed(result(scenario.expected())), best.replay());
    }
  }

  @Test
  void reverseDirectionRecreatesTheSameExceptionType() {
    Random random = new Random(9);
    CallRecord passing = record(EMPTY, 1, random);
    CallRecord failing = record(EMPTY, 0, random);
    ContrastSearch.Result found =
        ContrastSearch.find(
            passing,
            List.of(failing),
            OutcomeClass.exact().like(failing.outcome()),
            adapter(EMPTY),
            new Limits(30, 1, 100, 9));
    assertEquals(Status.ONE_MINIMAL, found.status());
    assertEquals("arg[1][0]", found.best().orElseThrow().edits().get(0).path());
  }

  private static CallRecord taxRecord(int id, int cents, int customer) {
    Input input =
        new Input(
            new Order(1, customer, 1, 7, cents, 1, 1, new Policy(true)),
            new int[] {0},
            new int[] {0});
    MethodRef method =
        new MethodRef(
            CheckoutProgram.class.getName(),
            "tax",
            "(" + Order.class.descriptorString() + "[I[I)I");
    Snapshot before = input.snapshot();
    return call(id, method, before, execute(TAX, input, List.of()), List.of());
  }

  @Test
  void aFixedExpectedTaxAcceptsAnotherWrongAnswer() {
    CallRecord source = taxRecord(1, 99, 1);
    CallRecord misleading = taxRecord(2, 150, 1);
    CallRecord correct = taxRecord(3, 200, 1);
    List<CallRecord> recording = List.of(misleading, correct);
    Limits limits = new Limits(8, 1, 10, 0);
    ContrastSearch.Result fixed =
        ContrastSearch.find(
            source, recording, Judgement.outcome(result(10)::equals), adapter(TAX), limits);
    ContrastSearch.Trial falseHit = fixed.best().orElseThrow();
    assertEquals(150, Input.restore(falseHit.before()).order.cents());
    assertEquals(new Replay.Observed(result(10)), falseHit.replay());
    assertEquals(ContrastSearch.Verdict.MISS, TAX_REFERENCE.judge(falseHit.before(), result(10)));

    assertEquals(
        List.of(new Donors.Ranked(correct, 1)),
        Donors.nearest(source, recording, TAX_REFERENCE, 2, 10));
    Judgement invariant =
        Judgement.invariant(
            (before, outcome) ->
                outcome.equals(result((Input.restore(before).order.cents() + 5) / 10)));
    for (Judgement oracle : List.of(TAX_REFERENCE, invariant)) {
      ContrastSearch.Result checked =
          ContrastSearch.find(source, recording, oracle, adapter(TAX), limits);
      ContrastSearch.Trial hit = checked.best().orElseThrow();
      assertEquals(200, Input.restore(hit.before()).order.cents());
      assertEquals(new Replay.Observed(result(20)), hit.replay());
      // The wrong donor remains available as an observed mutation. Rejudge the actual replay.
      ContrastSearch.Result fallback =
          ContrastSearch.find(
              source, List.of(misleading), oracle, adapter(TAX), new Limits(2, 1, 10, 0));
      assertEquals(Status.NO_HIT, fallback.status());
      assertEquals(falseHit.before(), fallback.trials().get(1).before());
      assertEquals(ContrastSearch.Verdict.MISS, fallback.trials().get(1).verdict());
    }
  }

  @Test
  void inverseUsesASecondContextAndNeverRetriesAContradiction() {
    CallRecord source = taxRecord(1, 99, 1);
    CallRecord donor = taxRecord(2, 100, 1);
    CallRecord duplicate = taxRecord(3, 100, 1);
    CallRecord exempt = taxRecord(4, 100, 0);
    CallRecord taxable = taxRecord(5, 100, 2);
    List<CallRecord> controls = List.of(donor, duplicate, taxable);
    Limits limits = new Limits(8, 1, 10, 0);
    List<Long> executed = new ArrayList<>();
    Replay tracked =
        c -> {
          executed.add(c.id());
          return adapter(TAX).run(c);
        };
    ContrastSearch.Result reversed =
        ContrastSearch.find(source, controls, TAX_REFERENCE, tracked, limits);
    assertEquals(List.of(1L, 1L, 5L, 5L), executed);
    assertEquals(ContrastSearch.Strength.REVERSED, reversed.strength());
    assertEquals(4, reversed.trials().size());
    ContrastSearch.Trial inverse = reversed.trials().get(3);
    assertEquals(
        List.of(new Edit.Primitive("arg[0].cents", number(100), number(99))), inverse.edits());
    assertEquals(taxRecord(5, 99, 2).before(), Input.restore(inverse.before()).snapshot());
    assertEquals(ContrastSearch.Verdict.MISS, inverse.verdict());

    ContrastSearch.Result persists =
        ContrastSearch.find(
            source, List.of(donor, exempt, taxable), TAX_REFERENCE, adapter(TAX), limits);
    assertEquals(ContrastSearch.Strength.FORWARD_ONLY, persists.strength());
    assertEquals(4, persists.trials().size());
    assertEquals(4, persists.trials().get(3).donorId().orElseThrow());
    assertEquals(ContrastSearch.Verdict.HIT, persists.trials().get(3).verdict());

    ContrastSearch.Result limited =
        ContrastSearch.find(source, controls, TAX_REFERENCE, adapter(TAX), new Limits(3, 1, 10, 0));
    assertEquals(2, limited.trials().size());
    assertEquals(ContrastSearch.Strength.FORWARD_ONLY, limited.strength());
    Replay blocked =
        c ->
            c.id() == 5 && Input.restore(c.before()).order.cents() == 99
                ? new Replay.NotComparable("crossing mismatch")
                : adapter(TAX).run(c);
    ContrastSearch.Result unknown =
        ContrastSearch.find(source, controls, TAX_REFERENCE, blocked, limits);
    assertEquals(ContrastSearch.Strength.FORWARD_ONLY, unknown.strength());
    assertEquals(new Replay.NotComparable("crossing mismatch"), unknown.trials().get(3).replay());
  }

  @Test
  void losingComparabilityOrThrowingAnUnrelatedExceptionCannotConfirmTransfer() {
    CallRecord source = taxRecord(1, 99, 1);
    List<CallRecord> recording = List.of(taxRecord(2, 100, 1), taxRecord(3, 100, 2));
    Limits limits = new Limits(8, 1, 10, 0);
    Replay brokenControl =
        c -> c.id() == 3 ? new Replay.NotComparable("control unavailable") : adapter(TAX).run(c);
    ContrastSearch.Result blocked =
        ContrastSearch.find(source, recording, TAX_REFERENCE, brokenControl, limits);
    assertEquals(ContrastSearch.Strength.FORWARD_ONLY, blocked.strength());
    assertEquals(3, blocked.trials().size());
    assertEquals(ContrastSearch.Origin.CONTROL, blocked.trials().get(2).origin());

    Outcome thrown = record(EMPTY, 0, new Random(1)).outcome();
    Replay unrelated =
        c ->
            c.id() == 3 && Input.restore(c.before()).order.cents() == 99
                ? new Replay.Observed(thrown)
                : adapter(TAX).run(c);
    ContrastSearch.Result changed =
        ContrastSearch.find(source, recording, TAX_REFERENCE, unrelated, limits);
    assertEquals(ContrastSearch.Verdict.MISS, changed.trials().get(3).verdict());
    assertEquals(ContrastSearch.Strength.FORWARD_ONLY, changed.strength());

    Judgement abstain = Judgement.agreesWith(before -> new Outcome.Unfinished());
    ContrastSearch.Result unknown =
        ContrastSearch.find(source, recording, abstain, adapter(TAX), limits);
    assertEquals(Status.BASELINE_FAILED, unknown.status());
    assertEquals(ContrastSearch.Strength.NONE, unknown.strength());
    assertTrue(unknown.trials().isEmpty());
  }
}
