package cz.cuni.mff.d3s.autodebugger.store;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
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
