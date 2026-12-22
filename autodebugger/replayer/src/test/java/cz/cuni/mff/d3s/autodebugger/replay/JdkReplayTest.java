package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdkReplayTest {
  private static Replayer defaults() throws Exception {
    Path cp = Path.of(JdkProgram.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    return new Replayer(List.of(cp), Duration.ofSeconds(10));
  }

  private static CallRecord program(String method, Object... args) throws Exception {
    for (var m : JdkProgram.class.getDeclaredMethods())
      if (m.getName().equals(method)) return capture(m, null, args);
    throw new NoSuchMethodException(method);
  }

  private static final Snapshot EMPTY_ARGS = new Snapshot(List.of(), List.of(new Value.Null()));

  private static Interaction tick(String owner, String name, long value) throws Exception {
    return new Interaction(
        new MethodRef(owner, name, "()J"),
        EMPTY_ARGS,
        ReflectiveCapture.returned(long.class, value),
        EMPTY_ARGS,
        List.of());
  }

  private static void expect(
      Replayer worker, String name, long expected, Interaction... interactions) throws Exception {
    CallRecord call = program(name);
    assertEquals(
        new Verdict.Reproduced(),
        worker.replay(
            change(
                call,
                call.method(),
                call.ambient(),
                List.of(interactions),
                ReflectiveCapture.returned(long.class, expected),
                call.after())),
        name);
    assertInstanceOf(Verdict.NotComparable.class, worker.replay(call), name);
  }

  @Test
  void constructorInputsComeOnlyFromTheTape() throws Exception {
    try (var worker = defaults()) {
      Interaction time = tick("java.lang.System", "currentTimeMillis", 123L);
      expect(worker, "date", 123L, time);
      expect(worker, "subclass", 123L, time);
      expect(worker, "direct", 123L, time);
      expect(
          worker,
          "random",
          new Random(33L).nextLong(),
          tick("java.util.Random", "seedUniquifier", 10L),
          tick("java.lang.System", "nanoTime", 43L));
    }
  }

  @Test
  void capturesTheConstructedGeneratorState() throws Exception {
    var generator = program("generator");
    var seed =
        List.of(
            tick("java.util.Random", "seedUniquifier", 10L),
            tick("java.lang.System", "nanoTime", 43L));
    var expected = ReflectiveCapture.returned(Random.class, new Random(33L));
    try (var worker = defaults()) {
      assertEquals(
          new Verdict.Reproduced(),
          worker.replay(
              change(
                  generator,
                  generator.method(),
                  generator.ambient(),
                  seed,
                  expected,
                  generator.after())));
    }
  }

  private static Interaction at(Clock clock, Instant instant) throws Exception {
    var receiver = ReflectiveCapture.snapshot(new Class<?>[] {Clock.class}, new Object[] {clock});
    return new Interaction(
        new MethodRef("java.time.Clock$SystemClock", "instant", "()Ljava/time/Instant;"),
        receiver,
        ReflectiveCapture.returned(Instant.class, instant),
        receiver,
        List.of());
  }

  @Test
  void factoriesUseRecordedTimeAndCorrectZone() throws Exception {
    Instant instant = Instant.parse("2000-12-31T23:15:00Z");
    try (var worker = defaults()) {
      expect(
          worker,
          "instant",
          instant.toEpochMilli(),
          new Interaction(
              new MethodRef("java.time.Clock", "currentInstant", "()Ljava/time/Instant;"),
              EMPTY_ARGS,
              ReflectiveCapture.returned(Instant.class, instant),
              EMPTY_ARGS,
              List.of()));
      expect(
          worker, "utc", LocalDate.of(2000, 12, 31).toEpochDay(), at(Clock.systemUTC(), instant));
      expect(worker, "explicit", 2000, at(Clock.systemUTC(), instant));
      Clock clock = Clock.system(ZoneId.of("Asia/Tokyo"));
      var local = program("local");
      assertEquals(
          new Verdict.Reproduced(),
          worker.replay(
              change(
                  local,
                  local.method(),
                  new Ambient("en", "Asia/Tokyo", Map.of()),
                  List.of(at(clock, instant)),
                  ReflectiveCapture.returned(long.class, LocalDate.of(2001, 1, 1).toEpochDay()),
                  local.after())));
      assertEquals(new Verdict.Reproduced(), worker.replay(program("fixed")));
      assertInstanceOf(Verdict.NotComparable.class, worker.replay(program("systemClock")));
      var direct = capture(Clock.class.getMethod("millis"), Clock.systemUTC());
      var blocked = assertInstanceOf(Verdict.NotComparable.class, worker.replay(direct));
      assertTrue(blocked.reason().contains("boundary"), blocked.reason());
    }
  }

  @Test
  void constructorsCannotReachFilesEvenIfCaught(@TempDir Path dir) throws Exception {
    Path marker = dir.resolve("effect");
    try (var worker = defaults()) {
      for (int mode = 0; mode < 3; mode++) {
        CallRecord call;
        System.setProperty("recording", "true");
        try {
          call = program("file", marker.toString(), mode);
        } finally {
          System.clearProperty("recording");
        }
        var failure = assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
        assertTrue(failure.reason().contains("Unsupported crossing constructor"), failure.reason());
        assertFalse(Files.exists(marker));
      }
      assertEquals(new Verdict.Reproduced(), worker.replay(program("inMemory")));
    }
  }

  @Test
  void defaultsCoverOverloadsAndInterfaceImplementations(@TempDir Path dir) throws Exception {
    try (var worker = defaults()) {
      for (var call :
          List.of(
              program("environment"), program("exists", dir.toString()), program("inherited"))) {
        var failure = assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
        assertTrue(failure.reason().contains("Blocked"), failure.reason());
      }
    }
  }
}
