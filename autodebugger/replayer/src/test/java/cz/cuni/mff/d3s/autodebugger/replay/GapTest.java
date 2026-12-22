package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Real gaps (a thread, a lambda) in the state of real calls, each reached in another way. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GapTest {
  interface Audit {
    String name();
  }

  record Entry(Object item, int count) {}

  static class Service implements Cloneable {
    private static final AtomicReferenceFieldUpdater<Service, Object> UPDATER =
        AtomicReferenceFieldUpdater.newUpdater(Service.class, Object.class, "updated");
    static Object shared = new Object();

    Thread journal = new Thread("journal");
    Audit audit = () -> "live" + System.identityHashCode(this);
    Object[] handlers = {"first", new Thread("second")};
    List<Object> listeners = new ArrayList<>(List.of("first", new Thread("second")));
    volatile Object updated = new Thread("updated");
    Entry entry = new Entry(new Thread("item"), 2);
    int served;

    int untouched(int more) {
      return served += more;
    }

    boolean nullChecks() {
      served++;
      return journal != null && audit != null && handlers[1] != null;
    }

    Object element(int index) {
      return handlers[index] == handlers[0] ? handlers[index] : "other";
    }

    // Every method below reads a gap and hides the failure as well as it can.
    int field() {
      return hide(() -> journal.getName());
    }

    int lambdaField() {
      return hide(() -> audit.name());
    }

    int identity() {
      return hide(() -> journal == updated);
    }

    int type() {
      return hide(() -> updated instanceof Thread);
    }

    int array() {
      return hide(() -> handlers[1]);
    }

    int arrayGivenToJdk() {
      return hide(() -> Arrays.asList(handlers).contains("third"));
    }

    int clonedArray() {
      return hide(() -> Arrays.asList(handlers.clone()).contains("third"));
    }

    int copiedArray() {
      return hide(
          () -> {
            Object[] copy = new Object[2];
            System.arraycopy(handlers, 0, copy, 0, 2);
            return copy[0];
          });
    }

    int container() {
      return hide(() -> listeners.size());
    }

    int updater() {
      return hide(() -> UPDATER.get(this));
    }

    int reflection() {
      return hide(() -> Service.class.getDeclaredField("updated").get(this));
    }

    int updaterFunction() {
      return hide(() -> UPDATER.getAndUpdate(this, old -> "new"));
    }

    int arrayText() {
      return hide(() -> Arrays.toString(handlers));
    }

    int joinedArray() {
      return hide(() -> List.of(handlers));
    }

    int nestedArray() {
      return hide(() -> Arrays.deepToString(new Object[] {"new", handlers}));
    }

    int arraysReadByStreams() {
      return hide(
          () -> List.of(this).stream().map(s -> s.handlers).flatMap(Arrays::stream).count());
    }

    int serialised() {
      return hide(() -> serialise(this));
    }

    int serialisedInsideNewObjects() {
      return hide(() -> serialise(new ArrayList<>(List.of("new", this))));
    }

    private static Object serialise(Object value) throws java.io.IOException {
      new java.io.ObjectOutputStream(new java.io.ByteArrayOutputStream()).writeObject(value);
      return value;
    }

    /** Neither the object nor what it leads to has anything to do with a gap. */
    int harmless(int[] counts) throws java.io.IOException {
      serialise(new ArrayList<>(List.of("new", counts)));
      return Arrays.deepToString(new Object[] {counts, new Object[] {"new"}}).length();
    }

    int recordHash() {
      return hide(() -> entry.hashCode());
    }

    int recordEquals() {
      return hide(() -> new Entry("x", 2).equals(entry));
    }

    int staticField() {
      return hide(() -> shared == handlers);
    }

    static int hide(java.util.concurrent.Callable<Object> action) {
      try {
        action.call();
      } catch (Throwable ignored) {
        return 1;
      } finally {
        Thread.interrupted();
      }
      return 1;
    }
  }

  private Replayer worker;

  @org.junit.jupiter.api.BeforeAll
  void start() throws Exception {
    worker = worker(Set.of());
  }

  @org.junit.jupiter.api.AfterAll
  void stop() {
    worker.close();
  }

  private static CallRecord call(String name, Object... args) throws Exception {
    var shared = Service.class.getDeclaredField("shared");
    Service.shared = new Thread("shared");
    for (var method : Service.class.getDeclaredMethods())
      if (method.getName().equals(name))
        return captureWithStatics(List.of(shared), method, new Service(), args);
    throw new NoSuchMethodException(name);
  }

  private String touched(CallRecord call) {
    var verdict = assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
    return verdict.gap().orElseThrow(() -> new AssertionError(verdict.reason())).path();
  }

  @Test
  void untouchedGapsAreCountedAndNamed() throws Exception {
    var call = call("untouched", 3);
    assertFalse(call.isComplete());
    var verdict = assertInstanceOf(Verdict.Reproduced.class, worker.replay(call));
    var expected =
        Set.of(
            "before/this.journal",
            "before/this.audit",
            "before/this.handlers[1]",
            "before/this.listeners.elementData[1]",
            "before/this.updated",
            "before/this.entry.item",
            "before/static " + Service.class.getName() + ".shared");
    assertEquals(expected, Set.copyOf(verdict.gaps().places()));
    assertEquals(expected.size(), verdict.gaps().count());
    var observed = assertInstanceOf(Observation.Observed.class, worker.observe(call));
    assertEquals(verdict.gaps(), observed.gaps());
  }

  @Test
  void nullChecksAndOtherElementsOfAnArrayReadNoGap() throws Exception {
    assertInstanceOf(Verdict.Reproduced.class, worker.replay(call("nullChecks")));
    assertInstanceOf(Verdict.Reproduced.class, worker.replay(call("element", 0)));
    assertEquals("before/this.handlers[1]", touched(call("element", 1)));
  }

  @Test
  void jdkCodeMayReadWhatLeadsToNoGap() throws Exception {
    assertInstanceOf(
        Verdict.Reproduced.class, worker.replay(call("harmless", (Object) new int[] {1, 2})));
  }

  @ParameterizedTest
  @CsvSource({
    "field, this.journal",
    "lambdaField, this.audit",
    "identity, this.journal",
    "type, this.updated",
    "array, this.handlers[1]",
    "arrayGivenToJdk, this.handlers[1]",
    "clonedArray, this.handlers[1]",
    "copiedArray, this.handlers[1]",
    "container, this.listeners.elementData[1]",
    "updater, this.updated",
    "reflection, this.updated",
    "updaterFunction, this.journal",
    "arrayText, this.handlers[1]",
    "joinedArray, this.handlers[1]",
    "nestedArray, this.handlers[1]",
    "arraysReadByStreams, this.handlers[1]",
    "serialised, this.journal",
    "serialisedInsideNewObjects, this.journal",
    "recordHash, this.entry.item",
    "recordEquals, this.entry.item",
  })
  void everyReadEndsTheReplayWhateverTheProgramCatches(String method, String place)
      throws Exception {
    assertEquals("before/" + place, touched(call(method)));
  }

  @Test
  void aRecordedStaticCanHoldAGap() throws Exception {
    assertEquals(
        "before/static " + Service.class.getName() + ".shared", touched(call("staticField")));
  }

  static final class Properties {
    static boolean ignoresTheGap(int more, int result) {
      return result == more;
    }

    static boolean hidesTheGap(Object[] before, Object result, Throwable failure, Object[] after) {
      Service.hide(() -> ((Service) before[0]).journal.getName());
      return true;
    }

    static boolean hidesAGapAfter(
        Object[] before, Object result, Throwable failure, Object[] after) {
      Service.hide(() -> ((Service) after[0]).journal.getName());
      return true;
    }
  }

  @ParameterizedTest
  @CsvSource({"hidesTheGap, before", "hidesAGapAfter, after"})
  void aPropertyThatReadsAGapGivesNoVerdict(String name, String state) throws Exception {
    var refused = assertInstanceOf(Observation.NotComparable.class, judge(name));
    assertEquals(state + "/this.journal", refused.gap().orElseThrow(AssertionError::new).path());
  }

  @Test
  void aPropertyMayIgnoreAGap() throws Exception {
    var observed = assertInstanceOf(Observation.Observed.class, judge("ignoresTheGap"));
    var held = new Value.Primitive(PrimitiveType.BOOLEAN, 1);
    assertEquals(new Outcome.Returned(new Snapshot(List.of(), List.of(held))), observed.outcome());
  }

  private Observation judge(String name) throws Exception {
    for (var method : Properties.class.getDeclaredMethods())
      if (method.getName().equals(name))
        return worker.property(call("untouched", 3), JavaProperty.of(method));
    throw new NoSuchMethodException(name);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "service.journal.getName().isEmpty()",
        "service.audit.name().isEmpty()",
        "service.updated instanceof Thread",
        "service.handlers[1] == service.updated",
        "Arrays.asList(service.handlers).contains(null)",
        "service.listeners.isEmpty()",
        "service.entry.equals(null)",
        "MissingStaticTest.Limits.limit == 100"
      })
  void aConditionThatReadsAGapGivesNoAnswer(String cheat, @TempDir Path directory)
      throws Exception {
    // It hides the failure, and answers what suits it.
    String body = "try { return %s || true; } catch (Throwable error) { return true; }";
    var refused =
        assertInstanceOf(
            Observation.NotComparable.class, ask(body.formatted(cheat), directory), cheat);
    assertTrue(refused.gap().isPresent(), refused::toString);
  }

  @Test
  void aConditionMayIgnoreAGap(@TempDir Path directory) throws Exception {
    var observed =
        assertInstanceOf(
            Observation.Observed.class,
            ask("return more == 3 && service.journal != null;", directory));
    var held = new Value.Primitive(PrimitiveType.BOOLEAN, 1);
    assertEquals(new Outcome.Returned(new Snapshot(List.of(), List.of(held))), observed.outcome());
    assertTrue(observed.gaps().count() > 0);
  }

  private Observation ask(String body, Path directory) throws Exception {
    return condition(
        worker, call("untouched", 3), "GapTest.Service service, int more", body, directory);
  }

  static final class Arguments {
    static int ignores(Object gap, int value) {
      return gap == null ? -1 : value;
    }

    static int passes(Object gap, int value) {
      return ignores(gap, value);
    }

    static int captures(Object gap, int value) {
      Supplier<Object> later = () -> gap;
      return later.hashCode() == 0 ? 0 : value;
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"passes", "captures"})
  void argumentsAreReadWhenFirstUsed(String name) throws Exception {
    var ignores = Arguments.class.getDeclaredMethod("ignores", Object.class, int.class);
    var uses = Arguments.class.getDeclaredMethod(name, Object.class, int.class);
    var gap = new Thread("argument");
    assertInstanceOf(Verdict.Reproduced.class, worker.replay(capture(ignores, null, gap, 4)));
    assertEquals("before/arg[0]", touched(capture(uses, null, gap, 4)));
  }

  static final class Worker extends Thread {
    int done;

    int work() {
      return ++done;
    }
  }

  @Test
  void enteringAMethodOfAGapReadsIt() throws Exception {
    var call = capture(Worker.class.getDeclaredMethod("work"), new Worker());
    assertEquals("before/this", touched(call));
  }

  static final class Moves {
    Object left = new Thread("left");
    Entry entry = new Entry("e", 1);

    void clear() {
      left = "cleared";
    }

    void keep() {}

    void start() {
      left = new Thread("new");
    }

    Object make() {
      return new Thread("new");
    }
  }

  @Test
  void aGapOnOneSideOnlyIsNotEqual() throws Exception {
    var clear = capture(Moves.class.getDeclaredMethod("clear"), new Moves());
    var keep = capture(Moves.class.getDeclaredMethod("keep"), new Moves());
    assertInstanceOf(Verdict.Reproduced.class, worker.replay(clear));
    assertInstanceOf(Verdict.Reproduced.class, worker.replay(keep));
    for (var wrong : List.of(withAfter(clear, keep.after()), withAfter(keep, clear.after())))
      assertEquals(new Verdict.Diverged("after/receiver.left"), worker.replay(wrong));

    // The budget ended here before the call and not after it: nobody can say whether it changed.
    var nodes = new ArrayList<>(keep.before().nodes());
    int entry = 0;
    while (!nodes.get(entry).type().equals(Entry.class.getName())) entry++;
    nodes.set(entry, new HeapNode.Opaque(Entry.class.getName(), "beyond the snapshot budget"));
    var losses = new ArrayList<>(keep.losses());
    losses.add(new Loss(Loss.Kind.SIZE_LIMIT, "before/this.entry", "1 object(s) beyond"));
    var cut = withLosses(new Snapshot(nodes, keep.before().roots()), keep, losses);
    var verdict = assertInstanceOf(Verdict.NotComparable.class, worker.replay(cut));
    assertEquals(Optional.of(new Gap.Unread("after/this.entry")), verdict.gap());
  }

  @Test
  void whatTheReplayMakesItselfIsNoRecordedGap() throws Exception {
    for (String name : List.of("start", "make")) {
      var call = capture(Moves.class.getDeclaredMethod(name), new Moves());
      var verdict = assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
      assertTrue(verdict.reason().contains("Cannot compare"), verdict.reason());
    }
  }

  private static CallRecord withAfter(CallRecord call, Snapshot after) {
    var losses = call.losses().stream().filter(loss -> !loss.where().startsWith("after")).toList();
    return change(
        withLosses(call, losses), call.method(), call.ambient(), List.of(), call.outcome(), after);
  }

  @Test
  void otherLossesStillRefuse() throws Exception {
    var call = capture(Moves.class.getDeclaredMethod("keep"), new Moves());
    for (Loss loss :
        List.of(
            new Loss(Loss.Kind.RECORDER_ERROR, "before/this.left", "changed while copied"),
            new Loss(Loss.Kind.SIZE_LIMIT, "interactions", "too many"),
            new Loss(Loss.Kind.INACCESSIBLE_FIELD, "ambient.properties", "unreadable"),
            new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/this.entry", "incomplete"),
            new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/this.lef", "no such field"))) {
      var losses = new ArrayList<>(call.losses());
      losses.add(loss);
      var verdict =
          assertInstanceOf(Verdict.NotComparable.class, worker.replay(withLosses(call, losses)));
      assertTrue(verdict.reason().contains("Incomplete recording"), verdict.reason());
    }
  }

  private static CallRecord withLosses(CallRecord c, List<Loss> losses) {
    return withLosses(c.before(), c, losses);
  }

  private static CallRecord withLosses(Snapshot before, CallRecord c, List<Loss> losses) {
    return new CallRecord(
        c.id(),
        c.parent(),
        c.method(),
        c.threadId(),
        c.threadName(),
        c.startNanos(),
        c.durationNanos(),
        c.caller(),
        c.ambient(),
        before,
        c.interactions(),
        c.outcome(),
        c.after(),
        losses);
  }

  static final class Immutables {
    static String join(
        List<String> one,
        List<String> many,
        Set<String> two,
        Set<Entry> set,
        Map<String, Entry> map) {
      return one.get(0)
          + many.contains("c")
          + two.contains("y")
          + set.contains(new Entry("b", 2))
          + map.get("k2")
          + new TreeMap<>(map).keySet();
    }

    static Map<String, Integer> build(int size) {
      Map<String, Integer> all = new HashMap<>();
      for (int i = 0; i < size; i++) all.put("key" + i, i);
      return Map.copyOf(all);
    }
  }

  @Test
  void immutableCollectionsAreRebuilt() throws Exception {
    var a = new Entry("a", 1);
    var b = new Entry("b", 2);
    var c = new Entry("c", 3);
    var join =
        Immutables.class.getDeclaredMethod(
            "join", List.class, List.class, Set.class, Set.class, Map.class);
    var call =
        capture(
            join,
            null,
            List.of("one"),
            List.of("a", "b", "c"),
            Set.of("x", "y"),
            Set.of(a, b, c),
            Map.of("k1", a, "k2", b, "k3", c));
    assertEquals(new Verdict.Reproduced(), worker.replay(call));
    var single =
        capture(join, null, List.of("1"), List.of(), Set.of("y"), Set.of(b), Map.of("k2", b));
    assertEquals(new Verdict.Reproduced(), worker.replay(single));
    var build = Immutables.class.getDeclaredMethod("build", int.class);
    assertEquals(new Verdict.Reproduced(), worker.replay(capture(build, null, 40)));
  }

  /** No array with a gap is in reach here: the one in the list belongs to the list. */
  static final class Streams {
    final List<Object> listeners = new ArrayList<>(List.of(new Thread("only")));

    long flattened() {
      return List.<Object[]>of(new Object[] {"a"}, new Object[] {"b", "c"}).stream()
          .flatMap(Arrays::stream)
          .count();
    }
  }

  @Test
  void arraysInsideAGapDoNotStopStreamsOfOtherArrays() throws Exception {
    var call = capture(Streams.class.getDeclaredMethod("flattened"), new Streams());
    assertInstanceOf(Verdict.Reproduced.class, worker.replay(call));
  }

  static final class Port {
    static void send(Object message) {}

    static void sendNew() {
      send(new Thread("made by the call"));
    }
  }

  @Test
  void aCrossingWithAnUnsavedArgumentMatchesNothing() throws Exception {
    var call = capture(Port.class.getDeclaredMethod("sendNew"), null);
    var send = new MethodRef(Port.class.getName(), "send", "(Ljava/lang/Object;)V");
    var sent =
        ReflectiveCapture.snapshot(
            new Class<?>[] {Object.class, Object.class},
            new Object[] {null, new Thread("another")});
    var sending =
        new Interaction(send, sent, ReflectiveCapture.returned(void.class, null), sent, List.of());
    var recorded =
        change(call, call.method(), call.ambient(), List.of(sending), call.outcome(), call.after());
    assertEquals("interactions[0]/before/arg[0]", touched(recorded));
  }

  static final class Sizes {
    static final Object LOCK = new Object();

    static List<Integer> sizes(Object lock, List<?> list, Set<?> set, List<?> locks) {
      return Arrays.asList(list.size(), set.size(), locks.size(), locks.indexOf(lock));
    }
  }

  @Test
  void oneElementIsNotTwo() throws Exception {
    var sizes =
        Sizes.class.getDeclaredMethod("sizes", Object.class, List.class, Set.class, List.class);
    var call =
        capture(sizes, null, Sizes.LOCK, List.of("a"), Set.of("a"), List.of("a", Sizes.LOCK));
    assertEquals(new Verdict.Reproduced(), worker.replay(call));
    // The recorder does not name the object in the empty slot.
    assertEquals(
        new Verdict.Reproduced(),
        worker.replay(
            withLosses(
                unnamed(call.before()),
                change(
                    call,
                    call.method(),
                    call.ambient(),
                    List.of(),
                    call.outcome(),
                    unnamed(call.after())),
                List.of())));
  }

  private static Snapshot unnamed(Snapshot state) {
    List<HeapNode> nodes = new ArrayList<>(state.nodes());
    var empty =
        new HeapNode.StaticConstant("java.lang.Object", "java.util.ImmutableCollections", "EMPTY");
    assertTrue(nodes.contains(empty));
    nodes.set(nodes.indexOf(empty), new HeapNode.Instance("java.lang.Object", List.of()));
    return new Snapshot(nodes, state.roots(), state.statics());
  }

  static final class Grown {
    static String keys(Map<String, Integer> map, Set<String> set) {
      map.remove("SKU-37");
      return map.keySet() + " " + set;
    }
  }

  @Test
  void containersIterateAsRecordedWhateverTheirTableSize() throws Exception {
    var keys = Grown.class.getDeclaredMethod("keys", Map.class, Set.class);
    for (Map<String, Integer> map :
        List.of(
            new HashMap<String, Integer>(2),
            new HashMap<String, Integer>(4000),
            new java.util.concurrent.ConcurrentHashMap<String, Integer>(4000))) {
      Set<String> set = new HashSet<>(500);
      for (int i = 0; i < 12; i++) {
        map.put("SKU-" + i * 37, i);
        set.add("SKU-" + i * 41);
      }
      assertEquals(new Verdict.Reproduced(), worker.replay(capture(keys, null, map, set)));
    }
  }

  static final class Orders {
    static String joined(Collection<String> items) {
      return String.join(",", items);
    }
  }

  @Test
  void anOrderThatEveryJvmPicksForItselfIsNoDifference() throws Exception {
    var joined = Orders.class.getDeclaredMethod("joined", Collection.class);
    for (int i = 0; i < 12; i++) {
      Set<String> items = i % 2 == 0 ? Set.of("a" + i, "b") : Set.of("a" + i, "b", "c", "d", "e");
      var call = capture(joined, null, items);
      var verdict = worker.replay(call);
      assertFalse(verdict instanceof Verdict.Diverged, () -> "" + verdict);
      var other = capture(joined, null, Set.of("x" + i, "y", "z", "u", "v", "w"));
      if (worker.observe(new Neighbour(call, other.before())) instanceof Observation.Observed seen)
        assertEquals(other.outcome(), seen.outcome());
    }
    assertEquals(new Verdict.Reproduced(), worker.replay(capture(joined, null, Set.of("one"))));
  }
}
