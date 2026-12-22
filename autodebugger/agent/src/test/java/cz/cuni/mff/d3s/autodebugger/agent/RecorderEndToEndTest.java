package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Launcher;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Records real programs in other JVMs and compares the trace with their own logs. */
@Timeout(300)
class RecorderEndToEndTest {
  private static final String BENCH = "demo.target.Bench";
  private static final Budgets AMPLE = new Budgets(20_000, 1_000_000, 100_000);

  /** Makes the JVM verify JDK classes too, which it normally trusts. */
  private static final List<String> VERIFY_ALL =
      List.of("-XX:+UnlockDiagnosticVMOptions", "-XX:+BytecodeVerificationLocal");

  /** Replaced by JUnit before each test. */
  @TempDir Path folder = Path.of("");

  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void traceEqualsTheProgramsOwnLog(int version) throws Exception {
    Path java = Target.java(version);
    assumeTrue(Files.exists(java), "JDK " + version + " is not installed");
    String[] classes = {
      Truth.ACCOUNT,
      Truth.SAVINGS,
      Truth.WORK,
      "java.nio.file.Files",
      "java.util.Date",
      "java.io.FileInputStream"
    };
    Path trace = folder.resolve("trace.adbg");
    int[] end;
    SessionSummary summary;
    Map<String, int[]> firstLap = new HashMap<>();
    Map<String, int[]> lastLap = new HashMap<>();
    try (Target target =
        Target.start(java, VERIFY_ALL, folder, "", "demo.target.Main", folder.toString())) {
      assertEquals("ready " + target.pid(), target.readLine());
      Map<String, String> original = target.witness(folder, classes);
      for (String name : List.of(Truth.ACCOUNT, Truth.SAVINGS, Truth.WORK)) {
        assertEquals(Target.compiled(name), original.get(name));
      }

      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace, patterns(Truth.ACCOUNT + "*#<init>", Truth.ACCOUNT + "#withdraw"), AMPLE));
      assertEquals(4, session.started().installed().size(), session.started().toString());
      int[] mark = target.laps(1);
      for (String method : List.of("account", "savings", "savings2", "withdraw")) {
        firstLap.put(method, mark);
      }
      target.laps(60);

      // Move a probe, and install a pattern.
      lastLap.put("withdraw", target.laps(1));
      assertEquals(1, session.remove(patterns(Truth.ACCOUNT + "#withdraw")).size());
      ProbeReport moved =
          session.install(patterns(Truth.WORK + "#*", "demo.target.Main#untouched"));
      assertEquals(List.of(), moved.failed());
      mark = target.laps(1);
      for (String method : List.of("mix", "factorial", "inspect", "statics", "outside")) {
        firstLap.put(method, mark);
      }
      target.laps(60);
      Map<String, String> during = target.witness(folder, classes);
      assertTrue(during.values().stream().allMatch(v -> v.startsWith("instrumented")), "" + during);

      end = target.laps(1);
      summary = session.detach();
      long size = Files.size(trace);
      assertEquals(List.of(), summary.notRestored());
      assertEquals(original, target.witness(folder, classes), "original bytecode is back");
      target.laps(60);
      assertEquals(size, Files.size(trace), "nothing is recorded after detaching");
      assertEquals("violation none", target.ask("stop"));
      target.awaitExit();
    }

    List<TraceEvent> events = read(trace);
    assertEquals(
        new TraceEvent.SessionEnded(summary.recordedCalls(), 0), events.get(events.size() - 1));
    List<CallRecord> calls = calls(events);
    assertEquals(summary.recordedCalls(), calls.size());
    assertEquals(
        List.of(), events.stream().filter(TraceEvent.ProbeFailed.class::isInstance).toList());

    int compared = 0;
    int unfinished = 0;
    for (int worker = 0; worker < end.length; worker++) {
      Map<String, NavigableMap<Integer, List<String>>> recorded = new HashMap<>();
      String thread = "worker-" + worker;
      for (CallRecord call : calls) {
        if (call.outcome() instanceof Outcome.Unfinished) {
          // Under way when the session ended: declared, and only possible in the last laps.
          assertFalse(call.isComplete());
          unfinished++;
        } else if (call.threadName().equals(thread)) {
          int lap = Math.abs((int) View.root(call.before(), 1).bits());
          if (call.parent().isEmpty() && !call.caller().className().equals("demo.target.Main")) {
            // Its caller had begun before the probes were there; that lap was only half seen.
            assertTrue(
                lap
                    <= Math.max(
                        present(firstLap.get("account"))[worker],
                        present(firstLap.get("mix"))[worker]));
            continue;
          }
          checkSurroundings(call, lap <= present(firstLap.get("mix"))[worker]);
          add(recorded, Truth.line(call));
        }
      }
      Map<String, NavigableMap<Integer, List<String>>> truth = new HashMap<>();
      for (String line : Files.readAllLines(folder.resolve("truth-" + worker + ".log"))) {
        add(truth, line);
      }
      assertEquals(firstLap.keySet(), recorded.keySet());
      for (String method : recorded.keySet()) {
        NavigableMap<Integer, List<String>> laps = present(recorded.get(method));
        NavigableMap<Integer, List<String>> expected = present(truth.get(method));
        // Everything between two moments known to lie inside the recording must be there. The laps
        // under way when the probe came or went may be missing in part.
        int from = present(firstLap.get(method))[worker] + 1;
        int to = present(lastLap.getOrDefault(method, end))[worker] - 1;
        assertTrue(to - from >= 50, method + " " + from + ".." + to);
        assertEquals(expected.subMap(from, to + 1), laps.subMap(from, to + 1), method);
        for (Map.Entry<Integer, List<String>> lap : laps.entrySet()) {
          assertTrue(present(expected.get(lap.getKey())).containsAll(lap.getValue()), method);
          compared += lap.getValue().size();
        }
        int lateLaps =
            laps.tailMap(present(lastLap.getOrDefault(method, end))[worker] + 200).size();
        assertEquals(0, lateLaps, method);
      }
    }
    // A recursion counts once per level.
    assertTrue(unfinished <= 5 * end.length * end.length, "" + unfinished);
    checkFactorials(calls);
    System.out.println("JDK " + version + ": " + compared + " calls equal the log");
    assertTrue(compared > 1_000);
  }

  private static void checkSurroundings(CallRecord call, boolean mayPrecedeProbe) {
    assertEquals("cs-CZ", call.ambient().locale());
    assertEquals("test", call.ambient().properties().get("shop.mode"));
    if (call.parent().isEmpty()) {
      assertEquals("demo.target.Main", call.caller().className());
      if (call.caller().line() < 0) {
        // The JVM forgets the lines of a method that was running when its class was changed.
        assertTrue(mayPrecedeProbe);
      } else {
        assertEquals("Main.java", call.caller().file());
        assertTrue(call.caller().line() > 0);
      }
    }
    assertTrue(call.isComplete(), call::toString);
  }

  /** Each recursion is a chain of five calls, each the parent of the next. */
  private static void checkFactorials(List<CallRecord> calls) {
    Map<Long, CallRecord> byId = new HashMap<>();
    calls.forEach(call -> assertEquals(null, byId.put(call.id(), call)));
    int complete = 0;
    for (CallRecord call : calls) {
      if (call.method().name().equals("factorial") && View.root(call.before(), 2).bits() == 1) {
        CallRecord at = call;
        for (int n = 2; n <= 5 && at.parent().isPresent(); n++) {
          at = present(byId.get(at.parent().getAsLong()));
          assertEquals(n, View.root(at.before(), 2).bits());
        }
        complete += at.parent().isEmpty() ? 1 : 0;
      }
    }
    assertTrue(complete > 150, "" + complete);
  }

  @Test
  void budgetsAreDeclaredAndAKilledTargetLeavesAReadableTrace() throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target = main()) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  patterns(
                      Truth.WORK + "#mix",
                      Truth.WORK + "#inspect",
                      Truth.WORK + "#absent",
                      "java.lang.String#length",
                      "java.util.zip.CRC32#update(I)V",
                      "java.util.zip.CRC32#updateBytes0",
                      "demo.target.NeverLoaded#run"),
                  new Budgets(5, 20, 10)));
      assertEquals(
          List.of("demo.target.NeverLoaded#run"),
          session.started().waiting().stream()
              .map(MethodPattern::toString)
              .filter(p -> p.startsWith("demo"))
              .toList());
      target.laps(300);
      SessionSummary summary = session.detach();
      List<TraceEvent> events = read(trace);
      List<CallRecord> calls = calls(events);
      long dropped = 0;
      for (TraceEvent event : events) {
        dropped += event instanceof TraceEvent.CallsDropped gone ? gone.count() : 0;
      }
      assertTrue(dropped > 100, "" + dropped);
      assertEquals(
          new SessionSummary(calls.size(), dropped, summary.restoredClasses(), List.of()), summary);
      assertTrue(
          calls.stream()
              .filter(call -> call.method().name().equals("inspect"))
              .allMatch(call -> !call.isComplete() && !call.before().isComplete()));
      List<String> failed =
          events.stream()
              .filter(TraceEvent.ProbeFailed.class::isInstance)
              .map(e -> ((TraceEvent.ProbeFailed) e).method().toString())
              .toList();
      for (String expected :
          List.of(
              Truth.WORK + "#absent(*)",
              "java.lang.String#length(*)",
              "demo.target.NeverLoaded#run(*)")) {
        assertTrue(failed.contains(expected), expected + " in " + failed);
      }

      // A second session in the same JVM, whose target is killed.
      Path second = folder.resolve("second.adbg");
      RecordingSession again =
          Recorder.attach(
              target.pid(), new RecorderConfig(second, patterns(Truth.WORK + "#mix"), AMPLE));
      IOException refused =
          assertThrows(
              IOException.class,
              () ->
                  Recorder.attach(
                      target.pid(),
                      new RecorderConfig(folder.resolve("third.adbg"), List.of(), AMPLE)));
      assertTrue(refused.toString().contains("another recording session"), refused.toString());
      target.laps(300);
      target.kill();
      assertThrows(IOException.class, again::detach);
      List<TraceEvent> cut = read(second);
      assertTrue(calls(cut).size() > 100);
      assertFalse(cut.get(cut.size() - 1) instanceof TraceEvent.SessionEnded);
    }
  }

  @Test
  void targetDetachesByItselfWhenTheClientIsGone() throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target = main()) {
      target.readLine();
      Map<String, String> original = target.witness(folder, Truth.WORK);
      Recorder.attach(target.pid(), new RecorderConfig(trace, patterns(Truth.WORK + "#mix"), AMPLE))
          .close();
      List<TraceEvent> events;
      do {
        target.laps(5);
        events = read(trace);
      } while (!(events.get(events.size() - 1) instanceof TraceEvent.SessionEnded));
      assertEquals(original, target.witness(folder, Truth.WORK));
    }
  }

  @Test
  void commandLineClientRecordsMovesAndDetaches() throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target = Target.start(Target.java(21), List.of(), folder, "", BENCH);
        Target client =
            Target.start(
                Target.java(21),
                List.of(),
                Files.createDirectory(folder.resolve("client")),
                ":" + AgentJar.locate(),
                Launcher.class.getName(),
                "" + target.pid(),
                "" + trace,
                "--rate",
                "1000000",
                BENCH + "$Counter#add")) {
      target.readLine();
      assertEquals("recording " + BENCH + "$Counter#add(I)I", client.readLine());
      target.ask("small 2");
      assertEquals(
          "removed " + BENCH + "$Counter#add(I)I", client.ask("remove " + BENCH + "$Counter#add"));
      target.ask("small 2");
      assertEquals(
          "recording " + BENCH + "#sum(Ljava/util/List;)J", client.ask("add " + BENCH + "#sum"));
      assertEquals(
          "the recorder reported: java.lang.IllegalArgumentException: "
              + BENCH
              + " has no static field nothing",
          client.ask("static " + BENCH + "#sum+" + BENCH + ".nothing"));
      assertEquals(
          "capturing " + BENCH + "#sum+" + BENCH + ".BATCH",
          client.ask("static " + BENCH + "#sum+" + BENCH + ".BATCH"));
      target.ask("medium 1");
      assertTrue(client.ask("detach").startsWith("detached: 150 recorded, 0 dropped, "));
      client.awaitExit();
      target.ask("medium 1");
    }
    List<CallRecord> calls = calls(read(trace));
    assertEquals(150, calls.size());
    assertEquals(50, View.ofStatic(calls.get(149).before(), BENCH, "BATCH").bits());
  }

  @Test
  void fullDiskEndsTheRecordingButNotTheProgram() throws Exception {
    // The target may not write files over 200 blocks, which fails like a full disk.
    Path java = folder.resolve("java");
    Files.writeString(java, "#!/bin/sh\nulimit -f 200\nexec " + Target.java(21) + " \"$@\"\n");
    assertTrue(java.toFile().setExecutable(true));
    Path trace = folder.resolve("trace.adbg");
    try (Target target = Target.start(java, List.of(), folder, "", BENCH)) {
      target.readLine();
      Map<String, String> original = target.witness(folder, BENCH + "$Counter");
      RecordingSession session =
          Recorder.attach(
              target.pid(), new RecorderConfig(trace, patterns(BENCH + "$Counter#add"), AMPLE));
      target.ask("small 20");
      SessionSummary summary = session.detach();
      assertTrue(summary.notRestored().toString().contains("trace is incomplete"), "" + summary);
      assertEquals(original, target.witness(folder, BENCH + "$Counter"));
      target.ask("small 2");
    }
    List<TraceEvent> events = read(trace);
    assertTrue(calls(events).size() > 10);
    assertFalse(events.get(events.size() - 1) instanceof TraceEvent.SessionEnded);
  }

  @Test
  void javaagentRecordsFromTheStartToTheExit() throws Exception {
    Path trace = folder.resolve("trace.adbg");
    String option =
        "-javaagent:"
            + AgentJar.locate()
            + "=rate=1000000,queue=100000,trace="
            + trace
            + ",probe=demo.target.Account#withdraw,static=demo.target.Account#*+"
            + "demo.target.Main.violation";
    try (Target target =
        Target.start(
            Target.java(21), List.of(option), folder, "", "demo.target.Main", "" + folder)) {
      target.readLine();
      target.laps(30);
      target.ask("stop");
      target.awaitExit();
      assertFalse(target.errors().contains("[auto-debugger]"), target.errors());
    }
    List<TraceEvent> events = read(trace);
    List<CallRecord> calls = calls(events);
    assertEquals(new TraceEvent.SessionEnded(calls.size(), 0), events.get(events.size() - 1));
    // Asked for before the class was loaded.
    assertTrue(
        calls.stream()
            .allMatch(
                call ->
                    View.ofStatic(call.before(), "demo.target.Main", "violation")
                        .text()
                        .equals("none")));
    List<String> truth = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      Files.readAllLines(folder.resolve("truth-" + i + ".log")).stream()
          .filter(line -> line.startsWith("withdraw"))
          .forEach(truth::add);
    }
    assertEquals(
        truth.stream().sorted().toList(), calls.stream().map(Truth::line).sorted().toList());
  }

  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void classesLoadedWhileTheRecordingStartsAreCovered(int version) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    String early = "demo.target.Early";
    String option =
        "-javaagent:%s=%s;rate=1000000,trace=%s,probe=%s#version,probe=%s$Unlisted#tick"
            .formatted(Target.witnessJar(folder), AgentJar.locate(), trace, early, early);
    try (Target target = Target.start(Target.java(version), List.of(option), folder, "", early)) {
      assertEquals("writer waited", target.readLine());
      target.awaitExit();
      assertFalse(target.errors().contains("[auto-debugger]"), target.errors());
    }
    List<TraceEvent> events = read(trace);
    // Nothing was missed by a recorded call, so nothing may be declared.
    assertEquals(
        List.of(), events.stream().filter(TraceEvent.ProbeFailed.class::isInstance).toList());
    Map<String, List<CallRecord>> calls =
        calls(events).stream().collect(Collectors.groupingBy(call -> call.method().name()));
    CallRecord version2 = present(calls.get("version")).get(0);
    assertEquals(
        List.of("getMajorVersion"),
        version2.interactions().stream().map(made -> made.method().name()).toList());
    assertTrue(present(calls.get("tick")).size() > 100);
  }

  @Test
  void olderJavaIsRefusedUnharmed() throws Exception {
    Path java = Target.java(11);
    assumeTrue(Files.exists(java), "JDK 11 is not installed");
    Path source = folder.resolve("Old.java");
    Files.writeString(
        source,
        "public class Old { public static void main(String[] a) throws Exception {"
            + " System.out.println(\"ready\"); System.in.read(); System.out.println(\"fine\"); } }");
    try (Target target = Target.start(java, List.of(), folder, "", source.toString())) {
      target.readLine();
      IOException refused =
          assertThrows(
              IOException.class,
              () ->
                  Recorder.attach(
                      target.pid(),
                      new RecorderConfig(folder.resolve("t.adbg"), List.of(), AMPLE)));
      assertTrue(refused.toString().contains("runs Java 11"), refused.toString());
      assertEquals("fine", target.ask("go on"));
    }
    assertNotEquals(true, Files.exists(folder.resolve("t.adbg")));
  }

  private Target main() throws IOException {
    return Target.start(
        Target.java(21), VERIFY_ALL, folder, "", "demo.target.Main", folder.toString());
  }

  private static void add(
      Map<String, NavigableMap<Integer, List<String>>> all, @Nullable String line) {
    if (line != null) {
      String[] parts = line.split("\\|", -1);
      all.computeIfAbsent(parts[0], m -> new TreeMap<>())
          .computeIfAbsent(Integer.parseInt(parts[1]), s -> new ArrayList<>())
          .add(line);
    }
  }

  private static <T> T present(@Nullable T value) {
    return Objects.requireNonNull(value);
  }

  static List<MethodPattern> patterns(String... patterns) {
    return List.of(patterns).stream().map(MethodPattern::parse).toList();
  }

  static List<TraceEvent> read(Path trace) {
    try (var events = TraceFile.open(trace).events()) {
      return events.toList();
    }
  }

  static List<CallRecord> calls(List<TraceEvent> events) {
    return events.stream()
        .filter(TraceEvent.CallRecorded.class::isInstance)
        .map(event -> ((TraceEvent.CallRecorded) event).call())
        .toList();
  }
}
