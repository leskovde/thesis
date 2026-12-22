package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplayTest {
  @Test
  void refusesUnsupportedChildBeforeLaunch() {
    for (int version : List.of(11, 22, 24, 25)) {
      var error = assertThrows(java.io.IOException.class, () -> Replayer.requireSupported(version));
      assertTrue(error.toString().contains("JDK " + version));
      assertTrue(error.toString().contains("17 or 21"));
    }
  }

  private static final Verdict OK = new Verdict.Reproduced();

  @Test
  void realisticState() throws Exception {
    try (var worker = worker(Set.of())) {
      assertEquals(
          OK,
          worker.replay(
              record(
                  "invoice",
                  new ArrayList<>(List.of(new BigDecimal("1.39"), BigDecimal.TEN)),
                  LocalDate.of(2024, 2, 28),
                  new LinkedHashSet<>(List.of("a", "b")))));
      assertEquals(
          OK, worker.replay(capture(Example.class.getDeclaredConstructor(int.class), null, 7)));
      Example.Line line = new Example(5).new Line(4);
      assertEquals(
          OK, worker.replay(capture(Example.Line.class.getDeclaredMethod("multiply"), line)));
      CallRecord failed = record("fail", -2);
      assertEquals(OK, worker.replay(failed));
      var wrong =
          change(
              failed,
              failed.method(),
              failed.ambient(),
              List.of(),
              record("fail", -3).outcome(),
              failed.after());
      assertEquals(new Verdict.Diverged("outcome/throw.detailMessage"), worker.replay(wrong));
    }
  }

  @Test
  void exactPathAndChangedLayout() throws Exception {
    Example.Line line = new Example(5).new Line(4);
    Example.Cart cart =
        new Example.Cart(new Example.Line[] {line, line, line, new Example(4).new Line(10)});
    var call = record("increment", cart);
    try (var worker = worker(Set.of())) {
      assertEquals(OK, worker.replay(call));
      var wrong =
          change(call, call.method(), call.ambient(), List.of(), call.outcome(), call.before());
      assertEquals(new Verdict.Diverged("after/arg[0].items[3].price"), worker.replay(wrong));
      List<HeapNode> changed = new ArrayList<>(call.after().nodes());
      changed.set(0, new HeapNode.Instance(Example.Cart.class.getName(), List.of()));
      var layout =
          change(
              call,
              call.method(),
              call.ambient(),
              List.of(),
              call.outcome(),
              new Snapshot(changed, call.after().roots()));
      assertInstanceOf(Verdict.NotComparable.class, worker.replay(layout));
    }
  }

  @Test
  void staticStateAndAmbient() throws Exception {
    var calls = Example.class.getDeclaredField("calls");
    calls.setAccessible(true);
    CallRecord counter =
        captureWithStatics(List.of(calls), Example.class.getDeclaredMethod("counter"), null);
    CallRecord ambient = record("ambient");
    try (var worker = worker(Set.of())) {
      for (int i = 0; i < 3; i++) assertEquals(OK, worker.replay(counter));
      var custom = new Ambient("tr", "Asia/Tokyo", Map.of("example.key", "value"));
      var expected = ReflectiveCapture.returned(String.class, "ıAsia/Tokyovalue");
      assertEquals(
          OK,
          worker.replay(
              change(ambient, ambient.method(), custom, List.of(), expected, ambient.after())));
      assertEquals(OK, worker.replay(ambient));
    }
  }

  @Test
  void crossingReturnsThrowsAndMutatesWithoutTouchingDisk(@TempDir Path dir) throws Exception {
    String marker = dir.resolve("effect").toString();
    for (int size : List.of(1, 0)) {
      CallRecord crossing;
      CallRecord call;
      System.setProperty("recording", "true");
      try {
        crossing = record("read", marker, new byte[size]);
        call = record("consume", marker, new byte[size]);
      } finally {
        System.clearProperty("recording");
      }
      Interaction read =
          new Interaction(
              crossing.method(),
              crossing.before(),
              crossing.outcome(),
              crossing.after(),
              List.of());
      try (var worker = worker(Set.of(read.method()))) {
        assertEquals(
            OK,
            worker.replay(
                change(
                    call,
                    call.method(),
                    call.ambient(),
                    List.of(read),
                    call.outcome(),
                    call.after())));
        assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
        assertInstanceOf(
            Verdict.NotComparable.class,
            worker.replay(
                change(
                    call,
                    call.method(),
                    call.ambient(),
                    List.of(read, read),
                    call.outcome(),
                    call.after())));
        assertFalse(Files.exists(Path.of(marker)));
      }
    }
  }

  @Test
  void incompleteLambdaAndTimeout() throws Exception {
    var lambda =
        capture(
            Example.Callback.class.getDeclaredMethod("apply"), new Example.Callback(x -> x + 1));
    CallRecord call = record("ambient");
    var hang = new MethodRef(Example.class.getName(), "hang", "()I");
    try (var worker = worker(Set.of())) {
      assertEquals(OK, worker.replay(call));
      assertInstanceOf(Verdict.NotComparable.class, worker.replay(lambda));
      var incomplete =
          change(
              call,
              call.method(),
              call.ambient(),
              List.of(),
              new Outcome.Unfinished(),
              call.after());
      assertInstanceOf(Verdict.NotComparable.class, worker.replay(incomplete));
      assertEquals(
          new Verdict.NotComparable("Replay timeout"),
          worker.replay(
              change(call, hang, call.ambient(), List.of(), call.outcome(), call.after())));
      assertEquals(OK, worker.replay(call));
    }
  }

  @Test
  void catchesCannotHideSideEffects(@TempDir Path dir) throws Exception {
    Path marker = dir.resolve("effect");
    CallRecord call;
    System.setProperty("recording", "true");
    try {
      call = record("hiddenWrite", marker.toString());
    } finally {
      System.clearProperty("recording");
    }
    try (var worker = worker(Set.of())) {
      var blocked = assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
      assertTrue(blocked.reason().contains("Blocked effect"), blocked.reason());
      assertFalse(Files.exists(marker));
    }
  }

  @Test
  void clockIsAnsweredInOrderThroughNestedCalls() throws Exception {
    MethodRef clock = new MethodRef("java.lang.System", "nanoTime", "()J");
    CallRecord call = record("twice");
    List<Interaction> two = new ArrayList<>();
    for (long time : List.of(4L, 5L)) {
      two.add(
          new Interaction(
              clock,
              call.before(),
              ReflectiveCapture.returned(long.class, time),
              call.after(),
              List.of()));
    }
    try (var worker = worker(Set.of(clock))) {
      assertEquals(
          OK,
          worker.replay(
              change(
                  call,
                  call.method(),
                  call.ambient(),
                  two,
                  ReflectiveCapture.returned(long.class, 9L),
                  call.after())));
      assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
    }
  }

  @Test
  void instanceCrossingUpdatesBothStreamAndBuffer() throws Exception {
    var source = new java.io.ByteArrayInputStream(new byte[] {1, 2, 3});
    var crossing =
        capture(java.io.InputStream.class.getMethod("read", byte[].class), source, new byte[2]);
    source.reset();
    CallRecord call = record("getBytes", source, new byte[2]);
    Interaction read =
        new Interaction(
            crossing.method(), crossing.before(), crossing.outcome(), crossing.after(), List.of());
    try (var worker = worker(Set.of(read.method()))) {
      assertEquals(
          OK,
          worker.replay(
              change(
                  call,
                  call.method(),
                  call.ambient(),
                  List.of(read),
                  call.outcome(),
                  call.after())));
      assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
      var wrong =
          new Interaction(read.method(), read.after(), read.outcome(), read.after(), List.of());
      assertInstanceOf(
          Verdict.NotComparable.class,
          worker.replay(
              change(
                  call,
                  call.method(),
                  call.ambient(),
                  List.of(wrong),
                  call.outcome(),
                  call.after())));
    }
  }
}
