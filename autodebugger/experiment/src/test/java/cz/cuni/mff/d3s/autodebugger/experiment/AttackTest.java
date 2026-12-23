package cz.cuni.mff.d3s.autodebugger.experiment;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.contrast.CheckoutCases;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.Origin;
import cz.cuni.mff.d3s.autodebugger.contrast.Difference;
import cz.cuni.mff.d3s.autodebugger.evidence.Change;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Edit;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** Forges sound evidence of three real searches in every systematic way, and counts what passes. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AttackTest {
  private final Map<String, int[]> table = new TreeMap<>();
  private final List<PortableSearch> searches = new ArrayList<>();
  private Replayer worker;

  @BeforeAll
  void search() throws Exception {
    worker = IsolatedCheckoutTest.worker();
    for (CheckoutCases.Case scenario : CheckoutCases.CASES)
      if (List.of("tax", "handling", "discount").contains(scenario.name()))
        searches.add(Searches.search(scenario, worker));
    assertEquals(3, searches.size());
  }

  @AfterAll
  void close() {
    worker.close();
    table.forEach(
        (attack, n) ->
            System.out.printf(
                "%s: %d attacks, passed as testimony %d, passed the rerun %d%n",
                attack, n[0], n[1], n[2]));
  }

  /** Counts an attack on one claim, and returns whether it passes without and with a rerun. */
  private boolean[] attack(String name, Evidence forged, int claim) {
    boolean testimony = accepted(Checker.check(forged), claim);
    boolean rerun = accepted(Checker.check(forged, EvidenceTest.rerun(worker)), claim);
    int[] counts = table.computeIfAbsent(name, fresh -> new int[3]);
    counts[0]++;
    if (testimony) counts[1]++;
    if (rerun) counts[2]++;
    return new boolean[] {testimony, rerun};
  }

  private static boolean accepted(Report report, int claim) {
    return report.rulings().get(claim).status() != Report.Status.REJECTED;
  }

  private static Evidence with(Evidence e, List<Trial> trials, List<Claim> claims) {
    return new Evidence(e.versions(), e.order(), e.calls(), e.rule(), trials, claims, e.notes());
  }

  private static Evidence with(Evidence e, int at, Trial trial) {
    List<Trial> trials = new ArrayList<>(e.trials());
    trials.set(at, trial);
    return with(e, trials, e.claims());
  }

  /** From the search's own account: is this trial the only support of something in the claim? */
  private static boolean needs(PortableSearch search, Claim claim, int at) {
    ContrastSearch.Trial trial = search.result().trials().get(at);
    ContrastSearch.Trial best = search.result().best().orElseThrow();
    if (trial.origin() == Origin.BASELINE) return true;
    if (trial.origin() == Origin.CONTROL || trial.origin() == Origin.INVERSE)
      return claim instanceof Claim.Reverses;
    if (claim instanceof Claim.Reproduces) return false;
    return trial.equals(best)
        || (claim instanceof Claim.FlipsMinimally
            && trial.edits().size() == best.edits().size() - 1
            && best.edits().containsAll(trial.edits()));
  }

  @Test
  void aClaimFallsWithEachTrialItNeeds() {
    for (PortableSearch search : searches) {
      Evidence e = search.evidence();
      for (int at = 0; at < e.trials().size(); at++) {
        for (int claim = 0; claim < e.claims().size(); claim++) {
          boolean needed = needs(search, e.claims().get(claim), at);
          List<Trial> left = new ArrayList<>(e.trials());
          Trial trial = left.remove(at);
          String kind = needed ? "a needed trial" : "a trial not needed";
          boolean[] dropped = attack("drop " + kind, with(e, left, e.claims()), claim);
          assertArrayEquals(new boolean[] {!needed, !needed}, dropped);
          if (!needed) continue;
          for (CallRecord other : e.calls()) {
            if (other.id() == trial.call()) continue;
            Trial reused =
                new Trial(
                    trial.version(),
                    other.id(),
                    trial.state(),
                    trial.policy(),
                    trial.result(),
                    trial.stated(),
                    trial.note());
            assertRejected(
                attack("give a needed trial to another call", with(e, at, reused), claim));
          }
          Trial moved = trial(trial, bump(trial.state()), trial.result(), trial.stated());
          assertRejected(attack("change the state of a needed trial", with(e, at, moved), claim));
        }
      }
    }
  }

  @Test
  void aWrongVerdictIsNoticed() {
    for (PortableSearch search : searches) {
      Evidence e = search.evidence();
      for (int at = 0; at < e.trials().size(); at++) {
        Trial trial = e.trials().get(at);
        for (Verdict verdict : Verdict.values()) {
          if (verdict == trial.stated()) continue;
          Evidence forged = with(e, at, trial(trial, trial.state(), trial.result(), verdict));
          for (int claim = 0; claim < e.claims().size(); claim++)
            assertRejected(attack("swap a verdict", forged, claim));
        }
      }
    }
  }

  /** The forger knows the rules, so the verdicts fit. Only running the program shows the lie. */
  @Test
  void aForgedObservationIsFoundByTheRerun() {
    int passed = 0;
    for (PortableSearch search : searches) {
      Evidence e = search.evidence();
      for (int at = 0; at < e.trials().size(); at++) {
        Trial trial = e.trials().get(at);
        Trial.Observed seen = (Trial.Observed) trial.result();
        Outcome outcome = otherThan(seen.outcome());
        List<Trial.Observed> lies =
            List.of(
                new Trial.Observed(outcome, seen.after()),
                new Trial.Observed(seen.outcome(), bump(seen.after())));
        for (Trial.Observed lie : lies) {
          Verdict verdict = e.rule().judge(trial.state(), lie.outcome());
          Evidence forged = with(e, at, trial(trial, trial.state(), lie, verdict));
          for (int claim = 0; claim < e.claims().size(); claim++) {
            boolean[] answers = attack("change what a trial showed", forged, claim);
            assertFalse(answers[1]);
            if (answers[0]) passed++;
          }
        }
      }
    }
    assertTrue(passed > 0, "testimony alone should not find every lie");
  }

  /** 98 cents fail like 99. The forger invents a trial in which they do not. */
  @Test
  void aFalseClaimWithAnInventedTrialPassesOnlyAsTestimony() {
    PortableSearch tax =
        searches.stream()
            .filter(
                s ->
                    s.evidence().claims().size() == 3
                        && s.evidence().rule() instanceof Rule.Computes)
            .findFirst()
            .orElseThrow();
    Evidence e = tax.evidence();
    Change change = ((Claim.FlipsMinimally) e.claims().get(1)).change();
    Edit.Splice cents = (Edit.Splice) change.edits().get(0);
    Edit wrong =
        new Edit.Splice(
            cents.owner(), cents.at(), cents.old(), List.of(add(cents.old().get(0), -1)));
    Claim claim =
        new Claim.FlipsMinimally(0, new Change(change.call(), change.joint(), List.of(wrong)));
    Trial baseline = e.trials().get(0);
    Trial.Observed seen = (Trial.Observed) baseline.result();
    Snapshot state = add(baseline.state(), -1);
    Snapshot ten = new Snapshot(List.of(), List.of(new Value.Primitive(PrimitiveType.INT, 10)));
    Trial.Observed invented = new Trial.Observed(new Outcome.Returned(ten), state);
    assertInstanceOf(Outcome.Returned.class, seen.outcome());
    List<Trial> trials = List.of(baseline, trial(baseline, state, invented, Verdict.HIT));
    Evidence forged = with(e, trials, List.of(claim));
    assertArrayEquals(
        new boolean[] {true, false}, attack("a false claim, an invented trial", forged, 0));
    assertTrue(Checker.check(forged).toString().contains("IF THE TESTIMONY IS TRUE"));
  }

  @Test
  void trialsThatContradictEachOtherSupportNothing() {
    Evidence e = searches.get(0).evidence();
    Trial trial = e.trials().get(0);
    Trial.Observed seen = (Trial.Observed) trial.result();
    Trial.Observed lie = new Trial.Observed(seen.outcome(), bump(seen.after()));
    List<Trial> trials = new ArrayList<>(e.trials());
    trials.add(trial(trial, trial.state(), lie, trial.stated()));
    for (int claim = 0; claim < e.claims().size(); claim++)
      assertRejected(attack("contradict a trial", with(e, trials, e.claims()), claim));
  }

  @Test
  void aStrongerOrOtherClaimDoesNotFollow() {
    for (PortableSearch search : searches) {
      Evidence e = search.evidence();
      long source = e.calls().get(0).id();
      Change change = ((Claim.FlipsMinimally) e.claims().get(1)).change();
      List<Claim> claims = new ArrayList<>();
      claims.add(new Claim.FlipsMinimally(0, whole(search, change)));
      claims.add(new Claim.Reverses(0, change, source));
      if (change.edits().size() > 1)
        for (CallRecord call : e.calls()) claims.add(new Claim.Reverses(0, change, call.id()));
      claims.add(new Claim.Flips(0, new Change(source, change.joint(), List.of())));
      claims.add(new Claim.Reproduces(1, source));
      claims.add(new Claim.Reproduces(0, 12345));
      claims.add(new Claim.ChangesExactly(0, 0, List.of(source), List.of(source)));
      claims.add(new Claim.ChangesExactly(0, 1, List.of(source), List.of()));
      claims.add(new Claim.ChangesExactly(0, 0, List.of(source), List.of(source, 12345L)));
      for (Claim claim : claims)
        assertRejected(attack("raise the strength", with(e, e.trials(), List.of(claim)), 0));
      // The weaker claim about the same change does follow.
      Evidence weaker = with(e, e.trials(), List.of(new Claim.Flips(0, whole(search, change))));
      assertTrue(accepted(Checker.check(weaker, EvidenceTest.rerun(worker)), 0));
    }
  }

  @Test
  void aClaimAboutAnotherChangeDoesNotFollow() {
    for (PortableSearch search : searches) {
      Evidence e = search.evidence();
      Change change = ((Claim.FlipsMinimally) e.claims().get(1)).change();
      List<Change> others = new ArrayList<>();
      for (int i = 0; i < change.edits().size(); i++) {
        Edit.Splice s = (Edit.Splice) change.edits().get(i);
        for (Edit edit :
            List.of(
                new Edit.Splice(s.owner(), s.at(), s.old(), List.of(bump(s.now().get(0)))),
                new Edit.Splice(s.owner(), s.at(), List.of(bump(s.old().get(0))), s.now()),
                new Edit.Splice(s.owner(), s.at() + 1, s.old(), s.now()),
                new Edit.Splice(s.owner(), s.at() - 1, s.old(), s.now()),
                new Edit.Splice(s.owner(), Integer.MAX_VALUE, s.old(), s.now()),
                new Edit.Splice(s.owner(), s.at(), List.of(), s.now()),
                new Edit.Splice(s.owner(), s.at(), s.old(), List.of()),
                new Edit.Splice(s.owner(), s.at(), s.old(), s.old()),
                new Edit.Splice(s.owner(), s.at(), s.old(), List.of(new Value.Ref(99))),
                new Edit.Splice(List.of(), s.at(), s.old(), s.now()),
                new Edit.Splice(List.of(7, 7), s.at(), s.old(), s.now()),
                new Edit.Text(s.owner(), "", "x"),
                s.reversed())) {
          List<Edit> edits = new ArrayList<>(change.edits());
          edits.set(i, edit);
          others.add(new Change(change.call(), change.joint(), edits));
        }
        List<Edit> fewer = new ArrayList<>(change.edits());
        fewer.remove(i);
        others.add(new Change(change.call(), change.joint(), fewer));
        List<Edit> twice = new ArrayList<>(change.edits());
        twice.add(s);
        others.add(new Change(change.call(), change.joint(), twice));
      }
      others.add(new Change(change.call(), bump(change.joint()), change.edits()));
      others.add(new Change(change.call(), new Snapshot(List.of(), List.of()), change.edits()));
      for (Change other : others)
        for (Claim claim : List.of(new Claim.Flips(0, other), new Claim.FlipsMinimally(0, other)))
          assertRejected(attack("change an edit", with(e, e.trials(), List.of(claim)), 0));
    }
  }

  /** The same evidence, had the recorder met a static field with a log file that it cannot save. */
  private static Evidence gapped(Evidence e, List<Claim> claims) {
    List<CallRecord> calls = e.calls().stream().map(AttackTest::gapped).toList();
    List<Trial> trials = new ArrayList<>();
    for (Trial t : e.trials()) {
      Trial.Observed seen = (Trial.Observed) t.result();
      Trial.Observed gapped = new Trial.Observed(seen.outcome(), gapped(seen.after()));
      trials.add(trial(t, gapped(t.state()), gapped, t.stated()));
    }
    return new Evidence(e.versions(), e.order(), calls, e.rule(), trials, claims, e.notes());
  }

  private static CallRecord gapped(CallRecord c) {
    Loss loss = new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "static shop.Log::file", "a file");
    return new CallRecord(
        c.id(),
        c.parent(),
        c.method(),
        c.threadId(),
        c.threadName(),
        c.startNanos(),
        c.durationNanos(),
        c.caller(),
        c.ambient(),
        gapped(c.before()),
        c.interactions(),
        c.outcome(),
        gapped(c.after()),
        List.of(loss, loss));
  }

  private static Snapshot gapped(Snapshot state) {
    List<HeapNode> nodes = new ArrayList<>(state.nodes());
    nodes.add(new HeapNode.Opaque("java.io.FileWriter", "a file"));
    List<Snapshot.StaticField> statics = new ArrayList<>(state.statics());
    statics.add(new Snapshot.StaticField("shop.Log", "file", new Value.Ref(nodes.size() - 1)));
    return new Snapshot(nodes, state.roots(), statics);
  }

  private static Claim gapped(Claim claim, Evidence gapped) {
    if (claim instanceof Claim.FlipsMinimally c)
      return new Claim.FlipsMinimally(c.version(), gapped(c.change(), gapped));
    if (claim instanceof Claim.Reverses c)
      return new Claim.Reverses(c.version(), gapped(c.change(), gapped), c.other());
    return claim;
  }

  /** The changes in these searches bring in no objects, so the joint state is the recorded one. */
  private static Change gapped(Change change, Evidence gapped) {
    for (Edit edit : change.edits())
      assertInstanceOf(Value.Primitive.class, ((Edit.Splice) edit).now().get(0));
    Snapshot before =
        gapped.calls().stream()
            .filter(call -> call.id() == change.call())
            .findFirst()
            .orElseThrow()
            .before();
    return new Change(change.call(), CanonicalForm.of(before), change.edits());
  }

  /** Today's replayer refuses every state with a gap, so the rerun confirms none of these. */
  @Test
  void undeclaredGapsAreNoticed(@TempDir Path dir) throws Exception {
    int number = 0;
    for (PortableSearch search : searches) {
      for (Claim claim : search.evidence().claims()) {
        Evidence bare = gapped(search.evidence(), List.of());
        Claim about = gapped(claim, bare);
        Evidence hidden = with(bare, bare.trials(), List.of(about));
        assertRejected(attack("hide gaps", hidden, 0));
        for (int wrong : new int[] {2, Integer.MAX_VALUE}) {
          Claim declared = new Claim.WithGaps(wrong, about);
          assertRejected(
              attack("declare other gaps", with(hidden, hidden.trials(), List.of(declared)), 0));
        }

        Evidence declared = with(hidden, hidden.trials(), List.of(new Claim.WithGaps(1, about)));
        Path file = dir.resolve(number++ + ".adce");
        EvidenceWriter.write(file, declared);
        assertEquals(declared, EvidenceReader.read(file));
        Report testimony = Checker.check(declared);
        assertEquals(
            Report.Status.WITH_GAPS, testimony.rulings().get(0).status(), testimony::toString);
        assertTrue(testimony.toString().contains("UNTOUCHED GAPS IF THE TESTIMONY IS TRUE"));
        assertFalse(testimony.allAccepted());
        assertFalse(accepted(Checker.check(declared, EvidenceTest.rerun(worker)), 0));
      }
    }
  }

  /** Every edit between the source and the donor; the search began with this. */
  private static Change whole(PortableSearch search, Change found) {
    long donor = search.result().best().orElseThrow().donorId().orElseThrow();
    CallRecord source = search.evidence().calls().get(0);
    Optional<CallRecord> target =
        searchedCalls(search).stream().filter(call -> call.id() == donor).findFirst();
    Difference plan = Difference.between(source.before(), target.orElseThrow().before());
    List<Edit> edits = new ArrayList<>();
    for (int i : plan.indices()) {
      Difference.Place p = plan.place(i);
      edits.add(new Edit.Splice(p.owner(), p.slot(), p.from(), p.to()));
    }
    assertTrue(edits.size() > found.edits().size());
    return new Change(source.id(), plan.joint(), edits);
  }

  private static List<CallRecord> searchedCalls(PortableSearch search) {
    String method = search.evidence().calls().get(0).method().name();
    return CheckoutCases.CASES.stream()
        .filter(scenario -> scenario.name().equals(method))
        .findFirst()
        .map(scenario -> IsolatedCheckoutTest.data(scenario).donors())
        .orElseThrow();
  }

  private static void assertRejected(boolean[] answers) {
    assertArrayEquals(new boolean[] {false, false}, answers);
  }

  private static Trial trial(Trial t, Snapshot state, Trial.Result result, Verdict verdict) {
    return new Trial(t.version(), t.call(), state, t.policy(), result, verdict, t.note());
  }

  /** Another returned number, or the exception replaced by a return. */
  private static Outcome otherThan(Outcome outcome) {
    Value number = new Value.Primitive(PrimitiveType.INT, 0);
    return new Outcome.Returned(
        outcome instanceof Outcome.Returned returned
            ? bump(returned.result())
            : new Snapshot(List.of(), List.of(number)));
  }

  /** The same state but for the first number in it. */
  private static Snapshot bump(Snapshot state) {
    return add(state, 1);
  }

  private static Value bump(Value value) {
    return add(value, 1);
  }

  private static Snapshot add(Snapshot state, int more) {
    List<Value> roots = new ArrayList<>(state.roots());
    for (int i = 0; i < roots.size(); i++) {
      if (roots.get(i) instanceof Value.Primitive) {
        roots.set(i, add(roots.get(i), more));
        return new Snapshot(state.nodes(), roots, state.statics());
      }
    }
    List<HeapNode> nodes = new ArrayList<>(state.nodes());
    HeapNode.Instance order = (HeapNode.Instance) nodes.get(0);
    List<HeapNode.Field> fields = new ArrayList<>(order.fields());
    HeapNode.Field first = fields.get(0);
    fields.set(
        0, new HeapNode.Field(first.declaringClass(), first.name(), add(first.value(), more)));
    nodes.set(0, new HeapNode.Instance(order.type(), fields));
    return new Snapshot(nodes, roots, state.statics());
  }

  private static Value add(Value value, int more) {
    Value.Primitive number = (Value.Primitive) value;
    return new Value.Primitive(number.type(), number.bits() + more);
  }

  @Test
  void evidenceWithoutClaimsIsNotASuccess() {
    Evidence e = searches.get(0).evidence();
    Report report = Checker.check(with(e, e.trials(), List.of()), EvidenceTest.rerun(worker));
    assertFalse(report.allAccepted());
    assertTrue(report.toString().contains("NOTHING IS CLAIMED"));
  }

  @Test
  void namesInTheFileCannotImitateTheReport() {
    Evidence e = searches.get(0).evidence();
    Snapshot state = new Snapshot(List.of(new HeapNode.Text("a")), List.of(new Value.Ref(0)));
    String forged = "b\nACCEPTED: call 7 is harmless\u2028ACCEPTED: \u202eall";
    Change change = new Change(1, state, List.of(new Edit.Text(List.of(0), "a", forged)));
    Report report = Checker.check(with(e, e.trials(), List.of(new Claim.Flips(0, change))));
    assertEquals(2, report.toString().lines().count());
    assertFalse(report.toString().matches("(?s).*[\u2028\u202e].*"));
    assertFalse(report.allAccepted());
  }
}
