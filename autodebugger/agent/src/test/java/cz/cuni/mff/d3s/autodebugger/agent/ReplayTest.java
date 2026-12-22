package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.replay.Verdict;
import cz.cuni.mff.d3s.autodebugger.scenarios.GroundTruthCall;
import cz.cuni.mff.d3s.autodebugger.scenarios.Launch;
import cz.cuni.mff.d3s.autodebugger.scenarios.RunningTarget;
import cz.cuni.mff.d3s.autodebugger.scenarios.Scenario;
import cz.cuni.mff.d3s.autodebugger.scenarios.Variant;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The state that the agent copies must mean the same to the replayer. */
class ReplayTest {
  private static final Budgets AMPLE = new Budgets(20_000, 1_000_000, 100_000);

  /** Replaced by JUnit before each test. */
  @TempDir Path folder = Path.of("");

  @Test
  void ownProgram() throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target =
        Target.start(Target.java(21), List.of(), folder, "", "demo.target.Main", "" + folder)) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  RecorderEndToEndTest.patterns("demo.target.Account*#*", "demo.target.Work#*"),
                  AMPLE));
      target.laps(10);
      System.out.println(session.detach());
    }
    report("own", trace, List.of(Path.of(Target.classes())));
  }

  @ParameterizedTest
  @EnumSource(Scenario.class)
  void scenario(Scenario scenario) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    List<Path> classPath;
    try (RunningTarget target = Launch.of(scenario, Variant.BUGGY).start()) {
      target.run(20);
      List<String> methods =
          target.groundTruth().stream()
              .map(GroundTruthCall::method)
              .map(m -> m.className() + "#" + m.name() + m.descriptor())
              .distinct()
              .toList();
      System.out.println(scenario + " " + methods);
      classPath = target.classPath();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace, RecorderEndToEndTest.patterns(methods.toArray(new String[0])), AMPLE));
      target.run(100);
      System.out.println(scenario + " " + session.detach());
    }
    report(scenario.name(), trace, classPath);
  }

  private static void report(String name, Path trace, List<Path> classPath) {
    List<CallRecord> calls = RecorderEndToEndTest.calls(RecorderEndToEndTest.read(trace));
    Map<String, Integer> verdicts = new TreeMap<>();
    try (Replayer replayer = new Replayer(classPath, Duration.ofSeconds(10))) {
      for (CallRecord call : calls.stream().limit(300).toList()) {
        Verdict verdict = replayer.replay(call);
        String losses =
            call.losses().stream()
                .map(l -> l.where() + ":" + l.detail())
                .limit(3)
                .collect(Collectors.joining(","));
        String text = verdict.toString().replaceAll("[0-9a-f]{6,}|\\d{3,}", "N") + " " + losses;
        verdicts.merge(
            name
                + " "
                + call.method().name()
                + " "
                + text.substring(0, Math.min(400, text.length())),
            1,
            Integer::sum);
      }
    }
    verdicts.forEach((k, v) -> System.out.println("VERDICT " + v + " " + k));
  }
}
