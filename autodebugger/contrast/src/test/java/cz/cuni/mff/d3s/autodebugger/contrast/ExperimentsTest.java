package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Limits;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Status;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Interaction;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** Small checkout regressions. All methods run on freshly reconstructed Java objects. */
class ExperimentsTest {
  private record Policy(boolean eligible) {}

  private record Order(
      int id,
      int customer,
      int warehouse,
      int sku,
      int cents,
      int zone,
      int packSize,
      Policy policy) {}

  private interface Checkout {
    int run(Order order, int[] picked, int[] reserved);
  }

  // The cache was warmed in zone zero. Its key omits zone.
  private static int shipping(Order order, int[] picked, int[] reserved) {
    Map<Integer, Integer> cache = Map.of(7, 300);
    return cache.getOrDefault(order.sku(), order.zone() == 0 ? 300 : 500);
  }

  private static int tax(Order order, int[] picked, int[] reserved) {
    if (order.customer() == 0) return 0; // Tax-exempt account.
    return order.cents() / 100 * 10; // Loses the fractional dollar before rounding 10% tax.
  }

  private static int first(Order order, int[] picked, int[] reserved) {
    return picked[0]; // Missing empty-cart guard.
  }

  private static int copy(Order order, int[] picked, int[] reserved) {
    Arrays.fill(reserved, 0);
    System.arraycopy(picked, 0, reserved, 0, picked.length);
    return reserved[0];
  }

  private static int discount(Order order, int[] picked, int[] reserved) {
    return order.policy().eligible() ? 10 : 0; // Stale cached eligibility for loyalty members.
  }

  private static int handling(Order order, int[] picked, int[] reserved) {
    int[] fees = {2, 0, 0};
    return fees[order.zone()] + picked[0] / order.packSize(); // Unknown zone and zero pack size.
  }

  private static final ThreadLocal<Integer> CLOCK = ThreadLocal.withInitial(() -> 0);

  private static int now() {
    return CLOCK.get();
  }

  private static int promotion(Order order, int[] picked, int[] reserved) {
    return now() < 100 ? 10 : 0; // Last eligible second should be inclusive.
  }

  private record Case(String name, Checkout checkout, int expected, Set<String> paths) {}

  private static final Judgement TAX_REFERENCE =
      Judgement.agreesWith(
          before -> {
            Order order = Input.restore(before).order;
            return result(order.customer() == 0 ? 0 : (order.cents() + 5) / 10);
          });
  private static final Case TAX = new Case("tax", ExperimentsTest::tax, 10, Set.of("arg[0].cents"));
  private static final Case EMPTY =
      new Case("first", ExperimentsTest::first, 0, Set.of("arg[1][0]"));
  private static final List<Case> CASES =
      List.of(
          new Case("shipping", ExperimentsTest::shipping, 500, Set.of("arg[0].sku")),
          TAX,
          EMPTY,
          new Case("copy", ExperimentsTest::copy, 8, Set.of("arg[2]")),
          new Case("discount", ExperimentsTest::discount, 10, Set.of("arg[0].policy.eligible")),
          new Case(
              "handling", ExperimentsTest::handling, 0, Set.of("arg[0].zone", "arg[0].packSize")),
          new Case("promotion", ExperimentsTest::promotion, 10, Set.of()));

  private static final Snapshot STATIC = new Snapshot(List.of(), List.of(new Value.Null()));
  private static final MethodRef TIME =
      new MethodRef(ExperimentsTest.class.getName(), "now", "()I");

  private static final class Input {
    private final Order order;
    private final int[] picked;
    private final int[] reserved;

    Input(Order order, int[] picked, int[] reserved) {
      this.order = order;
      this.picked = picked;
      this.reserved = reserved;
    }

    Snapshot snapshot() {
      List<HeapNode> nodes = new ArrayList<>();
      String type = Order.class.getName();
      nodes.add(
          new HeapNode.Instance(
              type,
              List.of(
                  new HeapNode.Field(type, "id", number(order.id())),
                  new HeapNode.Field(type, "customer", number(order.customer())),
                  new HeapNode.Field(type, "warehouse", number(order.warehouse())),
                  new HeapNode.Field(type, "sku", number(order.sku())),
                  new HeapNode.Field(type, "cents", number(order.cents())),
                  new HeapNode.Field(type, "zone", number(order.zone())),
                  new HeapNode.Field(type, "packSize", number(order.packSize())),
                  new HeapNode.Field(type, "policy", new Value.Ref(1)))));
      String policy = Policy.class.getName();
      nodes.add(
          new HeapNode.Instance(
              policy,
              List.of(
                  new HeapNode.Field(
                      policy,
                      "eligible",
                      new Value.Primitive(
                          PrimitiveType.BOOLEAN, order.policy().eligible() ? 1 : 0)))));
      nodes.add(array(picked));
      if (picked != reserved) nodes.add(array(reserved));
      return new Snapshot(
          nodes,
          List.of(
              new Value.Null(),
              new Value.Ref(0),
              new Value.Ref(2),
              new Value.Ref(picked == reserved ? 2 : 3)));
    }

    private static HeapNode.Array array(int[] values) {
      List<Value> elements = new ArrayList<>();
      for (int value : values) elements.add(number(value));
      return new HeapNode.Array("[I", elements);
    }

    static Input restore(Snapshot s) {
      List<Value> f = Snapshot.references(node(s, s.roots().get(1)));
      Policy p = new Policy(integer(Snapshot.references(node(s, f.get(7))).get(0)) != 0);
      Order order =
          new Order(
              integer(f.get(0)),
              integer(f.get(1)),
              integer(f.get(2)),
              integer(f.get(3)),
              integer(f.get(4)),
              integer(f.get(5)),
              integer(f.get(6)),
              p);
      Value x = s.roots().get(2);
      Value y = s.roots().get(3);
      int[] picked = decode(node(s, x));
      return new Input(order, picked, x.equals(y) ? picked : decode(node(s, y)));
    }

    private static HeapNode node(Snapshot s, Value value) {
      return s.nodes().get(((Value.Ref) value).node());
    }

    private static int[] decode(HeapNode node) {
      return Snapshot.references(node).stream().mapToInt(ExperimentsTest::integer).toArray();
    }
  }

  private static int integer(Value value) {
    return (int) ((Value.Primitive) value).bits();
  }

  private static Outcome execute(Case scenario, Input input, List<Interaction> tape) {
    try {
      if (!tape.isEmpty()) {
        Outcome.Returned time = (Outcome.Returned) tape.get(0).outcome();
        CLOCK.set(integer(time.result().roots().get(0)));
      }
      return result(scenario.checkout().run(input.order, input.picked, input.reserved));
    } catch (ArithmeticException | ArrayIndexOutOfBoundsException error) {
      String type = error.getClass().getName();
      return new Outcome.Threw(
          type,
          new Snapshot(List.of(new HeapNode.Instance(type, List.of())), List.of(new Value.Ref(0))));
    } finally {
      CLOCK.remove();
    }
  }

  private static CallRecord record(Case scenario, int id, Random random) {
    boolean fail = id == 0;
    String name = scenario.name();
    Order order =
        new Order(
            id,
            random.nextInt(1, 5000),
            random.nextInt(1, 50),
            fail ? 7 : random.nextInt(8, 100),
            fail ? 99 : random.nextInt(100, 105),
            fail && name.equals("handling") ? -1 : random.nextInt(1, 3),
            fail ? 0 : random.nextInt(2, 20),
            new Policy(!fail));
    int[] picked =
        fail && name.equals("first") ? new int[0] : new int[] {name.equals("copy") ? 8 : 0};
    int[] reserved = fail && name.equals("copy") ? picked : picked.clone();
    Input input = new Input(order, picked, reserved);
    Snapshot before = input.snapshot();
    List<Interaction> tape =
        name.equals("promotion")
            ? List.of(
                new Interaction(
                    TIME, STATIC, result(fail ? 100 : random.nextInt(90)), STATIC, List.of()))
            : List.of();
    Outcome outcome = execute(scenario, input, tape);
    MethodRef method =
        new MethodRef(
            ExperimentsTest.class.getName(), name, "(" + Order.class.descriptorString() + "[I[I)I");
    return call(id, method, before, outcome, tape, input.snapshot());
  }

  private static Replay adapter(Case scenario) {
    return changed -> {
      List<Interaction> tape = changed.interactions();
      if (scenario.name().equals("promotion")) {
        if (tape.size() != 1
            || !tape.get(0).method().equals(TIME)
            || !tape.get(0).arguments().equals(STATIC))
          return new Replay.NotComparable("clock crossing changed");
      } else if (!tape.isEmpty()) return new Replay.NotComparable("unused tape");
      return new Replay.Observed(execute(scenario, Input.restore(changed.before()), tape));
    };
  }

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
            ExperimentsTest.class.getName(),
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
