package cz.cuni.mff.d3s.autodebugger.evidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.evidence.Report.Status;
import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/**
 * Evidence about a call of {@code int left() { return stock / size; }} on an object that also holds
 * a log file, which was not recorded and is not read. The replayer is a stand-in.
 */
class DeclaredGapsTest {
  private static final Loss LOSS =
      new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/receiver.log", "a file");
  private static final HeapNode FILE = new HeapNode.Opaque("java.io.FileWriter", "a file");
  private static final CallRecord CALL = call(state(0, 1), List.of(LOSS, LOSS));
  private static final Change CHANGE =
      new Change(1, state(0, 1), List.of(new Edit.Splice(List.of(0), 1, number(0), number(2))));
  private static final List<Trial> TRIALS = List.of(trial(state(0, 1)), trial(state(2, 1)));

  private static List<Value> number(int value) {
    return List.of(new Value.Primitive(PrimitiveType.INT, value));
  }

  /** The object with its log, which is this many places. */
  private static Snapshot state(int size, int gaps) {
    List<HeapNode.Field> fields = new ArrayList<>();
    fields.add(new HeapNode.Field("shop.Shelf", "stock", number(10).get(0)));
    fields.add(new HeapNode.Field("shop.Shelf", "size", number(size).get(0)));
    for (int i = 0; i < gaps; i++)
      fields.add(new HeapNode.Field("shop.Shelf", "log" + i, new Value.Ref(1)));
    HeapNode shelf = new HeapNode.Instance("shop.Shelf", fields);
    return new Snapshot(
        gaps == 0 ? List.of(shelf) : List.of(shelf, FILE), List.of(new Value.Ref(0)));
  }

  private static Outcome outcome(Snapshot before) {
    long size = ((Value.Primitive) Snapshot.references(before.nodes().get(0)).get(1)).bits();
    String failure = "java.lang.ArithmeticException";
    return size == 0
        ? new Outcome.Threw(
            failure,
            new Snapshot(
                List.of(new HeapNode.Instance(failure, List.of())), List.of(new Value.Ref(0))))
        : new Outcome.Returned(new Snapshot(List.of(), number((int) (10 / size))));
  }

  private static CallRecord call(Snapshot before, List<Loss> losses) {
    return call(before, outcome(before), before, losses);
  }

  private static CallRecord call(
      Snapshot before, Outcome outcome, Snapshot after, List<Loss> losses) {
    return new CallRecord(
        1,
        OptionalLong.empty(),
        new MethodRef("shop.Shelf", "left", "()I"),
        1,
        "main",
        0,
        0,
        new CallSite("shop.Main", "main", "Main.java", 1),
        new Ambient("en", "UTC", Map.of()),
        before,
        List.of(),
        outcome,
        after,
        losses);
  }

  private static Trial trial(Snapshot state) {
    return trial(state, outcome(state), state);
  }

  private static Trial trial(Snapshot state, Outcome outcome, Snapshot after) {
    return new Trial(
        0,
        1,
        state,
        Trial.Policy.STRICT,
        new Trial.Observed(outcome, after),
        new Rule.Returns().judge(state, outcome),
        "");
  }

  private static Evidence evidence(CallRecord call, List<Trial> trials, Claim claim) {
    return new Evidence(
        List.of("shop"),
        Optional.empty(),
        List.of(call),
        new Rule.Returns(),
        trials,
        List.of(claim),
        "");
  }

  private static Report check(CallRecord call, List<Trial> trials, Claim claim) {
    return Checker.check(evidence(call, trials, claim), DeclaredGapsTest::again);
  }

  /** Runs the method, which reads no log. */
  private static Trial.Result again(
      String version, CallRecord call, Snapshot state, Trial.Policy policy) {
    return new Trial.Observed(outcome(state), state);
  }

  private static Status status(CallRecord call, List<Trial> trials, Claim claim) {
    return check(call, trials, claim).rulings().get(0).status();
  }

  @Test
  void aClaimMustDeclareExactlyTheGapsOfItsStates() {
    for (Claim claim :
        List.of(
            new Claim.Reproduces(0, 1),
            new Claim.Flips(0, CHANGE),
            new Claim.FlipsMinimally(0, CHANGE),
            new Claim.ChangesExactly(0, 0, List.of(1L), List.of()))) {
      Report plain = check(CALL, TRIALS, claim);
      assertEquals(Status.REJECTED, plain.rulings().get(0).status());
      assertTrue(plain.toString().contains("a state had 1 untouched gaps"), plain::toString);
      assertEquals(Status.REJECTED, status(CALL, TRIALS, new Claim.WithGaps(2, claim)));

      Report declared = check(CALL, TRIALS, new Claim.WithGaps(1, claim));
      assertEquals(Status.WITH_GAPS, declared.rulings().get(0).status(), declared::toString);
      assertTrue(
          declared.toString().contains("ACCEPTED WITH UNTOUCHED GAPS")
              && declared.toString().contains("one had 1 gap and none had more"),
          declared::toString);
      assertTrue(declared.allAccepted());

      Report testimony = Checker.check(evidence(CALL, TRIALS, new Claim.WithGaps(1, claim)));
      assertEquals(Status.WITH_GAPS, testimony.rulings().get(0).status(), testimony::toString);
      assertFalse(testimony.allAccepted(), "only a rerun can notice that a gap was read");
    }
    assertThrows(
        IllegalArgumentException.class, () -> new Claim.WithGaps(0, new Claim.Reproduces(0, 1)));
    assertThrows(
        IllegalArgumentException.class,
        () -> new Claim.WithGaps(1, new Claim.WithGaps(1, new Claim.Reproduces(0, 1))));
  }

  @Test
  void anEditInsideALambdaIsRefused() {
    HeapNode shelf = state(0, 0).nodes().get(0);
    HeapNode lambda =
        new HeapNode.Lambda(
            "shop.Shelf",
            List.of("shop.Rule"),
            new MethodRef("shop.Shelf", "lambda$new$0", "(I)I"),
            number(0));
    Snapshot base = new Snapshot(List.of(shelf, lambda), List.of(root(0).get(0), root(1).get(0)));
    Change size =
        new Change(1, base, List.of(new Edit.Splice(List.of(0), 1, number(0), number(2))));
    Change inside =
        new Change(1, base, List.of(new Edit.Splice(List.of(1), 0, number(0), number(2))));
    CallRecord call = call(base, List.of());
    List<Trial> trials = List.of(trial(base), trial(new State(base).after(size.edits())));
    assertEquals(Status.ACCEPTED, status(call, trials, new Claim.Flips(0, size)));
    trials = List.of(trial(base), trial(new State(base).after(inside.edits())));
    Report report = check(call, trials, new Claim.Flips(0, inside));
    assertTrue(report.toString().contains("changes what a lambda captured"), report::toString);
  }

  @Test
  void gapsThatAreNotThereCannotBeDeclared() {
    CallRecord whole = call(state(0, 0), List.of());
    List<Trial> trials = List.of(trial(state(0, 0)));
    Claim claim = new Claim.Reproduces(0, 1);
    assertEquals(Status.ACCEPTED, status(whole, trials, claim));
    assertEquals(Status.REJECTED, status(whole, trials, new Claim.WithGaps(1, claim)));
  }

  @Test
  void theStateWithTheMostGapsCounts() {
    CallRecord whole = call(state(0, 0), List.of());
    Snapshot joint = new Snapshot(List.of(state(0, 0).nodes().get(0), box(2), FILE), root(0));
    Change change = new Change(1, joint, List.of(new Edit.Splice(List.of(), 0, root(0), root(1))));
    Snapshot changed = new Snapshot(List.of(box(1), FILE), root(0));
    List<Trial> trials = List.of(trial(state(0, 0)), trial(changed));
    Claim claim = new Claim.Flips(0, change);
    assertEquals(Status.REJECTED, status(whole, trials, claim));
    assertEquals(Status.WITH_GAPS, status(whole, trials, new Claim.WithGaps(3, claim)));
  }

  @Test
  void aStateWithFewerGapsDoesNotHideTheOthers() {
    Snapshot whole = state(2, 0);
    Snapshot joint =
        new Snapshot(List.of(state(0, 1).nodes().get(0), FILE, whole.nodes().get(0)), root(0));
    Change change = new Change(1, joint, List.of(new Edit.Splice(List.of(), 0, root(0), root(2))));
    Claim claim = new Claim.Flips(0, change);
    List<Trial> trials = List.of(trial(state(0, 1)), trial(whole));
    assertEquals(Status.REJECTED, status(CALL, trials, claim));
    assertEquals(Status.WITH_GAPS, status(CALL, trials, new Claim.WithGaps(1, claim)));
  }

  /** A shelf that was imported together with its three gaps, which lead to one file. */
  private static HeapNode box(int fileAt) {
    return state(2, 3).nodes().get(0) instanceof HeapNode.Instance shelf
        ? new HeapNode.Instance(
            shelf.type(),
            shelf.fields().stream()
                .map(
                    f ->
                        f.value() instanceof Value.Ref
                            ? new HeapNode.Field(
                                f.declaringClass(), f.name(), new Value.Ref(fileAt))
                            : f)
                .toList())
        : FILE;
  }

  private static List<Value> root(int node) {
    return List.of(new Value.Ref(node));
  }

  @Test
  void aTouchedGapSupportsNothing() {
    Claim claim = new Claim.WithGaps(1, new Claim.Reproduces(0, 1));
    Report report =
        Checker.check(
            evidence(CALL, TRIALS, claim),
            (version, call, state, policy) -> new Trial.NotComparable("read receiver.log"));
    assertEquals(Status.REJECTED, report.rulings().get(0).status());
    assertFalse(report.allAccepted());
  }

  /** Taken as testimony, because the stand-in would never show these. */
  @Test
  void onlyGapsOfTheStateBeforeMayBeMissingAfterwards() {
    Snapshot before = state(0, 1);
    Outcome thrown = outcome(before);
    assertEquals(Status.WITH_GAPS, testimony(thrown, before));
    assertEquals(Status.REJECTED, testimony(thrown, state(0, 2)), "a second gap");
    Outcome gap = new Outcome.Returned(new Snapshot(List.of(FILE), root(0)));
    assertEquals(Status.REJECTED, testimony(gap, before), "the content of a gap is returned");
    Outcome holder = new Outcome.Returned(state(0, 1));
    assertEquals(Status.WITH_GAPS, testimony(holder, before), "an object with a gap is returned");
  }

  private static Status testimony(Outcome outcome, Snapshot after) {
    CallRecord call = call(state(0, 1), outcome, after, List.of(LOSS, LOSS));
    Claim claim = new Claim.WithGaps(1, new Claim.Reproduces(0, 1));
    List<Trial> trials = List.of(trial(state(0, 1), outcome, after));
    return Checker.check(evidence(call, trials, claim)).rulings().get(0).status();
  }

  @Test
  void aLossWithoutAMarkSpoilsTheRecord() {
    Claim claim = new Claim.WithGaps(1, new Claim.Reproduces(0, 1));
    Loss missing = new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/shop.Tax::rate", "not saved");
    Loss error = new Loss(Loss.Kind.RECORDER_ERROR, "before", "");
    for (List<Loss> losses : List.of(List.of(LOSS, LOSS, missing), List.of(LOSS, error)))
      assertEquals(
          Status.REJECTED, status(call(state(0, 1), losses), List.of(trial(state(0, 1))), claim));
  }

  @Test
  void anEditCannotReplaceOrSpreadAGap() {
    for (Edit edit :
        List.of(
            new Edit.Splice(List.of(0), 2, root(1), root(0)),
            new Edit.Splice(List.of(), 0, root(0), root(1)))) {
      Report report =
          check(
              CALL,
              TRIALS,
              new Claim.WithGaps(1, new Claim.Flips(0, new Change(1, state(0, 1), List.of(edit)))));
      assertTrue(report.toString().contains("not recorded"), report::toString);
    }
  }
}
