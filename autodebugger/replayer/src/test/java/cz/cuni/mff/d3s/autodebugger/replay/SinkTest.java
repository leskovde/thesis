package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

/** Calls that write to files. The writers are real here, and the replay must not touch the file. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SinkTest {
  private static final String PROGRAM =
      """
      import java.io.*;
      import java.util.*;
      public final class Log {
        final BufferedWriter out; final Writer encoder; final PrintWriter printer;
        final PrintStream stream; final BufferedOutputStream bytes; final OutputStream raw;
        final Own own; Object any; FileOutputStream exact; int calls;
        public static Writer shared;
        static final class Own extends FilterWriter {
          Own(Writer out) { super(out); }
          @Override public void write(String s, int from, int length) throws IOException {
            super.write("[" + s.substring(from, from + length) + "]", 0, length + 2);
          }
        }
        public Log(File file, boolean isExact) throws IOException {
          out = new BufferedWriter(new FileWriter(file));
          encoder = new OutputStreamWriter(new FileOutputStream(file));
          printer = new PrintWriter(file);
          stream = new PrintStream(file);
          bytes = new BufferedOutputStream(new FileOutputStream(file));
          raw = new FileOutputStream(file);
          own = new Own(out);
          shared = new BufferedWriter(new FileWriter(file));
          any = out;
          if (isExact) exact = new FileOutputStream(file);
        }
        static Object hide(java.util.concurrent.Callable<?> asked) {
          try { return asked.call(); } catch (Throwable hidden) { return null; }
        }
        public Object run() throws Exception { calls++; %s }
      }
      """;

  @TempDir static Path folder = Path.of("");
  private final Map<String, Path> compiled = new HashMap<>();

  private Path compile(String body) throws Exception {
    Path known = compiled.get(body);
    if (known != null) return known;
    Path home = Files.createDirectory(folder.resolve("v" + compiled.size()));
    Path file = Files.writeString(home.resolve("Log.java"), PROGRAM.formatted(body));
    var javac = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler());
    assertEquals(0, javac.run(null, null, null, "--release", "17", "-d", "" + home, "" + file));
    compiled.put(body, home);
    return home;
  }

  /** As the recorder shows it: each JDK stream that ends in a file is one numbered object. */
  private static Snapshot closed(Snapshot graph) {
    Set<String> sinks =
        Set.of(
            "java.io.BufferedWriter",
            "java.io.OutputStreamWriter",
            "java.io.PrintWriter",
            "java.io.PrintStream",
            "java.io.BufferedOutputStream",
            "java.io.FileOutputStream",
            "java.nio.channels.Channels$1",
            "sun.nio.ch.ChannelOutputStream");
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    int number = 0;
    for (int i = 0; i < nodes.size(); i++)
      if (sinks.contains(nodes.get(i).type()))
        nodes.set(
            i,
            new HeapNode.Opaque(nodes.get(i).type(), "resource " + ++number + " outside the heap"));
    return CanonicalForm.of(new Snapshot(nodes, graph.roots(), graph.statics()));
  }

  private CallRecord record(String body, List<Interaction> crossings, boolean isExact)
      throws Exception {
    URL[] path = {compile(body).toUri().toURL()};
    Path file = folder.resolve("log.txt");
    try (var loader = new URLClassLoader(path)) {
      Class<?> type = loader.loadClass("Log");
      Object log =
          type.getConstructor(File.class, boolean.class).newInstance(file.toFile(), isExact);
      var statics = List.of(type.getField("shared"));
      Class<?>[] types = {type};
      Object[] roots = {log};
      Snapshot before = closed(new ReflectiveCapture().capture(types, roots, statics));
      Outcome outcome;
      try {
        outcome = ReflectiveCapture.returned(Object.class, type.getMethod("run").invoke(log));
      } catch (java.lang.reflect.InvocationTargetException thrown) {
        outcome = ReflectiveCapture.threw(Objects.requireNonNull(thrown.getCause()));
      }
      Snapshot after = closed(new ReflectiveCapture().capture(types, roots, statics));
      return new CallRecord(
          1,
          OptionalLong.empty(),
          new MethodRef("Log", "run", "()Ljava/lang/Object;"),
          4711,
          "worker-7",
          0,
          1,
          new CallSite("Test", "test", "Test.java", 1),
          new Ambient("en", "UTC", Map.of()),
          before,
          crossings,
          outcome,
          after,
          List.of(new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/this.out", "a resource")));
    }
  }

  private Observation observe(String body, CallRecord call) throws Exception {
    try (var worker = new Replayer(List.of(compile(body)), Duration.ofSeconds(20))) {
      return worker.observe(call);
    }
  }

  private Observation.Observed seen(String body) throws Exception {
    CallRecord call = record(body, List.of(), false);
    var seen = observe(body, call);
    var observed = assertInstanceOf(Observation.Observed.class, seen, seen::toString);
    assertInstanceOf(Verdict.Reproduced.class, Replayer.compare(call, observed), body);
    return observed;
  }

  private Verdict compare(String old, String next) throws Exception {
    return compare(old, next, record(old, List.of(), false));
  }

  private Verdict compare(String old, String next, CallRecord call) throws Exception {
    var left = observe(old, call);
    var right = observe(next, call);
    return Replayer.compare(
        assertInstanceOf(Observation.Observed.class, left, left::toString),
        assertInstanceOf(Observation.Observed.class, right, right::toString));
  }

  private static String text(Observation.Observed seen) {
    var text = new StringBuilder();
    for (var part : seen.writes().parts())
      text.append(part.kind() == Writes.Kind.FLUSH ? "|" : part.content());
    return text.toString();
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '#',
      textBlock =
          """
          out.write("a"); out.write('b'); out.write(new char[] {'c'}); out.append("d").append('e'); out.newLine(); out.flush(); # writes/receiver.out # abcde~|
          encoder.write("ab", 1, 1); encoder.append(null).append("xyz", 1, 2); encoder.write(65); # writes/receiver.encoder # bnullyA
          printer.println(5); printer.printf("%05.1f", 2.5); printer.print(true); printer.write("z"); # writes/receiver.printer # 5~002.5truez
          stream.println("x"); stream.print('c'); stream.println(1.5); stream.format("%d", 7); stream.append("q"); stream.println(); # writes/receiver.stream # x~c1.5~7q~
          bytes.write(65); bytes.write(new byte[] {66, 67}); bytes.write(new byte[] {1, 68}, 1, 1); bytes.flush(); # writes/receiver.bytes # ABCD|
          raw.write(new byte[] {66, 67}); raw.write(68); raw.flush(); # writes/receiver.raw # BCD
          own.write("in"); own.flush(); # writes/receiver.out # [in]|
          new PrintWriter(encoder, true).println("wrapped"); # writes/receiver.encoder # wrapped~|
          synchronized (out) { out.write("in"); } # writes/receiver.out # in
          Thread t = Thread.currentThread(); out.write(t.getName() + t.getId()); # writes/receiver.out # worker-74711
          ((Writer) any).write("same"); if (any != out) throw new Error(); # writes/receiver.out # same
          """)
  void whatIsWrittenIsKept(String body, String sink, String expected) throws Exception {
    var seen = seen(body + " return null;");
    assertEquals(List.of(sink.strip()), seen.writes().sinks());
    assertEquals(expected.strip().replace("~", System.lineSeparator()), text(seen));
  }

  @Test
  void theFileStaysAsItIs() throws Exception {
    String body = "stream.println(\"x\"); return null;";
    CallRecord call = record(body, List.of(), false);
    Path file = folder.resolve("log.txt");
    Files.writeString(file, "before the replay");
    assertInstanceOf(Observation.Observed.class, observe(body, call));
    assertEquals("before the replay", Files.readString(file));
  }

  private static final String BASE = "out.write(\"one\\n\"); out.write(\"two\\n\"); return null;";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "out.write(\"one\\n\"); return null;",
        "out.write(\"two\\n\"); out.write(\"one\\n\"); return null;",
        "out.write(\"one\\n\"); out.write(\"two\\n\"); out.write(\"two\\n\"); return null;",
        "out.write(\"one\\n\"); out.write(\"TWO\\n\"); return null;",
        "out.write(\"one\\n\"); out.write(\"two\\n\"); out.flush(); return null;",
        "out.write(\"one\\n\"); out.flush(); out.write(\"two\\n\"); return null;",
        "return null;"
      })
  void anotherOutputIsAnotherBehaviour(String next) throws Exception {
    assertEquals(new Verdict.Diverged("writes/receiver.out"), compare(BASE, next));
    assertEquals(new Verdict.Diverged("writes/receiver.out"), compare(next, BASE));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "out.write(\"one\\ntwo\\n\"); return null;",
        "for (char c : \"one\\ntwo\\n\".toCharArray()) out.write(c); return null;",
        "out.append(\"one\\n\").append(\"\"); out.write(\"two\\n\"); return null;",
      })
  void howATextIsSplitIsNoBehaviour(String next) throws Exception {
    assertInstanceOf(Verdict.Reproduced.class, compare(BASE, next));
  }

  @Test
  void unpairedSurrogatesSurviveTheWorkerProtocol() throws Exception {
    String high = "out.write(0xd800); return null;";
    String low = "out.write(0xdc00); return null;";
    assertEquals(String.valueOf((char) 0xd800), text(seen(high)));
    assertEquals(String.valueOf((char) 0xdc00), text(seen(low)));
    assertEquals(new Verdict.Diverged("writes/receiver.out"), compare(high, low));
  }

  @Test
  void aStaticFieldCanHoldAnOutput() throws Exception {
    var observed = seen("shared.write(65); return null;");
    assertEquals(
        List.of(new Writes.Part("writes/static[Log::shared]", Writes.Kind.TEXT, "A")),
        observed.writes().parts());
  }

  @Test
  void anUnnumberedWriterRemainsAGap() throws Exception {
    String body = "hide(() -> { out.write(65); return 1; }); return null;";
    CallRecord original = record(body, List.of(), false);
    Snapshot before = original.before();
    List<HeapNode> nodes =
        before.nodes().stream()
            .map(
                n ->
                    n.type().equals("java.io.BufferedWriter")
                        ? new HeapNode.Opaque(n.type(), "Unsupported object")
                        : n)
            .toList();
    var call =
        new CallRecord(
            original.id(),
            original.parent(),
            original.method(),
            original.threadId(),
            original.threadName(),
            original.startNanos(),
            original.durationNanos(),
            original.caller(),
            original.ambient(),
            new Snapshot(nodes, before.roots(), before.statics()),
            original.interactions(),
            original.outcome(),
            original.after(),
            original.losses());

    var refused = assertInstanceOf(Observation.NotComparable.class, observe(body, call));
    assertEquals(Optional.of(new Gap.Unread("before/this.out")), refused.gap());
  }

  @Test
  void movingAWriteAcrossAFileReadHasNoAnswer() throws Exception {
    String crossing = "boolean present = new File(\".\").exists(); ";
    String write = "out.write(65); ";
    String result = "return present;";
    String old = write + crossing + result;
    var receiver =
        ReflectiveCapture.snapshot(new Class<?>[] {File.class}, new Object[] {new File(".")});
    var read =
        new Interaction(
            new MethodRef("java.io.File", "exists", "()Z"),
            receiver,
            ReflectiveCapture.returned(boolean.class, true),
            receiver,
            List.of());
    var call = record(old, List.of(read), false);
    assertInstanceOf(Verdict.Reproduced.class, compare(old, old, call));
    var verdict =
        assertInstanceOf(
            Verdict.NotComparable.class, compare(old, crossing + write + result, call));
    assertTrue(verdict.reason().contains("another order"), verdict::reason);
  }

  @Test
  void aRecordedClockCanBeReadBetweenWrites() throws Exception {
    String clock = "long time = System.nanoTime(); ";
    String first = "out.write(65); ";
    String rest = "out.write(Long.toString(time)); return null;";
    String old = first + clock + rest;
    var args = new Snapshot(List.of(), List.of(new Value.Null()));
    var tick =
        new Interaction(
            new MethodRef("java.lang.System", "nanoTime", "()J"),
            args,
            ReflectiveCapture.returned(long.class, 123L),
            args,
            List.of());
    var call = record(old, List.of(tick), false);
    var observed = assertInstanceOf(Observation.Observed.class, observe(old, call));
    assertEquals(
        List.of(new Writes.Part("writes/receiver.out", Writes.Kind.TEXT, "A123")),
        observed.writes().parts());
    assertInstanceOf(Verdict.Reproduced.class, compare(old, clock + first + rest, call));
  }

  @Test
  void anotherOrderAmongOutputsHasNoAnswer() throws Exception {
    // Both end in one file here, which no recording says.
    String old = "out.write(\"a\"); printer.write(\"b\"); return null;";
    String next = "printer.write(\"b\"); out.write(\"a\"); return null;";
    assertInstanceOf(Verdict.Reproduced.class, compare(old, "int more = 1; " + old));
    var verdict = assertInstanceOf(Verdict.NotComparable.class, compare(old, next));
    assertTrue(verdict.reason().contains("another order"), verdict::reason);
    assertEquals(
        new Verdict.Diverged("writes/receiver.out"),
        compare(old, "out.write(\"a\"); out.write(\"b\"); return null;"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "hide(() -> { out.close(); return 1; })",
        "hide(() -> { raw.close(); return 1; })",
        "hide(() -> { stream.close(); return 1; })",
        "hide(() -> printer.checkError())",
        "hide(() -> stream.checkError())",
        "hide(() -> ((OutputStreamWriter) encoder).getEncoding())",
        "hide(() -> out.hashCode())",
        "hide(() -> raw.equals(any))",
        "hide(() -> \"\" + printer)",
        "hide(() -> out.getClass())",
        "hide(() -> any instanceof Own)",
        "hide(() -> raw instanceof FileOutputStream)",
        "hide(() -> List.of(out))",
        "hide(() -> Thread.holdsLock(out))",
        "hide(() -> System.identityHashCode(stream))",
        "hide(() -> { new java.util.Formatter(printer).format(\"x\"); return 1; })",
        "hide(() -> { out.write(\"x\".repeat(1 << 21)); return 1; })",
        "hide(() -> { List.of(1, 2, 3, 4, 5, 6, 7, 8).parallelStream()"
            + ".forEach(i -> stream.print(i)); return 1; })",
      })
  void whatDependsOnTheOutsideStaysAGap(String question) throws Exception {
    String body = question + "; return null;";
    var seen = observe(body, record(body, List.of(), false));
    var refused = assertInstanceOf(Observation.NotComparable.class, seen, seen::toString);
    assertTrue(refused.gap().isPresent(), refused::reason);
  }

  @Test
  void aPlaceThatNoStandInFitsStaysAGap() throws Exception {
    String body = "hide(() -> { exact.write(1); return 1; }); return null;";
    var refused =
        assertInstanceOf(
            Observation.NotComparable.class, observe(body, record(body, List.of(), true)));
    assertEquals(Optional.of(new Gap.Unread("before/this.exact")), refused.gap());
    assertInstanceOf(Observation.Observed.class, observe(BASE, record(BASE, List.of(), true)));
  }

  /** What the recorder saw when a buffer was full. */
  private static Interaction flushed(int resource, boolean failed) {
    var arguments =
        new Snapshot(
            List.of(
                new HeapNode.Opaque(
                    "java.io.FileOutputStream", "resource " + resource + " outside the heap"),
                new HeapNode.Array("[B", List.of(new Value.Primitive(PrimitiveType.BYTE, 65)))),
            List.of(
                new Value.Ref(0),
                new Value.Ref(1),
                new Value.Primitive(PrimitiveType.INT, 0),
                new Value.Primitive(PrimitiveType.INT, 1)));
    var none = new Snapshot(List.of(), List.of());
    return new Interaction(
        new MethodRef("java.io.FileOutputStream", "write", "([BII)V"),
        arguments,
        failed
            ? new Outcome.Threw(
                "java.io.IOException",
                new Snapshot(
                    List.of(new HeapNode.Opaque("java.io.IOException", "full")),
                    List.of(new Value.Ref(0))))
            : new Outcome.Returned(none),
        arguments,
        List.of());
  }

  @Test
  void aBufferThatWasFullIsNoDifference() throws Exception {
    assertInstanceOf(
        Observation.Observed.class,
        observe(BASE, record(BASE, List.of(flushed(90, false), flushed(90, false)), false)));
    for (var crossings :
        List.of(
            // A write failed, or something else wrote as well.
            List.of(flushed(90, true)), List.of(flushed(90, false), flushed(91, false))))
      assertInstanceOf(
          Observation.NotComparable.class, observe(BASE, record(BASE, crossings, false)));
    String silent = "return null;";
    assertInstanceOf(
        Observation.NotComparable.class,
        observe(silent, record(silent, List.of(flushed(90, false)), false)));
  }

  @Test
  void aConditionMayNotWrite() throws Exception {
    CallRecord call = record(BASE, List.of(), false);
    var worker = new Replayer(List.of(compile(BASE)), Duration.ofSeconds(20));
    try (worker) {
      Path home = Files.createDirectory(folder.resolve("guess"));
      Path file =
          Files.writeString(
              home.resolve("Guess.java"),
              """
              class Guess { static boolean wrong(Log log) throws java.io.IOException {
                log.out.write("x"); return true; } }
              """);
      var javac = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler());
      String path = compile(BASE).toString();
      assertEquals(0, javac.run(null, null, null, "-cp", path, "-d", "" + home, "" + file));
      var condition =
          new JavaCondition(
              "",
              new MethodRef("Guess", "wrong", "(LLog;)Z"),
              Map.of("Guess", Files.readAllBytes(home.resolve("Guess.class"))));
      assertInstanceOf(
          Observation.NotComparable.class,
          worker.condition(new Neighbour(call, call.before()), condition));
    }
  }
}
