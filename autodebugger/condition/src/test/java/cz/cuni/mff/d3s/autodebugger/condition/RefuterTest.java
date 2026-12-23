package cz.cuni.mff.d3s.autodebugger.condition;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.condition.Counterexample.Kind;
import cz.cuni.mff.d3s.autodebugger.condition.Refutation.Status;
import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch;
import cz.cuni.mff.d3s.autodebugger.evidence.Change;
import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Report;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.experiment.EvidenceWriter;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedReplay;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.experiment.PortableSearch;
import cz.cuni.mff.d3s.autodebugger.experiment.RefusedCondition;
import cz.cuni.mff.d3s.autodebugger.replay.CrossingPolicy;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** Real programs, real child JVMs, and conditions as an author would write them. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RefuterTest {
  private static final Refuter.Limits LIMITS = new Refuter.Limits(150, 30, 71);

  private Path directory;
  private Till till;
  private Cohort cohort;

  @BeforeAll
  void record(@TempDir Path fresh) throws Exception {
    directory = fresh;
    till = new Till(directory.resolve("program")).record(60, 1);
    cohort = Cohort.of(till.program(), till.calls);
    assertEquals(60, cohort.size());
  }

  @AfterAll
  void close() throws Exception {
    till.close();
  }

  private Refutation refute(String body) throws Exception {
    return Refuter.refute(till.program(), cohort, till.condition(body), LIMITS);
  }

  private Evidence evidence(Refutation refutation, String body) throws Exception {
    return refutation.counterexample().orElseThrow().evidence(till.program(), till.condition(body));
  }

  private Report check(Evidence evidence, String body) throws Exception {
    return Checker.check(evidence, till.program().runtime().with(till.condition(body)));
  }

  @Test
  void aRecordedCallRefutesWhatIsTooWide() throws Exception {
    Refutation result = refute(Till.CASH);
    assertEquals(Status.REFUTED, result.status());
    Counterexample found = result.counterexample().orElseThrow();
    assertEquals(Kind.TOO_WIDE, found.kind());
    assertFalse(found.created());
    assertEquals(0, result.replays());
    assertEquals(1.0, result.recorded().recall().orElseThrow());
    assertTrue(result.recorded().precision().orElseThrow() < 1);
    Path file = directory.resolve("cash.adce");
    EvidenceWriter.write(file, evidence(result, Till.CASH));
    Evidence loaded = EvidenceReader.read(file);
    assertEquals(evidence(result, Till.CASH), loaded);
    Report report = check(loaded, Till.CASH);
    assertTrue(report.allConfirmed(), report::toString);
    assertFalse(report.allAccepted(), "no proof covers the rule");
    assertTrue(report.toString().contains("too wide"));
  }

  @Test
  void theExactConditionSurvivesBothSidesOfTheBoundary() throws Exception {
    Refutation result = refute(Till.EXACT);
    assertEquals(Status.SURVIVED, result.status(), result::toString);
    Tally created = result.created();
    assertTrue(created.wrongTrue() > 20 && created.rightFalse() > 20, created::toString);
    assertEquals(result, refute(Till.EXACT));
  }

  /** Right on every recorded call, because it knows them by name. */
  @Test
  void aCreatedInputRefutesAMemory() throws Exception {
    StringBuilder names = new StringBuilder("return java.util.List.of(\"\"");
    for (Cohort.Judged judged : cohort.calls())
      if (judged.verdict() == Verdict.MISS)
        names.append(", \"cart 1.").append(judged.call().id()).append('"');
    String body = names + ").contains(cart.note);";
    Refutation result = refute(body);
    assertEquals(Status.REFUTED, result.status());
    Counterexample found = result.counterexample().orElseThrow();
    assertTrue(found.created());
    assertEquals(1, found.edits().size(), () -> found.edits().toString());
    assertTrue(result.firstAt() > 60);
    Report report = check(evidence(result, body), body);
    assertTrue(report.allConfirmed(), report::toString);
    assertTrue(report.toString().contains("may be impossible"));
  }

  @Test
  void constantsAreRefutedOrUntested() throws Exception {
    assertEquals(Kind.TOO_WIDE, refute("return true;").counterexample().orElseThrow().kind());
    assertEquals(Kind.TOO_NARROW, refute("return false;").counterexample().orElseThrow().kind());
    List<CallRecord> card = till.calls.stream().filter(c -> c.id() % 3 == 1).limit(4).toList();
    Cohort right = Cohort.of(till.program(), card);
    Refutation result =
        Refuter.refute(
            till.program(), right, till.condition("return false;"), new Refuter.Limits(0, 2, 1));
    assertEquals(Status.UNTESTED, result.status());
  }

  @Test
  void aConditionThatDoesMoreThanLookIsRefused() throws Exception {
    Map<String, String> bodies = new LinkedHashMap<>();
    bodies.put("cart.looked++; return false;", "changed the state");
    bodies.put("cart.items.remove(0); return false;", "changed the state");
    bodies.put("return Till.total(cart) > 0;", "calls the investigated method");
    bodies.put("return Till.isRound(cart);", "calls the investigated method");
    bodies.put(
        "try { return Till.isRound(cart); } catch (Throwable t) { return false; }",
        "calls the investigated method");
    bodies.put(
        "java.util.function.ToLongFunction<Cart> f = Till::total;"
            + " return f.applyAsLong(cart) > 0;",
        "calls the investigated method");
    bodies.put("return System.nanoTime() > 0;", "nanoTime");
    bodies.put("return Math.random() > 0.5;", "random");
    bodies.put("while (cart.looked == 0) {} return true;", "timeout");
    bodies.put("throw new IllegalStateException();", "IllegalStateException");
    for (var body : bodies.entrySet()) {
      var refused = assertThrows(RefusedCondition.class, () -> refute(body.getKey()));
      assertTrue(refused.toString().contains(body.getValue()), refused::toString);
    }
  }

  @Test
  void theCompilerExplainsWhatItRejects() {
    for (var source :
        Map.of(
                "class A { static boolean f(int x) { return x; } }",
                "line 1",
                "class A { static boolean f(int x) { return true; } }",
                "exactly one",
                "class A { static boolean f(shop.Till.Cart c) { return true; }"
                    + " static boolean g(shop.Till.Cart c) { return true; } }",
                "exactly one")
            .entrySet()) {
      var error =
          assertThrows(
              IllegalArgumentException.class,
              () -> ConditionCompiler.compile(source.getKey(), till.buggy, Till.TOTAL));
      assertTrue(error.toString().contains(source.getValue()), error::toString);
    }
  }

  /** It must not be able to put its own classes in the place of the program's. */
  @Test
  void aConditionCannotReplaceTheProgram() throws Exception {
    String source =
        """
        package shop;
        public final class Till {
          public static final class Cart {}
          static boolean wrong(Cart cart) { return true; }
        }
        """;
    var condition = ConditionCompiler.compile(source, till.buggy, Till.TOTAL);
    var worker = new ConditionWorker(condition, till.condition);
    CallRecord call = till.calls.get(0);
    var refused = assertThrows(RefusedCondition.class, () -> worker.ask(call, call.before()));
    assertTrue(refused.toString().contains("replaces the application class"), refused::toString);
  }

  @Test
  void forgedRefutationsAreRejected() throws Exception {
    Refutation wide = refute(Till.CASH);
    Evidence sound = evidence(wide, Till.CASH);
    Claim.Refutes claim = (Claim.Refutes) sound.claims().get(0);
    Claim.Condition pinned = claim.condition();
    assertFalse(Checker.check(sound).allConfirmed(), "testimony has no value of the condition");
    assertFalse(Checker.check(sound, till.program().runtime()).allConfirmed());
    assertFalse(check(sound, Till.EXACT).allConfirmed(), "another condition than the reader's");

    CallRecord other = other(claim.change().call());
    Trial trial = sound.trials().get(0);
    List<Evidence> forgeries = new ArrayList<>();
    // The value of the condition, alone and with a fitting verdict.
    Claim narrow = new Claim.Refutes(0, claim.change(), pinned, false);
    forgeries.add(with(sound, sound.rule(), sound.trials(), narrow));
    forgeries.add(
        with(sound, sound.rule(), List.of(trial(trial, trial.state(), Verdict.MISS)), narrow));
    for (Claim.Condition fake :
        List.of(
            new Claim.Condition(pinned.source() + " ", pinned.method(), pinned.sha256()),
            new Claim.Condition(pinned.source(), pinned.method(), "0".repeat(64)),
            new Claim.Condition(
                pinned.source(),
                new MethodRef("author.Guess", "right", pinned.method().descriptor()),
                pinned.sha256())))
      forgeries.add(
          with(
              sound,
              sound.rule(),
              sound.trials(),
              new Claim.Refutes(0, claim.change(), fake, true)));
    // The judgement, and one with a name that nobody supplied.
    forgeries.add(with(sound, new Rule.Agrees("last"), sound.trials(), claim));
    forgeries.add(with(sound, new Rule.Same(other.outcome()), sound.trials(), claim));
    // The state, in the trial, in the claim, and in both.
    forgeries.add(
        with(sound, sound.rule(), List.of(trial(trial, other.before(), Verdict.HIT)), claim));
    Change moved = PortableSearch.change(sound.calls().get(0), other.before());
    Claim elsewhere = new Claim.Refutes(0, moved, pinned, true);
    forgeries.add(with(sound, sound.rule(), sound.trials(), elsewhere));
    forgeries.add(
        with(
            sound,
            sound.rule(),
            List.of(trial, trial(trial, other.before(), Verdict.HIT)),
            elsewhere));
    forgeries.add(with(sound, sound.rule(), List.of(), claim));
    for (int i = 0; i < forgeries.size(); i++) {
      Report report = check(forgeries.get(i), Till.CASH);
      assertFalse(report.allConfirmed(), "forgery " + i + " passed: " + report);
    }
    assertTrue(check(sound, Till.CASH).allConfirmed());
  }

  /** Honest trials about the right condition. Only its value, or only the verdict, is a lie. */
  @Test
  void theExactConditionCannotBeRefuted() throws Exception {
    Evidence sound = evidence(refute(Till.CASH), Till.CASH);
    Change change = ((Claim.Refutes) sound.claims().get(0)).change();
    Claim.Condition exact = till.condition(Till.EXACT).pinned();
    for (boolean holds : List.of(true, false)) {
      Claim claim = new Claim.Refutes(0, change, exact, holds);
      Report report = check(with(sound, sound.rule(), sound.trials(), claim), Till.EXACT);
      assertFalse(report.allConfirmed(), report::toString);
    }
  }

  /** True under another judgement, so the reader has to be told which one was used. */
  @Test
  void theReportNamesTheJudgement() throws Exception {
    Evidence sound = evidence(refute(Till.CASH), Till.CASH);
    Evidence other = with(sound, new Rule.Returns(), sound.trials(), sound.claims().get(0));
    assertTrue(check(other, Till.CASH).toString().contains("Judgement: Returns"));
  }

  private CallRecord other(long id) {
    return till.calls.stream().filter(c -> c.id() != id).findFirst().orElseThrow();
  }

  private static Trial trial(Trial t, Snapshot state, Verdict verdict) {
    return new Trial(t.version(), t.call(), state, t.policy(), t.result(), verdict, t.note());
  }

  private static Evidence with(Evidence e, Rule rule, List<Trial> trials, Claim claim) {
    return new Evidence(
        e.versions(), e.order(), e.calls(), rule, trials, List.of(claim), e.notes());
  }

  @Test
  void heldOutCallsOnlyScore() throws Exception {
    Path development = directory.resolve("development.adbg");
    Path file = directory.resolve("held-out.adbg");
    write(development, till.calls);
    try (Till later = new Till(directory.resolve("later")).record(60, 2)) {
      List<CallRecord> calls = new ArrayList<>(later.calls);
      calls.add(later.record(true, "cart 1.0", cents(till.calls.get(0))));
      write(file, calls);
    }
    assertThrows(IllegalArgumentException.class, () -> HeldOut.open(file, file));
    var conditions = List.of(till.condition(Till.CASH), till.condition(Till.EXACT));
    var scores = HeldOut.open(file, development).score(till.program(), cohort, conditions);
    for (HeldOut.Score score : scores) {
      assertEquals(1, score.alreadySeen());
      assertEquals(1.0, score.tally().recall().orElseThrow());
    }
    assertTrue(scores.get(0).tally().precision().orElseThrow() < 1);
    assertEquals(1.0, scores.get(1).tally().precision().orElseThrow());
    // A copy of the development calls under another name holds nothing out.
    Path copy = Files.copy(development, directory.resolve("copy.adbg"));
    var none = HeldOut.open(copy, development).score(till.program(), cohort, conditions).get(0);
    assertEquals(new HeldOut.Score(Tally.EMPTY, 60), none);
  }

  private static int[] cents(CallRecord call) {
    return call.before().nodes().stream()
        .filter(n -> n.type().equals("shop.Till$Item"))
        .mapToInt(n -> (int) ((Value.Primitive) Snapshot.references(n).get(0)).bits())
        .toArray();
  }

  private static void write(Path file, List<CallRecord> calls) {
    try (var sink = TraceFile.create(file)) {
      for (CallRecord call : calls) sink.accept(new TraceEvent.CallRecorded(call));
    }
  }

  /** Found in the invoice study: a list with a wrong size made both versions crash alike. */
  @Test
  void listsStayWholeAndACommonCrashIsNotAgreement() throws Exception {
    Program program = till.program();
    var replay = new IsolatedReplay(program.worker(), CrossingPolicy.STRICT);
    int lists = 0;
    for (CallRecord source : cohort.with(Verdict.MISS)) {
      // Lists of one length differ in their items only, and could not come apart.
      List<CallRecord> otherLength =
          till.calls.stream().filter(c -> cents(c).length != cents(source).length).toList();
      for (List<CallRecord> donors : List.of(till.calls, otherLength)) {
        for (var mode : ContrastSearch.Mode.values()) {
          var limits = new ContrastSearch.Limits(25, 8, Long.MAX_VALUE, 71, mode);
          PortableSearch search =
              PortableSearch.run(
                  "buggy",
                  source,
                  donors,
                  (Rule.External) program.rule(),
                  replay,
                  program.runtime(),
                  limits);
          for (Trial trial : search.evidence().trials()) {
            if (!(trial.result() instanceof Trial.Observed seen)) continue;
            assertWhole(trial.state());
            lists++;
            assertInstanceOf(Outcome.Returned.class, seen.outcome());
          }
          assertTrue(Checker.check(search.evidence(), program.runtime()).allAccepted());
        }
      }
    }
    assertTrue(lists > 30, "" + lists);
    CallRecord call = till.calls.get(0);
    Snapshot broken = withoutItems(call.before());
    Trial.Observed crash = (Trial.Observed) program.run(call, broken);
    assertInstanceOf(Outcome.Threw.class, crash.outcome());
    assertEquals(Verdict.NOT_COMPARABLE, program.judge(call, broken, crash));
  }

  /** Judged by an outcome class, because a reference that meets a gap gives no verdict. */
  @Test
  void aConditionIsAskedAboutCallsWithGaps() throws Exception {
    try (Till shop = new Till(directory.resolve("clerk"))) {
      shop.record(12, 3);
      CallRecord gap = shop.recordWithClerk(true, "cash", 150, 250);
      var expected = new Rule.Same(gap.outcome());
      Program program = new Program("buggy", expected, shop.program().runtime());
      Cohort mixed = Cohort.of(program, shop.calls);
      assertEquals(0, mixed.notComparable());

      var name = shop.condition("return !cart.note.equals(\"other\");");
      Cohort only = Cohort.of(program, List.of(gap));
      Refutation refuted = Refuter.refute(program, only, name, LIMITS);
      assertEquals(Kind.TOO_WIDE, refuted.counterexample().orElseThrow().kind());
      Evidence evidence = refuted.counterexample().orElseThrow().evidence(program, name);
      assertInstanceOf(Claim.WithGaps.class, evidence.claims().get(0));
      Path file = directory.resolve("gap.adce");
      EvidenceWriter.write(file, evidence);
      assertEquals(evidence, EvidenceReader.read(file));
      Report report = Checker.check(evidence, program.runtime().with(name));
      assertTrue(report.allConfirmed(), report::toString);
      assertFalse(Checker.check(evidence).allConfirmed());
      Claim silent = ((Claim.WithGaps) evidence.claims().get(0)).claim();
      Evidence hidden = with(evidence, evidence.rule(), evidence.trials(), silent);
      assertFalse(Checker.check(hidden, program.runtime().with(name)).allConfirmed());

      // Reading the gap gives no value, which is counted and never an agreement.
      var reader =
          shop.condition(
              "if (cart.clerk == null) return true;"
                  + " try { return cart.clerk.hashCode() == 0; }"
                  + " catch (Throwable error) { return false; }");
      Refutation some = Refuter.refute(program, mixed, reader, LIMITS);
      assertEquals(1, some.recorded().rightNoValue());
      assertThrows(RefusedCondition.class, () -> Refuter.refute(program, only, reader, LIMITS));
    }
  }

  private static void assertWhole(Snapshot state) {
    for (HeapNode node : state.nodes()) {
      if (!node.type().equals("java.util.ArrayList")) continue;
      int size = 0;
      List<Value> elements = List.of();
      for (HeapNode.Field field : ((HeapNode.Instance) node).fields()) {
        if (field.name().equals("size")) size = (int) ((Value.Primitive) field.value()).bits();
        if (field.name().equals("elementData"))
          elements = Snapshot.references(state.nodes().get(((Value.Ref) field.value()).node()));
      }
      for (int i = 0; i < elements.size(); i++)
        assertEquals(i < size, elements.get(i) instanceof Value.Ref, state::toString);
    }
  }

  private static Snapshot withoutItems(Snapshot state) {
    List<HeapNode> nodes = new ArrayList<>(state.nodes());
    int cart = ((Value.Ref) state.roots().get(1)).node();
    HeapNode.Instance object = (HeapNode.Instance) nodes.get(cart);
    List<HeapNode.Field> fields =
        object.fields().stream()
            .map(
                f ->
                    f.name().equals("items")
                        ? new HeapNode.Field(f.declaringClass(), f.name(), new Value.Null())
                        : f)
            .toList();
    nodes.set(cart, new HeapNode.Instance(object.type(), fields));
    return new Snapshot(nodes, state.roots(), state.statics());
  }
}
