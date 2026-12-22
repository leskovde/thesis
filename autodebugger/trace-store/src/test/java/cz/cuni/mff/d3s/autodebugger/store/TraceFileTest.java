package cz.cuni.mff.d3s.autodebugger.store;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

class TraceFileTest {
  private static final MethodRef METHOD = new MethodRef("C", "m", "()V");
  private static final TraceEvent START = new TraceEvent.SessionStarted(1, "jdk", 0, false);
  private static final TraceEvent END = new TraceEvent.SessionEnded(0, 0);

  private static List<TraceEvent> read(Path path) {
    try (var events = TraceFile.open(path).events()) {
      return events.toList();
    }
  }

  @Test
  void everyPossibleCutAndEverySingleByteError(@TempDir Path dir) throws IOException {
    Path file = dir.resolve("trace");
    int first;
    try (var sink = TraceFile.create(file)) {
      sink.accept(START);
      first = Math.toIntExact(Files.size(file));
      sink.accept(END);
    }
    byte[] bytes = Files.readAllBytes(file);
    assertEquals(List.of(START, END), read(file));
    for (int i = 0; i < bytes.length; i++) {
      Files.write(file, Arrays.copyOf(bytes, i));
      assertEquals(i < first ? List.of() : List.of(START), read(file));
      bytes[i] ^= 1;
      Files.write(file, bytes);
      var error = assertThrows(UncheckedIOException.class, () -> read(file));
      if (i == 7) assertTrue(error.toString().contains("version"));
      bytes[i] ^= 1;
    }
  }

  private static TraceEvent call(long id, Snapshot before, Snapshot after) {
    return new TraceEvent.CallRecorded(
        new CallRecord(
            id,
            OptionalLong.empty(),
            METHOD,
            1,
            "main",
            0,
            0,
            new CallSite("A", "b", "A.java", 1),
            new Ambient("en", "UTC", Map.of()),
            before,
            List.of(),
            new Outcome.Returned(new Snapshot(List.of(), List.of())),
            after,
            List.of()));
  }

  /** Any mix of new and earlier nodes, over several refills of the table, reads back the same. */
  @Property(tries = 60)
  void sharedNodesRoundTrip(@ForAll Random random) throws IOException {
    Path file = Files.createTempFile("shared", ".adbg");
    try {
      Files.delete(file);
      List<HeapNode> pool = new ArrayList<>();
      List<TraceEvent> events = new ArrayList<>();
      for (int id = 0; id < 40; id++) {
        for (int i = random.nextInt(5); i > 0; i--) pool.add(node(random));
        events.add(call(id, snapshot(pool, random), snapshot(pool, random)));
      }
      long size;
      try (var sink = TraceFile.create(file)) {
        for (TraceEvent event : events) {
          sink.accept(event);
          if (random.nextInt(10) == 0) {
            // Refused, after part of it went into the table of written nodes.
            var huge = new HeapNode.Text("x".repeat(9 << 20));
            var graph = new Snapshot(List.of(node(random), huge), List.of(new Value.Null()));
            assertThrows(UncheckedIOException.class, () -> sink.accept(call(0, graph, graph)));
          }
        }
        size = Files.size(file);
      }
      assertEquals(events, read(file));
      assertTrue(size > 0);
    } finally {
      Files.deleteIfExists(file);
    }
  }

  private static Snapshot snapshot(List<HeapNode> pool, Random random) {
    List<HeapNode> nodes = new ArrayList<>();
    int at = 0;
    for (int i = pool.isEmpty() ? 0 : random.nextInt(30); i > 0; i--) {
      at = random.nextInt(4) == 0 ? random.nextInt(pool.size()) : (at + 1) % pool.size();
      nodes.add(pool.get(at));
    }
    return new Snapshot(nodes, List.of(new Value.Null()));
  }

  private static HeapNode node(Random random) {
    int kind = random.nextInt(4);
    if (kind == 0) return new HeapNode.Text("text " + random.nextInt());
    // Some are large, so that the table is emptied now and then.
    int length = kind == 1 ? 15_000 : random.nextInt(4);
    int shift = random.nextInt(64);
    PrimitiveType type = PrimitiveType.values()[random.nextInt(PrimitiveType.values().length)];
    List<Value> elements = new ArrayList<>();
    for (int i = 0; i < length; i++)
      elements.add(new Value.Primitive(type, random.nextLong() >> shift));
    if (kind == 3) elements.add(new Value.Null());
    return new HeapNode.Array("[?", elements);
  }

  @Test
  void unchangedStateIsWrittenOnce(@TempDir Path dir) throws IOException {
    List<HeapNode> nodes = new ArrayList<>();
    for (int i = 0; i < 1000; i++) nodes.add(new HeapNode.Text("some text " + i));
    var graph = new Snapshot(nodes, List.of(new Value.Ref(0)));
    Path file = dir.resolve("trace");
    try (var sink = TraceFile.create(file)) {
      for (int i = 0; i < 100; i++) sink.accept(call(i, graph, graph));
    }
    assertTrue(Files.size(file) < 60_000, () -> "" + file.toFile().length());
    var last = ((TraceEvent.CallRecorded) read(file).get(99)).call();
    assertEquals(graph, last.after());
    assertSame(last.before().nodes().get(5), last.after().nodes().get(5));
  }

  @Test
  void invalidSizesAreRejected() {
    assertThrows(
        IOException.class, () -> EventCodec.decode(new byte[] {0, 0, 0, 0, 1, 127, -1, -1, -1}));
  }

  public static void main(String[] args) {
    try (var sink = TraceFile.create(Path.of(args[0]))) {
      sink.accept(START);
      for (long i = 0; ; i++) {
        sink.accept(new TraceEvent.CallsDropped(METHOD, i, "busy"));
        if (i == 100) {
          System.out.println("ready");
          System.out.flush();
        }
      }
    }
  }

  @Test
  @Timeout(20)
  void killedWriterLeavesContiguousPrefix(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("trace");
    String cp =
        location(TraceFileTest.class)
            + File.pathSeparator
            + location(TraceFile.class)
            + File.pathSeparator
            + location(TraceEvent.class);
    Process writer =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp",
                cp,
                TraceFileTest.class.getName(),
                file.toString())
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start();
    try {
      assertEquals("ready", writer.inputReader().readLine());
    } finally {
      writer.destroyForcibly();
      assertTrue(writer.waitFor(5, TimeUnit.SECONDS));
    }
    try (var events = TraceFile.open(file).events()) {
      var it = events.iterator();
      assertEquals(START, it.next());
      long i = 0;
      while (it.hasNext())
        assertEquals(new TraceEvent.CallsDropped(METHOD, i++, "busy"), it.next());
      assertTrue(i >= 101);
    }
  }

  private static String location(Class<?> type) throws Exception {
    return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
  }
}
