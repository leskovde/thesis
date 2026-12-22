package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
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
      Set.of(
          "ConcurrentHashMap",
          "Date",
          "Hashtable",
          "IdentityHashMap",
          "Map.of",
          "Map.of 0",
          "Path",
          "Pattern",
          "Set.of");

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
          // Other threads take from the same shelves, or add a price to the same cache, during the
          // call. Nothing else may differ.
          String shared =
              switch (scenario) {
                case WAREHOUSE -> "after/receiver.available";
                case SHOP -> "after/receiver.unitPrices";
                default -> "nothing";
              };
          assertTrue(diverged.path().startsWith(shared), diverged.path());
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
      // Holds a connection and a lambda, so every record is incomplete.
      case LIBRARY -> assertEquals(Set.of("lend NotComparable"), verdicts.keySet());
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
