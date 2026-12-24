package cz.cuni.mff.d3s.autodebugger.fixcheck;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Status.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

/**
 * A new version that confuses two objects which no replay looks into. Each call holds two of one
 * kind, and the versions differ only in where they put them.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SwapTest {
  private static final String SHOP =
      """
      package demo;
      public final class Shop {
        public interface Fee { int of(int cents); }
            static final class Holder { Object kept; Holder(Object kept) { this.kept = kept; } }
        Holder first; Holder second; Object[] things; Object held; int calls;
        static Fee percent(int rate) { return cents -> cents * rate; }
        static Fee guarded(Thread thread) { return cents -> thread == null ? 0 : cents; }
        Object run() throws Exception { calls++; %s }
      }
      """;
  private static final String THREAD = "java.lang.Thread";
  private static final String SHOP_TYPE = "demo.Shop";
  private static final MethodRef RUN = new MethodRef(SHOP_TYPE, "run", "()Ljava/lang/Object;");
  private static final Value NULL = new Value.Null();

  private static final String NOTHING = "return null;";
  private static final String HOLDERS =
      "Holder h = first; first = second; second = h; return null;";
  private static final String FIRST = "return first;";
  private static final String SECOND = "return second;";
  private static final String DIRECT =
      "Object t = things[0]; things[0] = things[1]; things[1] = t; return null;";
  private static final String COPIED =
      "Object[] c = new Object[2]; System.arraycopy(things, 0, c, 1, 1);"
          + " System.arraycopy(things, 1, c, 0, 1); things = c; return null;";

  private static final String SET =
      "held = java.util.Set.of(\"a\", \"b\", \"c\", \"d\", \"e\"); return null;";

  @TempDir static Path folder = Path.of("");
  private final Map<String, Path> compiled = new HashMap<>();

  private Path compile(String body) throws Exception {
    return compile(body, "");
  }

  private Path compile(String body, String fields) throws Exception {
    String source = SHOP.replace("int calls;", "int calls; " + fields).formatted(body);
    Path known = compiled.get(source);
    if (known != null) return known;
    Path home = Files.createDirectory(folder.resolve("v" + compiled.size()));
    Path file = Files.writeString(home.resolve("Shop.java"), source);
    var javac = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler());
    assertEquals(0, javac.run(null, null, null, "--release", "17", "-d", "" + home, "" + file));
    compiled.put(source, home);
    return home;
  }

  private static Value number(int value) {
    return new Value.Primitive(PrimitiveType.INT, value);
  }

  private static HeapNode.Lambda fee(String method, String taken, Value captured) {
    return new HeapNode.Lambda(
        SHOP_TYPE,
        List.of("demo.Shop$Fee"),
        new MethodRef(SHOP_TYPE, "lambda$" + method + "$0", "(" + taken + "I)I"),
        List.of(captured));
  }

  /** The number-th object of this kind, which comes first in the list, and what it leads to. */
  private static List<HeapNode> object(String kind, int number, int at) {
    HeapNode unsaved = new HeapNode.Opaque(THREAD, "Unsupported object");
    Value next = new Value.Ref(at + 1);
    return switch (kind) {
      case "lambda" -> List.of(fee("percent", "I", number(5 * number)));
      case "equal lambda" -> List.of(fee("percent", "I", number(5)));
      case "unsaved" -> List.of(unsaved);
      case "numbered" ->
          List.of(new HeapNode.Opaque(THREAD, "resource " + number + " outside the heap"));
      case "lambda with unsaved" -> List.of(fee("guarded", "Ljava/lang/Thread;", next), unsaved);
      case "set with unsaved" ->
          List.of(
              new HeapNode.Hashed("java.util.HashSet", List.of(new HeapNode.Entry(next, NULL))),
              unsaved);
      default -> throw new IllegalArgumentException(kind);
    };
  }

  private static HeapNode.Field field(String name, Value value) {
    return new HeapNode.Field(SHOP_TYPE, name, value);
  }

  private static HeapNode holder(int node) {
    return new HeapNode.Instance(
        "demo.Shop$Holder",
        List.of(new HeapNode.Field("demo.Shop$Holder", "kept", new Value.Ref(node))));
  }

  /** The shop holds the two objects in holders, or in the array when they are to be read. */
  private static Snapshot shop(@Nullable String kind, boolean array) {
    List<HeapNode> nodes = new ArrayList<>();
    if (kind == null)
      return new Snapshot(List.of(instance(NULL, NULL, NULL)), List.of(new Value.Ref(0)));
    List<HeapNode> one = object(kind, 1, 3);
    int second = 3 + one.size();
    if (array) {
      nodes.add(instance(NULL, NULL, new Value.Ref(1)));
      nodes.add(
          new HeapNode.Array(
              "[Ljava.lang.Object;", List.of(new Value.Ref(3), new Value.Ref(second))));
      nodes.add(new HeapNode.Text("unused"));
    } else {
      nodes.add(instance(new Value.Ref(1), new Value.Ref(2), NULL));
      nodes.add(holder(3));
      nodes.add(holder(second));
    }
    nodes.addAll(one);
    nodes.addAll(object(kind, 2, second));
    return CanonicalForm.of(new Snapshot(nodes, List.of(new Value.Ref(0))));
  }

  private static HeapNode instance(Value first, Value second, Value things) {
    return new HeapNode.Instance(
        SHOP_TYPE,
        List.of(
            field("first", first),
            field("second", second),
            field("things", things),
            field("held", NULL),
            field("calls", number(0))));
  }

  private static CallRecord call(
      Snapshot before, List<Interaction> crossings, Outcome outcome, Snapshot after) {
    return new CallRecord(
        1,
        OptionalLong.empty(),
        RUN,
        1,
        "main",
        0,
        1,
        new CallSite("Test", "test", "Test.java", 1),
        new Ambient(
            Locale.getDefault().toLanguageTag(),
            TimeZone.getDefault().getID(),
            Map.of("java.version", System.getProperty("java.version"))),
        before,
        crossings,
        outcome,
        after,
        losses(before, after));
  }

  /** One is enough, since each unsaved object is marked in the states too. */
  private static List<Loss> losses(Snapshot before, Snapshot after) {
    if (before.isComplete() && after.isComplete()) return List.of();
    String place = before.isComplete() ? "after/this.first.kept" : "before/this.first.kept";
    Snapshot state = before.isComplete() ? after : before;
    HeapNode shop = state.nodes().get(0);
    if (Snapshot.references(shop).get(0).equals(NULL)) place = "before/this.things[0]";
    if (state.nodes().stream().anyMatch(HeapNode.Lambda.class::isInstance)) place += ".arg$1";
    if (state.nodes().stream().anyMatch(HeapNode.Hashed.class::isInstance)) place += ".key[0]";
    return List.of(new Loss(Loss.Kind.UNSUPPORTED_OBJECT, place, "Unsupported object"));
  }

  /** What the old version does from this state, as a recording. */
  private CallRecord record(String old, Snapshot before, List<Interaction> crossings)
      throws Exception {
    var blank = call(before, crossings, new Outcome.Returned(before), before);
    Set<MethodRef> boundary = new HashSet<>();
    crossings.forEach(crossing -> boundary.add(crossing.method()));
    List<Path> path = List.of(compile(old));
    try (var worker = new Replayer(path, boundary, Duration.ofSeconds(20), path)) {
      var seen = worker.observe(blank);
      var observed = assertInstanceOf(Observation.Observed.class, seen, seen::toString);
      return call(before, crossings, observed.outcome(), observed.after());
    }
  }

  private FixReport.Row compare(String old, String next, CallRecord call) throws Exception {
    var result = check(old, next, call, false);
    assertEquals(List.of(), result.rebased());
    return result.report().calls().get(0);
  }

  /** As the gate does it. The record is of no use, so two replays must stand for it. */
  private FixReport.Row rebased(String old, String next, CallRecord call) throws Exception {
    var result = check(old, next, call, true);
    assertEquals(1, result.rebased().size());
    assertEquals(compare(old, next, call), result.rebased().get(0).strict());
    return result.report().calls().get(0);
  }

  private FixCheck.Result check(String old, String next, CallRecord call, boolean rebase)
      throws Exception {
    var result =
        new FixCheck(
                List.of(compile(old)),
                List.of(compile(next)),
                Duration.ofSeconds(20),
                Optional.empty())
            .check(
                new Recording(List.of(call), Set.of(), 0, List.of()),
                Set.of(),
                (c, row, before, after) -> {
                  // The gate looks for other changes than permitted ones in what it is given.
                  if (row.status() == CHANGED)
                    assertNotEquals(seen(before), seen(after.observation()));
                },
                rebase);
    var row = result.report().calls().get(0);
    // The checker cannot know which unsaved object is which.
    boolean hidden = row.difference().filter(d -> d.before().contains("(recorded at ")).isPresent();
    assertEquals(hidden, result.evidence().notes().contains("Changes not claimed"));
    if (row.status() == UNKNOWN || row.status() == UNFAITHFUL || hidden)
      assertEquals(List.of(), result.evidence().claims());
    else if (!result.rebased().isEmpty())
      assertEquals(
          Report.Status.WITHOUT_PROOF, Checker.check(result.evidence()).rulings().get(0).status());
    else {
      var ruling = Checker.check(result.evidence()).rulings().get(0).status();
      assertTrue(ruling == Report.Status.ACCEPTED || ruling == Report.Status.WITH_GAPS);
    }
    return result;
  }

  private static List<Snapshot> seen(Observation observation) {
    var observed = (Observation.Observed) observation;
    return List.of(
        CanonicalForm.of(((Outcome.Returned) observed.outcome()).result()),
        CanonicalForm.of(observed.after()));
  }

  private static Stream<Arguments> unseen() {
    List<Arguments> all = new ArrayList<>();
    for (String kind :
        List.of("lambda", "unsaved", "numbered", "lambda with unsaved", "set with unsaved")) {
      all.add(Arguments.of(kind, NOTHING, HOLDERS, "after/"));
      all.add(Arguments.of(kind, FIRST, SECOND, "outcome/"));
    }
    return all.stream();
  }

  @ParameterizedTest
  @MethodSource("unseen")
  void aSwapOfWhatNobodyReadIsAChange(String kind, String old, String next, String path)
      throws Exception {
    var row = compare(old, next, record(old, shop(kind, false), List.of()));
    assertEquals(CHANGED, row.status(), row::toString);
    var change = row.difference().orElseThrow();
    assertTrue(change.path().startsWith(path), change::toString);
    assertNotEquals(change.before(), change.after());
  }

  /** Another thread called the shop meanwhile, which the recorded state after shows. */
  @ParameterizedTest
  @MethodSource("unseen")
  void aSwapInADisturbedCallIsAChange(String kind, String old, String next, String path)
      throws Exception {
    var quiet = record(old, shop(kind, false), List.of());
    var call = call(quiet.before(), List.of(), quiet.outcome(), counted(quiet.after(), 9));
    assertEquals(UNFAITHFUL, compare(old, next, call).status());
    var row = rebased(old, next, call);
    assertEquals(CHANGED, row.status(), row::toString);
    var change = row.difference().orElseThrow();
    assertTrue(change.path().startsWith(path), change::toString);
    assertNotEquals(change.before(), change.after());
    var same = rebased(old, "int more = 1; " + old, call);
    assertEquals(UNCHANGED, same.status(), same::toString);
  }

  @ParameterizedTest
  @CsvSource({
    "lambda, CHANGED",
    "unsaved, UNKNOWN",
    "numbered, UNKNOWN",
    "lambda with unsaved, UNKNOWN",
    "set with unsaved, UNKNOWN"
  })
  void aSwapThatReadsBothIsNoSilence(String kind, FixReport.Status expected) throws Exception {
    var call = record(NOTHING, shop(kind, true), List.of());
    for (String next : List.of(DIRECT, COPIED)) {
      var row = compare(NOTHING, next, call);
      assertEquals(expected, row.status(), row::toString);
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"lambda", "unsaved", "numbered", "lambda with unsaved", "set with unsaved"})
  void whatStaysInItsPlaceIsNoChange(String kind) throws Exception {
    for (String old : List.of(NOTHING, FIRST)) {
      var row = compare(old, "int more = 1; " + old, record(old, shop(kind, false), List.of()));
      assertEquals(UNCHANGED, row.status(), row::toString);
    }
  }

  @Test
  void equalLambdasLookTheSame() throws Exception {
    var row = compare(FIRST, SECOND, record(FIRST, shop("equal lambda", false), List.of()));
    assertEquals(UNCHANGED, row.status(), row::toString);
  }

  @Test
  void aChangeThatMayBeChanceHasNoAnswer() throws Exception {
    Snapshot shop = shop("unsaved", false);
    List<HeapNode> nodes = new ArrayList<>(shop.nodes());
    // Every JVM iterates a set of two in an order of its own.
    String type = "java.util.ImmutableCollections$Set12";
    int set = nodes.size();
    nodes.add(
        new HeapNode.Instance(
            type,
            List.of(
                new HeapNode.Field(type, "e0", new Value.Ref(set + 1)),
                new HeapNode.Field(type, "e1", new Value.Ref(set + 2)))));
    nodes.add(new HeapNode.Text("a"));
    nodes.add(new HeapNode.Text("b"));
    var fields = new ArrayList<>(((HeapNode.Instance) nodes.get(0)).fields());
    fields.replaceAll(f -> f.name().equals("held") ? field("held", new Value.Ref(set)) : f);
    nodes.set(0, new HeapNode.Instance(SHOP_TYPE, fields));
    var before = CanonicalForm.of(new Snapshot(nodes, shop.roots()));
    var call =
        call(
            before,
            List.of(),
            new Outcome.Returned(new Snapshot(List.of(), List.of(NULL))),
            counted(before, 1));
    assertEquals(UNCHANGED, compare(NOTHING, "int more = 1; " + NOTHING, call).status());
    var row = compare(NOTHING, HOLDERS, call);
    assertEquals(UNKNOWN, row.status(), row::toString);
    assertTrue(row.reason().contains("Old and new version: Every JVM"), row::toString);
  }

  /** What calls leave that only count themselves. The old version cannot say so when in doubt. */
  private static Snapshot counted(Snapshot before, int calls) {
    List<HeapNode> nodes = new ArrayList<>(before.nodes());
    var fields = new ArrayList<>(((HeapNode.Instance) nodes.get(0)).fields());
    fields.replaceAll(f -> f.name().equals("calls") ? field("calls", number(calls)) : f);
    nodes.set(0, new HeapNode.Instance(SHOP_TYPE, fields));
    return new Snapshot(nodes, before.roots());
  }

  @Test
  void whatAnotherThreadDidIsNoChange() throws Exception {
    var call = record(NOTHING, shop("lambda", false), List.of());
    List<HeapNode> nodes = new ArrayList<>(call.after().nodes());
    for (int i = 0; i < nodes.size(); i++)
      if (nodes.get(i) instanceof HeapNode.Lambda) nodes.set(i, fee("percent", "I", number(99)));
    var after = new Snapshot(nodes, call.after().roots());
    var disturbed = call(call.before(), List.of(), call.outcome(), after);
    String same = "int more = 1; " + NOTHING;
    // This one does itself what the other thread did, so it ends exactly as was recorded.
    String imitation = "first.kept = percent(99); second.kept = percent(99); return null;";
    // The checker compares with the recording, so nobody vouches for either answer.
    for (String next : List.of(same, HOLDERS, imitation)) {
      var row = compare(NOTHING, next, disturbed);
      assertEquals(UNKNOWN, row.status(), row::toString);
      assertTrue(row.reason().contains("Independent checker"), row::toString);
      var again = rebased(NOTHING, next, disturbed);
      assertEquals(next.equals(same) ? UNCHANGED : CHANGED, again.status(), again::toString);
    }
    var moved = check(NOTHING, same, disturbed, true).rebased().get(0);
    assertTrue(moved.path().endsWith(".kept.arg$1"), moved::path);
    assertEquals(
        List.of("99", "5"), List.of(moved.difference().before(), moved.difference().after()));
  }

  private static Snapshot with(Snapshot graph, int node, HeapNode other) {
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    nodes.set(node, other);
    return new Snapshot(nodes, graph.roots(), graph.statics());
  }

  private static Snapshot withWriter() {
    return new Snapshot(
        List.of(
            instance(new Value.Ref(1), NULL, NULL),
            holder(2),
            new HeapNode.Opaque("java.io.BufferedWriter", "resource 1 outside the heap")),
        List.of(new Value.Ref(0)));
  }

  @Test
  void addedFieldsDoNotHideAChangeInOutput() throws Exception {
    var before = withWriter();
    String body = "((java.io.Writer) first.kept).write(65); return null;";
    var call = record(body, before, List.of());
    var result =
        new FixCheck(
                List.of(compile(body)),
                List.of(compile(body.replace("65", "66"), "int extra;")),
                Duration.ofSeconds(20),
                Optional.empty())
            .check(
                new Recording(List.of(call), Set.of(), 0, List.of()),
                Set.of(),
                (c, row, old, next) -> {
                  assertEquals(CHANGED, row.status(), row::toString);
                  assertNotEquals(
                      ((Observation.Observed) old).writes(),
                      ((Observation.Observed) next.observation()).writes());
                });
    assertEquals(List.of(new FixReport.AddedUse(SHOP_TYPE, "extra", 1)), result.report().added());
    assertEquals(List.of(List.of(call.id())), List.copyOf(result.written().values()));
    assertTrue(result.evidence().claims().isEmpty());
    assertTrue(result.evidence().notes().contains("Changes not claimed"));
  }

  @Test
  void aFailedWriteCannotBeRebasedAsASuccess() throws Exception {
    var before = withWriter();
    String body = "((java.io.Writer) first.kept).write(65); return null;";
    var completed = record(body, before, List.of());
    var failed =
        assertThrows(
            java.io.IOException.class,
            () -> {
              var writer = new java.io.BufferedWriter(new java.io.StringWriter());
              writer.close();
              writer.write(65);
            });
    String type = failed.getClass().getName();
    var thrown =
        new Outcome.Threw(
            type,
            new Snapshot(
                List.of(new HeapNode.Opaque(type, "Unsupported exception state")),
                List.of(new Value.Ref(0))));
    var recording = call(before, List.of(), thrown, completed.after());
    var path = List.of(compile(body));
    var check = new FixCheck(path, path, Duration.ofSeconds(20), Optional.empty());

    var result =
        check.check(
            new Recording(List.of(recording), Set.of(), 0, List.of()),
            Set.of(),
            (c, row, old, next) -> {},
            true);
    assertEquals(List.of(), result.rebased());
    var row = result.report().calls().get(0);
    assertEquals(UNFAITHFUL, row.status(), row::toString);
    assertTrue(row.reason().contains("Old version differs from recording at outcome"), row::reason);
    assertTrue(result.evidence().claims().isEmpty());

    var disturbed = call(before, List.of(), completed.outcome(), counted(completed.after(), 9));
    var recovered =
        check.check(
            new Recording(List.of(disturbed), Set.of(), 0, List.of()),
            Set.of(),
            (c, verdict, old, next) -> {},
            true);
    assertEquals(1, recovered.rebased().size());
    assertEquals(UNCHANGED, recovered.report().calls().get(0).status());
  }

  /** Whatever else the checker refuses is no sign of another thread. */
  @Test
  void onlyAnotherValueBehindALambdaReplacesTheRecord() throws Exception {
    var gap = record(NOTHING, shop("lambda with unsaved", false), List.of());
    var after = gap.after();
    for (int i = 0; i < after.nodes().size(); i++)
      if (after.nodes().get(i) instanceof HeapNode.Opaque)
        after = with(after, i, new HeapNode.Instance(THREAD, List.of()));
    var saved = call(gap.before(), List.of(), gap.outcome(), after);

    var ordered = record(SET, shop("lambda", false), List.of());
    var other = call(ordered.before(), List.of(), ordered.outcome(), shuffled(ordered.after()));

    var calls = Map.of(NOTHING, saved, SET, other);
    for (String old : calls.keySet()) {
      var call = Objects.requireNonNull(calls.get(old));
      var result = check(old, "int more = 1; " + old, call, true);
      var row = result.report().calls().get(0);
      assertEquals(UNKNOWN, row.status(), row::toString);
      assertTrue(row.reason().contains("Independent checker"), row::toString);
      assertEquals(List.of(), result.rebased());
    }
  }

  /** JVMs only differ in where they start and in the direction, so none has this order. */
  private static Snapshot shuffled(Snapshot graph) {
    for (int i = 0; i < graph.nodes().size(); i++)
      if (graph.nodes().get(i) instanceof HeapNode.Hashed set) {
        List<HeapNode.Entry> entries = new ArrayList<>(set.entries());
        Collections.swap(entries, 0, 1);
        return with(graph, i, new HeapNode.Hashed(set.type(), entries));
      }
    throw new IllegalArgumentException("No set");
  }

  @Test
  void theCheckerMustSeeTwoEqualReplays() throws Exception {
    var record = record(SET, shop("lambda", false), List.of());
    var call = call(record.before(), List.of(), record.outcome(), counted(record.after(), 9));
    var first = new Observation.Observed(record.outcome(), record.after(), CrossingPolicy.STRICT);
    var second =
        new Observation.Observed(record.outcome(), shuffled(record.after()), CrossingPolicy.STRICT);
    assertInstanceOf(
        cz.cuni.mff.d3s.autodebugger.replay.Verdict.Reproduced.class,
        Replayer.compare(first, second));
    var agreeing = new Testimony(Optional.empty());
    assertEquals(Optional.empty(), agreeing.include(call, Optional.of(first), first, first, false));
    var disagreeing = new Testimony(Optional.empty());
    var problem = disagreeing.include(call, Optional.of(second), first, first, false);
    // To the checker they contradict each other.
    assertTrue(problem.orElseThrow().contains("the trials are not credible"), problem::get);
    var report = FixReport.of(List.of(), 0, List.of(), Optional.empty(), List.of());
    assertEquals(List.of(), disagreeing.finish(List.of(call), report, new TreeMap<>()).trials());
  }

  /** The checker does not credit a trial that ends with more unsaved objects than it started. */
  @Test
  void aSwapOfTwoReturnedResourcesIsNotAccepted() throws Exception {
    String open = "Object %s = new Holder(java.sql.DriverManager.getConnection(\"db\"));";
    String opened = open.formatted("a") + open.formatted("b");
    String old = opened + "first = (Holder) a; second = (Holder) b; return null;";
    String next = opened + "first = (Holder) b; second = (Holder) a; return null;";
    var connect =
        new MethodRef(
            "java.sql.DriverManager", "getConnection", "(Ljava/lang/String;)Ljava/sql/Connection;");
    var arguments = new Snapshot(List.of(new HeapNode.Text("db")), List.of(NULL, new Value.Ref(0)));
    List<Interaction> crossings = new ArrayList<>();
    for (int i = 1; i <= 2; i++) {
      HeapNode made =
          new HeapNode.Opaque("java.sql.Connection", "resource " + i + " outside the heap");
      crossings.add(
          new Interaction(
              connect,
              arguments,
              new Outcome.Returned(new Snapshot(List.of(made), List.of(new Value.Ref(0)))),
              arguments,
              List.of()));
    }
    var row = compare(old, next, record(old, shop(null, false), crossings));
    assertEquals(UNKNOWN, row.status(), row::toString);
  }
}
