package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Boxing gives small numbers an identity that a recording shows but does not explain. */
class BoxTest {
  static final class Shelf {
    final Map<String, Object> available = new LinkedHashMap<>();

    void put(String sku, int units) {
      available.put(sku, units);
    }

    void putAll(boolean flag, char letter, byte small, long big) {
      available.put("flag", flag);
      available.put("letter", letter);
      available.put("small", small);
      available.put("big", big);
    }

    void name(String sku) {
      available.put(sku, "literal");
    }

    boolean isSame(String left, String right) {
      return available.get(left) == available.get(right);
    }
  }

  private static CallRecord call(String name, Shelf shelf, Object... args) throws Exception {
    for (var method : Shelf.class.getDeclaredMethods())
      if (method.getName().equals(name)) return capture(method, shelf, args);
    throw new NoSuchMethodException(name);
  }

  private static Shelf shelf(Object... units) {
    Shelf shelf = new Shelf();
    for (int i = 0; i < units.length; i++) shelf.available.put("item" + i, units[i]);
    return shelf;
  }

  // The constructor of a box is the point of these tests.
  @SuppressWarnings({"removal", "BoxedPrimitiveConstructor"})
  private static Integer unshared(int value) {
    return new Integer(value);
  }

  @Test
  void aNewBoxIsTheOneTheStateAlreadyHolds() throws Exception {
    try (var worker = worker(Set.of())) {
      for (int units : new int[] {-128, 0, 7, 127})
        assertEquals(
            new Verdict.Reproduced(), worker.replay(call("put", shelf(units, 9), "item1", units)));
      var all = shelf(true, 'x', (byte) -3, 100L);
      assertEquals(
          new Verdict.Reproduced(), worker.replay(call("putAll", all, true, 'x', (byte) -3, 100L)));
      // Larger numbers get a new box each time.
      assertEquals(
          new Verdict.Reproduced(), worker.replay(call("put", shelf(1000, 9), "item1", 1000)));
      assertEquals(
          new Verdict.Reproduced(), worker.replay(call("isSame", shelf(5, 5), "item0", "item1")));
    }
  }

  @Test
  void aBoxFromAConstructorGivesNoFalseAlarm() throws Exception {
    try (var worker = worker(Set.of())) {
      // The recording has two boxes afterwards, the replay cannot know why.
      var verdict = worker.replay(call("put", shelf(unshared(7), 9), "item1", 7));
      var failure = assertInstanceOf(Verdict.NotComparable.class, verdict);
      assertTrue(failure.reason().contains("identity"), failure.reason());
    }
  }

  @Test
  void twoBoxesOfOneNumberLeaveChangedStatesUnanswered() throws Exception {
    try (var worker = worker(Set.of())) {
      var call = call("isSame", shelf(unshared(7), 7), "item0", "item1");
      assertEquals(new Verdict.Reproduced(), worker.replay(call));
      assertInstanceOf(Observation.Observed.class, worker.observe(call));
      var changed = call("isSame", shelf(unshared(8), 8), "item0", "item1");
      assertInstanceOf(
          Observation.NotComparable.class, worker.observe(new Neighbour(call, changed.before())));
    }
  }

  static final class Judge {
    static boolean compares(Object[] before, Object result, Throwable failure, Object[] after) {
      return ((Shelf) before[0]).isSame("item0", "item1");
    }
  }

  @Test
  void aPropertyGivesNoVerdictWhenBoxesLeaveTheStateInDoubt() throws Exception {
    var full = new Class<?>[] {Object[].class, Object.class, Throwable.class, Object[].class};
    var property = JavaProperty.of(Judge.class.getDeclaredMethod("compares", full));
    try (var worker = worker(Set.of())) {
      var call = call("isSame", shelf(unshared(7), 7), "item0", "item1");
      var refused =
          assertInstanceOf(Observation.NotComparable.class, worker.property(call, property));
      assertTrue(refused.reason().contains("Two boxes"), refused::toString);
      var clear = call("isSame", shelf(7, 8), "item0", "item1");
      assertInstanceOf(Observation.Observed.class, worker.property(clear, property));
    }
  }

  @Test
  void aConditionGivesNoAnswerWhenBoxesLeaveTheStateInDoubt(@TempDir Path directory)
      throws Exception {
    try (var worker = worker(Set.of())) {
      var call = call("isSame", shelf(unshared(7), 7), "item0", "item1");
      String body = "return shelf.available.get(a) == shelf.available.get(b);";
      var refused =
          assertInstanceOf(
              Observation.NotComparable.class,
              condition(worker, call, "BoxTest.Shelf shelf, String a, String b", body, directory));
      assertTrue(refused.reason().contains("Two boxes"), refused::toString);
      assertTrue(refused.gap().isPresent());
    }
  }

  @Test
  void aLiteralGivesNoFalseAlarm() throws Exception {
    try (var worker = worker(Set.of())) {
      assertInstanceOf(
          Verdict.NotComparable.class,
          worker.replay(call("name", shelf("literal", "other"), "item1")));
    }
  }

  @Test
  void otherDifferencesAreStillFound() throws Exception {
    try (var worker = worker(Set.of())) {
      var call = call("put", shelf(7, 9), "item1", 7);
      var wrong = call("put", shelf(7, 9), "item1", 8);
      var mixed =
          change(call, call.method(), call.ambient(), List.of(), call.outcome(), wrong.after());
      assertInstanceOf(Verdict.Diverged.class, worker.replay(mixed));
      // The identity of anything else counts.
      var one = new int[] {1};
      var shared = call("isSame", shelf(one, one), "item0", "item1");
      var apart = call("isSame", shelf(one, new int[] {1}), "item0", "item1");
      var swapped =
          change(
              shared,
              shared.method(),
              shared.ambient(),
              List.of(),
              shared.outcome(),
              apart.after());
      assertInstanceOf(Verdict.Diverged.class, worker.replay(swapped));
    }
  }
}
