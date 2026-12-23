package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Interaction;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Cases that a recorder built for simple programs would get wrong. */
@Timeout(300)
class UnusualProgramsTest {
  private static final String ODD = "demo.target.Oddities";
  private static final Budgets AMPLE = new Budgets(20_000, 1_000_000, 100_000);
  private static final List<String> VERIFY_ALL =
      List.of("-XX:+UnlockDiagnosticVMOptions", "-XX:+BytecodeVerificationLocal");

  /** Replaced by JUnit before each test. */
  @TempDir Path folder = Path.of("");

  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void unusualObjectsAndEndings(int version) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target =
        Target.start(
            Target.java(version),
            VERIFY_ALL,
            folder,
            ":" + foreignByteBuddy(),
            ODD,
            folder.toString())) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  RecorderEndToEndTest.patterns(
                      ODD + "#things",
                      ODD + "#unsaveable",
                      ODD + "#deep",
                      ODD + "#badBag",
                      ODD + "#after",
                      ODD + "#failing",
                      ODD + "#reference",
                      ODD + "#callback",
                      ODD + "#line",
                      ODD + "#loopsAtOnce",
                      ODD + "#hang",
                      ODD + "#overflow",
                      ODD + "$Bag#<init>",
                      ODD + "$Late#<init>"),
                  AMPLE));
      assertEquals(2, session.started().waiting().size(), session.started().toString());
      assertEquals("done the application's own", target.ask("run"));
      SessionSummary summary = session.detach();
      assertEquals(List.of(), summary.notRestored());

      // The budget allows an array that is larger than the trace file accepts.
      Path second = folder.resolve("second.adbg");
      RecordingSession large =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  second,
                  RecorderEndToEndTest.patterns(ODD + "#huge"),
                  new Budgets(1_000_000, 1_000_000, 100_000)));
      assertEquals("done the application's own", target.ask("run"));
      assertEquals(1, large.detach().droppedCalls());
      List<TraceEvent.CallsDropped> dropped =
          RecorderEndToEndTest.read(second).stream()
              .filter(TraceEvent.CallsDropped.class::isInstance)
              .map(TraceEvent.CallsDropped.class::cast)
              .toList();
      assertEquals(1, dropped.size());
      assertEquals("huge", dropped.get(0).method().name());
      assertTrue(
          dropped.get(0).reason().startsWith("not writable: java.io.IOException"), "" + dropped);

      assertEquals("done the application's own", target.ask("run"));
      assertEquals("", target.errors().replaceAll("(?m)^(OpenJDK.*warning|WARNING).*\n?", ""));
    }
    List<TraceEvent> events = RecorderEndToEndTest.read(trace);
    List<CallRecord> calls = RecorderEndToEndTest.calls(events);

    CallRecord things = only(calls, "things");
    assertTrue(things.isComplete(), () -> things.losses().toString());
    View saved = View.root(things.before(), 1);
    for (String entry : List.of("linked a=1", "concurrent c=3", "identity d=4", "old e=5")) {
      String[] parts = entry.split(" ", -1);
      assertEquals(parts[1], saved.field(parts[0]).text());
    }
    assertEquals(2, ((HeapNode.Hashed) saved.field("fixed").node()).entries().size());
    assertEquals(3, ((HeapNode.Hashed) saved.field("fixedSet").node()).entries().size());
    assertEquals("b", saved.field("tree").field("root").field("key").text());
    assertEquals("java.util.Collections$EmptyList", saved.field("empty").node().type());
    assertEquals("2", saved.field("point").field("next").field("x").text());
    assertEquals("[[1, 2], null, [3]]", saved.field("nested").text());
    assertEquals(0xd800, saved.field("chars").at(1).bits());
    assertEquals(0x7fc00001L, saved.field("nan").bits());

    CallRecord unsaveable = only(calls, "unsaveable");
    List<String> lost =
        unsaveable.losses().stream()
            .map(Loss::where)
            .filter(where -> where.startsWith("before"))
            .toList();
    assertEquals(
        List.of("before/arg[0].thread", "before/arg[0].mutable", "before/arg[0].bag"), lost);
    View unsaved = View.root(unsaveable.before(), 1);
    // this::hashCode. It holds the object that holds it.
    var lambda = assertInstanceOf(HeapNode.Lambda.class, unsaved.field("lambda").node());
    assertEquals("hashCode", lambda.implementation().name());
    assertEquals(List.of(unsaved.value()), lambda.captured());

    CallRecord deep = only(calls, "deep");
    assertTrue(deep.isComplete());
    assertEquals(5_000, Truth.result(deep).bits());
    assertEquals(5_000, deep.before().nodes().size());

    // The exception came out of HashMap's constructor: declared, and nothing is blamed on it.
    CallRecord bag =
        calls.stream()
            .filter(call -> call.method().className().equals(ODD + "$Bag"))
            .filter(call -> View.root(call.before(), 1).bits() == -1)
            .findFirst()
            .orElseThrow();
    assertTrue(bag.outcome() instanceof Outcome.Unfinished && !bag.isComplete());
    long badBag = only(calls, "badBag").id();
    assertEquals(badBag, bag.parent().orElseThrow());
    List<CallRecord> after = named(calls, "after");
    assertEquals(
        List.of("1", "2", "3", "8", "5"),
        after.stream().map(call -> View.root(call.before(), 1).text()).toList());
    assertEquals(badBag, after.get(0).parent().orElseThrow());
    assertTrue(after.get(1).parent().isEmpty());

    CallRecord failing = only(calls, "failing");
    View thrown = View.root(((Outcome.Threw) failing.outcome()).throwable(), 0);
    assertEquals("inner", thrown.field("cause").field("detailMessage").text());
    assertTrue(failing.isComplete(), () -> failing.losses().toString());

    CallRecord reference = only(calls, "reference");
    assertEquals(1, reference.interactions().size());
    assertEquals(
        Truth.result(reference).bits(),
        View.root(((Outcome.Returned) reference.interactions().get(0).outcome()).result(), 0)
            .bits());

    // Every call around a crossing gets it, except that replay answers the write as a whole, so
    // what the application did inside it is not listed again.
    CallRecord callback = only(calls, "callback");
    assertEquals(List.of("write", "nanoTime"), crossings(callback));
    List<CallRecord> lines = named(calls, "line");
    assertEquals(2, lines.size());
    for (CallRecord line : lines) {
      assertEquals(callback.id(), line.parent().orElseThrow());
      assertEquals(List.of("nanoTime"), crossings(line));
    }

    List<CallRecord> late =
        calls.stream().filter(call -> call.method().className().equals(ODD + "$Late")).toList();
    assertEquals(2, late.size());
    assertEquals(8, View.root(late.get(0).after(), 0).field("doubled").bits());
    // Its parent was loaded after the probe too, so the exception from super() is seen.
    assertEquals("late -1", Truth.outcome(late.get(1)));

    CallRecord hang = only(calls, "hang");
    assertEquals(new Outcome.Unfinished(), hang.outcome());
    assertEquals(List.of("accept"), crossings(hang));
    assertEquals(new Outcome.Unfinished(), hang.interactions().get(0).outcome());
  }

  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void constantsOfTheJdkThatCanChangeAreDeclared(int version) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    String program = "demo.target.Shared";
    try (Target target = Target.start(Target.java(version), List.of(), folder, "", program)) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(trace, RecorderEndToEndTest.patterns(program + "#hold"), AMPLE));
      assertEquals("done", target.ask("run"));
      session.detach();
    }
    Map<String, String> held = new TreeMap<>();
    for (CallRecord call : calls(trace)) {
      HeapNode node = View.root(call.before(), 2).node();
      assertEquals(node instanceof HeapNode.StaticConstant, call.isComplete());
      held.put(
          View.root(call.before(), 1).text(),
          node instanceof HeapNode.Opaque opaque ? opaque.reason() : "named");
    }
    String replaced = " was replaced by the program";
    assertEquals(
        Map.of(
            "common pool", "shared by the whole JVM, with state of its own",
            "in", "standard input that was read ahead is not recorded",
            "out", "named",
            "err", "named",
            "replaced out", "System.out" + replaced,
            "wrapped err", "System.err" + replaced,
            "runtime", "named",
            "files", "named",
            "random", "named"),
        held);
  }

  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void theSessionTellsHowImmutableCollectionsIterate(int version) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    String program = "demo.target.Orders";
    try (Target target = Target.start(Target.java(version), List.of(), folder, "", program)) {
      target.readLine();
      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace,
                  RecorderEndToEndTest.patterns(program + "#order", program + "#one"),
                  AMPLE));
      assertEquals("done", target.ask("run"));
      session.detach();
    }
    TraceEvent.ImmutableOrder drawn =
        ((TraceEvent.SessionStarted) RecorderEndToEndTest.read(trace).get(0))
            .immutableOrder()
            .orElseThrow();
    List<CallRecord> orders = named(calls(trace), "order");
    assertEquals(38, orders.size());
    for (CallRecord call : orders) {
      String expected = iteration((int) View.root(call.before(), 1).bits(), drawn).toString();
      assertEquals(expected + " " + expected, Truth.result(call).text());
    }

    // An unnamed object in the second slot would make them collections of two elements.
    CallRecord one = only(calls(trace), "one");
    assertTrue(one.isComplete());
    for (int argument : List.of(1, 2)) {
      assertEquals(
          new HeapNode.StaticConstant(
              "java.lang.Object", "java.util.ImmutableCollections", "EMPTY"),
          View.root(one.before(), argument).field("e1").node());
    }
  }

  /** The even numbers below twice the size, as a table with a slot for each number is walked. */
  private static List<Integer> iteration(int size, TraceEvent.ImmutableOrder drawn) {
    int slots = 2 * size;
    int slot = (int) ((drawn.salt() * slots) >>> 32);
    List<Integer> found = new ArrayList<>();
    for (int step = 0; step < slots; step++) {
      slot = Math.floorMod(drawn.isReversed() ? slot + 1 : slot - 1, slots);
      if (slot % 2 == 0) {
        found.add(slot);
      }
    }
    return found;
  }

  @ParameterizedTest
  @ValueSource(ints = {17, 21})
  void aWholeDatabaseEngineKeepsWorkingWhileEveryMethodIsProbed(int version) throws Exception {
    Path trace = folder.resolve("trace.adbg");
    try (Target target =
        Target.start(
            Target.java(version), VERIFY_ALL, folder, ":" + h2(), "demo.target.Database")) {
      target.readLine();
      String expected = target.ask("query 100");
      assertTrue(expected.startsWith("30 n0"), expected);

      RecordingSession session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace, RecorderEndToEndTest.patterns("demo.target.Database#total"), AMPLE));
      assertEquals(expected, target.ask("query 100"));
      session.detach();
      CallRecord total = only(calls(trace), "total");
      assertEquals(30, Truth.result(total).bits());
      assertEquals(
          List.of(
              "prepareStatement",
              "setInt",
              "executeQuery",
              "next",
              "getInt",
              "next",
              "getInt",
              "next",
              "close",
              "close"),
          crossings(total));
      assertEquals(
          List.of("10", "20"),
          total.interactions().stream()
              .filter(each -> each.method().name().equals("getInt"))
              .map(UnusualProgramsTest::answer)
              .toList());

      Files.delete(trace);
      RecordingSession all =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace, RecorderEndToEndTest.patterns("org.h2.*#*"), new Budgets(100, 20, 1_000)));
      List<ProbeReport.Failure> failed = all.started().failed();
      int installed = all.started().installed().size();
      assertTrue(installed > 5_000, "" + installed);
      assertEquals(List.of(), failed);
      for (int i = 0; i < 3; i++) {
        assertEquals(expected, target.ask("query 100"));
      }
      SessionSummary summary = all.detach();
      assertEquals(List.of(), summary.notRestored());
      assertEquals(expected, target.ask("query 100"));
      System.out.println("JDK " + version + ": " + installed + " probes in H2, " + summary);
      // One event at a time: this trace does not fit into the memory of the test.
      long recorded = 0;
      try (Stream<TraceEvent> events = TraceFile.open(trace).events()) {
        for (TraceEvent event : (Iterable<TraceEvent>) events::iterator) {
          if (event instanceof TraceEvent.CallRecorded) {
            recorded++;
          } else if (event instanceof TraceEvent.CallsDropped gone) {
            assertFalse(gone.reason().contains("recorder"), () -> "failed on a call: " + gone);
          }
        }
      }
      assertEquals(summary.recordedCalls(), recorded);
    }
  }

  private static List<CallRecord> calls(Path trace) {
    return RecorderEndToEndTest.calls(RecorderEndToEndTest.read(trace));
  }

  private static List<String> crossings(CallRecord call) {
    return call.interactions().stream().map(each -> each.method().name()).toList();
  }

  private static String answer(Interaction crossing) {
    return View.root(((Outcome.Returned) crossing.outcome()).result(), 0).text();
  }

  private static List<CallRecord> named(List<CallRecord> calls, String method) {
    return calls.stream()
        .filter(call -> call.method().name().equals(method))
        .sorted(Comparator.comparingLong(CallRecord::id))
        .toList();
  }

  private static CallRecord only(List<CallRecord> calls, String method) {
    List<CallRecord> found = named(calls, method);
    assertEquals(1, found.size(), method);
    return found.get(0);
  }

  /** A class with the name of one the recorder uses and nothing else in common with it. */
  private Path foreignByteBuddy() throws Exception {
    Path source = folder.resolve("ClassReader.java");
    Files.writeString(
        source,
        "package net.bytebuddy.jar.asm; public class ClassReader {"
            + " public static final String ORIGIN = \"the application's own\"; }");
    Path classes = Files.createDirectories(folder.resolve("foreign"));
    int result =
        ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "--release", "17", "-d", classes.toString(), source.toString());
    assertEquals(0, result);
    return classes;
  }

  static String h2() {
    return Stream.of(System.getProperty("java.class.path").split(File.pathSeparator, -1))
        .filter(entry -> entry.contains("h2-"))
        .findFirst()
        .orElseThrow();
  }
}
