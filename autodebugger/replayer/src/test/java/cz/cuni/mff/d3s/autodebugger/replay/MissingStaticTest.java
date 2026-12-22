package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MissingStaticTest {
  /** The recorder lists only fields read by the class of the recorded method, so not this one. */
  static final class Limits {
    static int limit = 100;
  }

  static final class Orders {
    static int accepted(int wanted) {
      return Math.min(wanted, Limits.limit);
    }
  }

  @Test
  void aStaticMissingFromTheRecordIsNeverReadAsItsInitialValue() throws Exception {
    Limits.limit = 5;
    var accepted = Orders.class.getDeclaredMethod("accepted", int.class);
    CallRecord small = capture(accepted, null, 3);
    CallRecord large = capture(accepted, null, 50);
    try (var worker = worker(Set.of())) {
      // The initial limit of 100 gives the recorded 3 as well, so the baseline looks right ...
      var baseline = worker.replay(small);
      // ... but for 50 the program answers 5 and a fresh class would answer 50.
      var neighbour = worker.observe(new Neighbour(small, large.before()));
      if (neighbour instanceof Observation.Observed seen)
        assertEquals(large.outcome(), seen.outcome(), "the replay read a limit nobody recorded");
      assertInstanceOf(Verdict.NotComparable.class, baseline);
      assertEquals(Limits.class.getName(), missing(baseline).declaringClass());
      assertEquals("limit", missing(baseline).name());
    }
  }

  private static Gap.MissingStatic missing(Verdict verdict) {
    var failure = assertInstanceOf(Verdict.NotComparable.class, verdict);
    var gap = failure.gap().orElseThrow(() -> new AssertionError(failure.reason()));
    return assertInstanceOf(Gap.MissingStatic.class, gap);
  }

  enum Size {
    SMALL(1),
    LARGE(5);

    final int units;

    Size(int units) {
      this.units = units;
    }
  }

  // Such enums exist, and this is what the test is about.
  @SuppressWarnings("ImmutableEnumChecker")
  enum Counter {
    ONLY;
    int count;
  }

  record Point(int x, List<String> tags) {}

  static final class Reader {
    static Object derived() {
      return hide(() -> Derived.DOUBLE);
    }

    static Object table() {
      return hide(() -> Table.CODES);
    }

    static Object shared() {
      return hide(() -> Mutable.SHARED);
    }

    static Object counter() {
      return hide(() -> Mutable.COUNTER);
    }

    static Object reflected() {
      return hide(
          () -> {
            Field field = Limits.class.getDeclaredField("limit");
            return field.getInt(null);
          });
    }

    static Object handle() {
      return hide(
          () ->
              (int)
                  MethodHandles.lookup()
                      .findStaticVarHandle(Limits.class, "limit", int.class)
                      .get());
    }

    static Object unreflected() {
      return hide(
          () ->
              (int)
                  MethodHandles.lookup()
                      .unreflectVarHandle(Limits.class.getDeclaredField("limit"))
                      .get());
    }

    static Object overwritten() {
      return hide(() -> Overwriting.SELF.hashCode() + Limits.limit);
    }

    /** Unlike an object that could not be saved, a missing field may well be null. */
    static Object nullCheck() {
      return hide(() -> Mutable.SHARED == null);
    }

    static int constants() {
      int size =
          switch (Constant.SIZE) {
            case SMALL -> 0;
            case LARGE -> Constant.SIZE.units + Size.values().length;
          };
      return Constant.COMPUTED
          + Constant.TEXT.length()
          + size
          + Constant.POINT.tags().size()
          + Constant.CODES.getOrDefault("b", 0)
          + Constant.LAMBDA.get().length()
          + Constant.RATE.scale();
    }

    static int writes(int value) {
      Limits.limit = value;
      return Limits.limit + 1;
    }

    static Object clock() {
      return hide(() -> Started.AT);
    }

    private static Object hide(Callable<Object> action) {
      try {
        action.call();
      } catch (Throwable ignored) {
        return 1;
      }
      return 1;
    }
  }

  static final class Constant {
    static final int COMPUTED = Integer.parseInt("12");
    static final String TEXT = String.valueOf(34);
    static final Size SIZE = Size.LARGE;
    static final Point POINT = new Point(3, List.of("a", "b", "c"));
    static final Map<String, Integer> CODES = Map.of("a", 1, "b", 2, "c", 3);
    static final Supplier<String> LAMBDA = () -> "lambda";
    static final BigDecimal RATE = new BigDecimal("1.5");
  }

  static final class Mutable {
    static final Point SHARED = new Point(1, new ArrayList<>());
    static final Counter COUNTER = Counter.ONLY;
  }

  static final class Derived {
    static final int DOUBLE = Limits.limit * 2;
  }

  static final class Overwriting {
    static final Object SELF = register();

    // Ran before the recorded call, so its value may have been replaced since.
    private static Object register() {
      Limits.limit = 40;
      return "registered";
    }
  }

  static final class Table {
    static final int[] CODES = {1, 2};
  }

  static final class Started {
    static final long AT = System.nanoTime();
  }

  private static CallRecord read(String name, Object... args) throws Exception {
    for (var method : Reader.class.getDeclaredMethods())
      if (method.getName().equals(name)) return capture(method, null, args);
    throw new NoSuchMethodException(name);
  }

  @Test
  void constantsAndTheCallsOwnWritesNeedNoRecord() throws Exception {
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(read("constants")));
      assertEquals(new Verdict.Reproduced(), worker.replay(read("writes", 7)));
    }
  }

  @ParameterizedTest
  @CsvSource({
    "table, Table, CODES",
    "shared, Mutable, SHARED",
    "counter, Mutable, COUNTER",
    "derived, Derived, DOUBLE",
    "reflected, Limits, limit",
    "handle, Limits, limit",
    "unreflected, Limits, limit",
    "overwritten, Limits, limit",
    "nullCheck, Mutable, SHARED",
  })
  void statesThatMayHaveChangedAreMissing(String method, String owner, String field)
      throws Exception {
    try (var worker = worker(Set.of())) {
      assertEquals(
          new Gap.MissingStatic(getClass().getName() + "$" + owner, field),
          missing(worker.replay(read(method))));
    }
  }

  /** Even one recorded reading of the clock must not go to an initialiser that ran long before. */
  @Test
  void anInitializerCannotTakeARecordedCrossing() throws Exception {
    var call = read("clock");
    var none = new Snapshot(List.of(), List.of(new Value.Null()));
    var tick =
        new Interaction(
            new MethodRef("java.lang.System", "nanoTime", "()J"),
            none,
            ReflectiveCapture.returned(long.class, 5L),
            none,
            List.of());
    var recorded =
        change(call, call.method(), call.ambient(), List.of(tick), call.outcome(), call.after());
    try (var worker = worker(Set.of())) {
      var verdict = assertInstanceOf(Verdict.NotComparable.class, worker.replay(recorded));
      assertTrue(verdict.reason().contains("class initializer"), verdict.reason());
    }
  }
}
