package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.replay.Gap;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.replay.Verdict;
import cz.cuni.mff.d3s.autodebugger.scenarios.GroundTruthCall;
import cz.cuni.mff.d3s.autodebugger.scenarios.Launch;
import cz.cuni.mff.d3s.autodebugger.scenarios.RecordingText;
import cz.cuni.mff.d3s.autodebugger.scenarios.RunningTarget;
import cz.cuni.mff.d3s.autodebugger.scenarios.Scenario;
import cz.cuni.mff.d3s.autodebugger.scenarios.Variant;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Attach, record, detach, replay. The replayer rebuilds the state before, copies it with its own
 * capture and requires it to be equal, then does the same with the state after and the outcome. So
 * {@code Reproduced} also says that both captures agree on every node.
 */
@Timeout(300)
class ReplayTest {
  private static final Budgets AMPLE = new Budgets(20_000, 1_000_000, 100_000);

  /** The replayer cannot restore these yet, and must say so. The reasons are in the README. */
  private static final Set<String> UNRESTORABLE =
      Set.of("Date", "Hashtable", "IdentityHashMap", "Map.of", "Path", "Pattern", "Set.of");

  /** Replaced by JUnit before each test. */
  @TempDir Path folder = Path.of("");

  @Test
  void everyKindOfObjectMeansTheSameToTheReplayer() throws Exception {
    List<CallRecord> calls =
        record(
            "demo.target.Kinds",
            "go",
            "demo.target.Kinds#use",
            "demo.target.Kinds#clock",
            "demo.target.Kinds#change",
            "demo.target.Kinds$Fragile#<init>");
    List<String> wrong = new ArrayList<>();
    int reproduced = 0;
    try (Replayer replayer = replayer(List.of(Path.of(Target.classes())))) {
      for (CallRecord call : calls) {
        assertTrue(call.isComplete(), () -> call.losses().toString());
        Verdict verdict = replayer.replay(call);
        String kind = call.method().name();
        if (kind.equals("use")) {
          kind = View.root(call.before(), 1).text();
        }
        if (verdict instanceof Verdict.Reproduced) {
          reproduced++;
        } else if (!UNRESTORABLE.contains(kind) || verdict instanceof Verdict.Diverged) {
          wrong.add(kind + ": " + verdict);
        }
      }
    }
    assertEquals(List.of(), wrong);
    System.out.println("kinds: " + reproduced + " of " + calls.size() + " calls reproduced");
    assertTrue(reproduced >= calls.size() - UNRESTORABLE.size(), "" + reproduced);
  }

  /** What the user does after a replay that touched a static field which is not in the record. */
  @Test
  void aRequestedStaticFieldMakesTheNextCallReplay() throws Exception {
    String rates = "demo.target.Rates";
    Path trace = folder.resolve("trace.adbg");
    try (Target target = Target.start(Target.java(21), List.of(), folder, "", rates)) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  RecorderEndToEndTest.patterns(rates + "#price", rates + "#late"),
                  AMPLE,
                  List.of(ExtraStatic.parse(rates + "#late+" + rates + "$Late.uses"))));
      assertEquals("121", target.ask("price"));
      ExtraStatic percent = ExtraStatic.parse(rates + "#pr*+" + rates + "$Tax.percent");
      for (String impossible : List.of(rates + "$Tax.absent", "java.lang.Integer.digits")) {
        ExtraStatic wrong = ExtraStatic.parse(rates + "#price+" + impossible);
        assertThrows(IOException.class, () -> session.captureStatics(List.of(percent, wrong)));
      }
      assertEquals("121", target.ask("price"));
      ExtraStatic tally = ExtraStatic.parse(rates + "#price(I)I+" + rates + "$Tax.tally");
      ExtraStatic late = ExtraStatic.parse(rates + "#price+" + rates + "$Late.uses");
      assertEquals(List.of(late), session.captureStatics(List.of(percent, tally, late)));
      assertEquals("121", target.ask("price"));
      assertEquals("101", target.ask("late"));
      assertEquals("102", target.ask("late"));
      // Requests outlive the probe.
      session.remove(RecorderEndToEndTest.patterns(rates + "#price"));
      session.install(RecorderEndToEndTest.patterns(rates + "#price"));
      assertEquals("121", target.ask("price"));
      assertEquals(0, session.detach().droppedCalls());
    }
    List<TraceEvent> events = RecorderEndToEndTest.read(trace);
    List<CallRecord> calls = RecorderEndToEndTest.calls(events);
    assertEquals(
        List.of(
            "price []",
            "price []",
            "price [percent, tally]",
            "late []",
            "late [uses]",
            "price [percent, tally, uses]"),
        calls.stream()
            .map(
                call ->
                    call.method().name()
                        + " "
                        + call.before().statics().stream()
                            .map(Snapshot.StaticField::name)
                            .sorted()
                            .toList())
            .toList());
    assertEquals(21, View.ofStatic(calls.get(2).before(), rates + "$Tax", "percent").bits());
    View counted = View.ofStatic(calls.get(2).after(), rates + "$Tax", "tally");
    assertEquals(3, counted.field("calls").bits());
    List<String> missing =
        events.stream()
            .filter(TraceEvent.ProbeFailed.class::isInstance)
            .map(event -> ((TraceEvent.ProbeFailed) event))
            .map(event -> event.method().name() + ": " + event.reason())
            .toList();
    assertEquals(2, missing.size(), missing::toString);
    for (String name : List.of("late", "price")) {
      String start = name + ": calls lack static " + rates + "$Late.uses: ";
      assertTrue(missing.stream().anyMatch(each -> each.startsWith(start)), missing::toString);
    }
    try (Replayer replayer = replayer(List.of(Path.of(Target.classes())))) {
      // The program had changed the rate, and a fresh copy of the class starts with the old one.
      // The verdict names the field in the words of the request.
      assertEquals(rates + "$Tax.tally", missingStatic(replayer.replay(calls.get(0))));
      // Nothing repairs the call that initialised the class: there was no value before.
      assertTrue(replayer.replay(calls.get(3)) instanceof Verdict.NotComparable);
      for (int index : List.of(2, 4, 5)) {
        Verdict verdict = replayer.replay(calls.get(index));
        assertTrue(verdict instanceof Verdict.Reproduced, index + " " + verdict);
      }
    }
  }

  private static String missingStatic(Verdict verdict) {
    Gap gap = ((Verdict.NotComparable) verdict).gap().orElseThrow();
    Gap.MissingStatic missing = (Gap.MissingStatic) gap;
    return missing.declaringClass() + "." + missing.name();
  }

  @Test
  void callsOfALongRunningProgramReplay() throws Exception {
    List<CallRecord> calls =
        record("demo.target.Main", "laps 10", "demo.target.Account*#*", "demo.target.Work#*");
    Map<String, Integer> reproduced = new TreeMap<>();
    try (Replayer replayer = replayer(List.of(Path.of(Target.classes())))) {
      for (CallRecord call : calls) {
        Verdict verdict = replayer.replay(call);
        if (verdict instanceof Verdict.Reproduced) {
          reproduced.merge(call.method().className() + "#" + call.method().name(), 1, Integer::sum);
        } else if (verdict instanceof Verdict.Diverged) {
          // Run by new Savings(..): replay constructs a plain Account, which is something else.
          assertTrue(call.method().isConstructor(), () -> call.method() + " " + verdict);
          assertEquals(Truth.ACCOUNT, call.method().className());
          assertTrue(!isOwnReceiver(call), () -> "" + verdict);
        }
      }
    }
    System.out.println("program: reproduced " + reproduced + " of " + calls.size());
    assertEquals(
        Set.of(
            Truth.ACCOUNT + "#<init>",
            Truth.ACCOUNT + "#balance",
            Truth.ACCOUNT + "#owner",
            Truth.ACCOUNT + "#withdraw",
            Truth.SAVINGS + "#<init>",
            Truth.SAVINGS + "#bonus",
            Truth.SAVINGS + "#check",
            Truth.WORK + "#factorial",
            Truth.WORK + "#mix"),
        reproduced.keySet());
  }

  private static boolean isOwnReceiver(CallRecord call) {
    Value receiver = call.after().roots().get(0);
    return receiver instanceof Value.Ref ref
        && call.after().nodes().get(ref.node()).type().equals(call.method().className());
  }

  @ParameterizedTest
  @EnumSource(Scenario.class)
  void recordingsOfRealisticProgramsEqualTheTruthAndReplay(Scenario scenario) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    SessionSummary summary;
    List<GroundTruthCall> truth;
    List<Path> classPath;
    try (RunningTarget target = Launch.of(scenario, Variant.BUGGY).start()) {
      target.run(50);
      List<GroundTruthCall> earlier = target.groundTruth();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  earlier.stream()
                      .map(GroundTruthCall::method)
                      .distinct()
                      .map(m -> m.className() + "#" + m.name() + m.descriptor())
                      .map(MethodPattern::parse)
                      .toList(),
                  AMPLE));
      assertEquals(List.of(), session.started().failed());
      target.run(100);
      summary = session.detach();
      List<GroundTruthCall> all = target.groundTruth();
      truth = all.subList(earlier.size(), all.size());
      target.run(20);
      classPath = target.classPath();
    }
    assertEquals(truth.size(), summary.recordedCalls() + summary.droppedCalls());
    // Usually nothing is dropped; a busy machine may fall behind.
    assertTrue(summary.droppedCalls() * 4 < truth.size(), summary::toString);

    List<String> unexplained = new ArrayList<>(truth.stream().map(ReplayTest::text).toList());
    Map<String, Integer> verdicts = new TreeMap<>();
    // One record at a time, because a snapshot can have 20,000 objects.
    try (Replayer replayer = replayer(classPath);
        Stream<TraceEvent> events = TraceFile.open(trace).events()) {
      for (TraceEvent event : (Iterable<TraceEvent>) events::iterator) {
        if (!(event instanceof TraceEvent.CallRecorded recorded)) {
          continue;
        }
        CallRecord call = recorded.call();
        String text = text(RecordingText.of(call, 0));
        assertTrue(unexplained.remove(text), () -> "not in the program's own log: " + text);
        Verdict verdict = replayer.replay(call);
        if (verdict instanceof Verdict.Reproduced reproduced) {
          assertEquals(!call.isComplete(), reproduced.gaps().count() > 0, () -> "" + verdict);
        }
        verdicts.merge(
            call.method().name() + " " + verdict.getClass().getSimpleName(), 1, Integer::sum);
        if (verdict instanceof Verdict.Diverged diverged) {
          // Other threads can change the stock or price cache and advance the shared journal
          // sequence during a call.
          String path = diverged.path();
          boolean shared =
              switch (scenario) {
                case WAREHOUSE ->
                    path.startsWith("after/receiver.available")
                        || path.equals("after/receiver.stock.val$journal.sequence.value");
                case SHOP ->
                    path.startsWith("after/receiver.unitPrices")
                        || path.equals("after/receiver.engine.arg$1.sequence.value");
                default -> false;
              };
          assertTrue(shared, path);
        }
      }
    }
    assertEquals(summary.droppedCalls(), unexplained.size());
    System.out.println(scenario + ": " + verdicts + ", dropped " + summary.droppedCalls());
    switch (scenario) {
      case BILLING ->
          assertEquals(Set.of("parse Reproduced", "totals Reproduced"), verdicts.keySet());
      case SHOP -> assertTrue(verdicts.containsKey("unitCents Reproduced"), "" + verdicts);
      case WAREHOUSE -> assertTrue(verdicts.containsKey("reserve Reproduced"), "" + verdicts);
      // Everything it learns from the database comes from the numbered objects on the tape.
      case LIBRARY -> assertEquals(Set.of("lend Reproduced"), verdicts.keySet());
    }
  }

  private static String text(GroundTruthCall call) {
    return call.withoutScheduling();
  }

  private static Replayer replayer(List<Path> classPath) {
    return new Replayer(classPath, Duration.ofSeconds(10));
  }

  private List<CallRecord> record(String program, String command, String... probes)
      throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target =
        Target.start(Target.java(21), List.of(), folder, "", program, "" + folder)) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(trace, RecorderEndToEndTest.patterns(probes), AMPLE));
      target.ask(command);
      assertEquals(0, session.detach().droppedCalls());
    }
    return RecorderEndToEndTest.calls(RecorderEndToEndTest.read(trace)).stream()
        .filter(call -> !(call.outcome() instanceof Outcome.Unfinished))
        .toList();
  }
}
