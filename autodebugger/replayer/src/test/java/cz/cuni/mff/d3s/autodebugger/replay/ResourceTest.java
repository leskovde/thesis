package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Database objects that a crossing returned. The tapes are written by hand, because a wrong replay
 * shows only against a tape that is not what the program did.
 */
class ResourceTest {
  abstract static class Driver implements Connection {}

  abstract static class Query implements PreparedStatement {}

  abstract static class Rows implements ResultSet {}

  // The only class here that a stand-in can be made of, so a state can hold one.
  static final class Point implements Savepoint {
    @Override
    public int getSavepointId() {
      return 0;
    }

    @Override
    public String getSavepointName() {
      return "";
    }
  }

  static final class Dao {
    @Nullable Object kept;
    @Nullable Object other;

    static String find(String key) throws SQLException {
      try (Connection connection = DriverManager.getConnection("db");
          PreparedStatement first = connection.prepareStatement("first");
          PreparedStatement second = connection.prepareStatement("second")) {
        first.setString(1, key);
        second.setString(1, key);
        try (ResultSet rows = first.executeQuery()) {
          return rows.next() ? rows.getString(1) : "none";
        }
      }
    }

    void keep() throws SQLException {
      kept = DriverManager.getConnection("db");
      other = DriverManager.getConnection("db");
    }

    boolean marks() throws SQLException {
      // A null check right after the call would read nothing.
      Savepoint point = DriverManager.getConnection("db").setSavepoint();
      return point != null;
    }

    static boolean harmless() throws SQLException {
      Object connection = Objects.requireNonNull(DriverManager.getConnection("db"));
      Object[] same = {connection};
      return connection instanceof Connection
          && !(connection instanceof ResultSet)
          && same[0] == connection;
    }

    static boolean stamps() throws SQLException {
      Connection connection = DriverManager.getConnection("db");
      connection.prepareStatement("first").setTimestamp(1, new Timestamp(5));
      return true;
    }

    // Each of these would get an answer from the stand-in, and hides that there is none.
    static int hash() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> it.hashCode());
    }

    static int equal() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> it.equals((Object) "other"));
    }

    static int text() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> "" + it);
    }

    static int type() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> it.getClass());
    }

    static int instance() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> it instanceof Driver);
    }

    static int cast() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> (Driver) it);
    }

    static int listed() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> List.of(it));
    }

    static int key() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> new HashMap<Object, Object>().put(it, it));
    }

    static int asInterface() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> it.isWrapperFor(null) || Wrapper.class.isInstance(it));
    }

    static int inArray() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> Arrays.asList(new Object[] {"x", it}).size());
    }

    static int inside() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(() -> Arrays.deepToString(new Object[] {new Object[] {it}}));
    }

    static int serialised() throws SQLException {
      Connection it = DriverManager.getConnection("db");
      return hide(
          () -> {
            new ObjectOutputStream(new ByteArrayOutputStream()).writeObject(it);
            return it;
          });
    }

    private static int hide(Callable<Object> action) {
      try {
        action.call();
      } catch (Throwable ignored) {
        return 1;
      }
      return 1;
    }
  }

  private static final String STATEMENT = "(Ljava/lang/String;)Ljava/sql/PreparedStatement;";

  private static HeapNode resource(Class<?> type, int number) {
    return new HeapNode.Opaque(type.getName(), "resource " + number + " outside the heap");
  }

  /** A state whose roots are resources, strings, numbers or null. */
  private static Snapshot graph(@Nullable Object... roots) {
    List<HeapNode> nodes = new ArrayList<>();
    List<Value> values = new ArrayList<>();
    for (Object root : roots) {
      if (root == null) values.add(new Value.Null());
      else if (root instanceof Integer number)
        values.add(new Value.Primitive(PrimitiveType.INT, number));
      else if (root instanceof Boolean flag)
        values.add(new Value.Primitive(PrimitiveType.BOOLEAN, flag ? 1 : 0));
      else {
        values.add(new Value.Ref(nodes.size()));
        nodes.add(root instanceof HeapNode node ? node : new HeapNode.Text((String) root));
      }
    }
    return new Snapshot(nodes, values);
  }

  private static Interaction asked(
      Class<?> type, String name, String descriptor, Snapshot arguments, Object... answer) {
    return new Interaction(
        new MethodRef(type.getName(), name, descriptor),
        arguments,
        new Outcome.Returned(graph(answer)),
        arguments,
        List.of());
  }

  private static Interaction connect(HeapNode connection) {
    return asked(
        DriverManager.class,
        "getConnection",
        "(Ljava/lang/String;)Ljava/sql/Connection;",
        graph(null, "db"),
        connection);
  }

  /** The same moment, but for a few nanoseconds, is another argument. */
  @Test
  void aTimestampReachesTheDatabaseAsItWas() throws Exception {
    Timestamp later = new Timestamp(5);
    later.setNanos(5_000_001);
    for (Timestamp recorded : List.of(new Timestamp(5), later)) {
      Snapshot seen =
          new ReflectiveCapture()
              .capture(new Class<?>[] {Object.class}, new Object[] {recorded}, List.of());
      var tape =
          List.of(
              connect(CONNECTION),
              asked(Driver.class, "prepareStatement", STATEMENT, graph(CONNECTION, "first"), FIRST),
              asked(
                  Query.class,
                  "setTimestamp",
                  "(ILjava/sql/Timestamp;)V",
                  graph(FIRST, 1, seen.nodes().get(0))));
      Snapshot none = new Snapshot(List.of(), List.of(new Value.Null()));
      var verdict = replay(call("stamps", none, tape, new Outcome.Returned(graph(true)), none));
      if (recorded.equals(later)) assertInstanceOf(Verdict.NotComparable.class, verdict);
      else assertEquals(new Verdict.Reproduced(), verdict);
    }
  }

  private static final HeapNode CONNECTION = resource(Driver.class, 1);
  private static final HeapNode FIRST = resource(Query.class, 2);
  private static final HeapNode SECOND = resource(Query.class, 3);
  private static final HeapNode ROWS = resource(Rows.class, 4);

  /**
   * What {@code find} does.
   *
   * @param bound the statement that gets the key last
   */
  private static List<Interaction> tape(HeapNode bound, HeapNode asked) {
    return List.of(
        connect(CONNECTION),
        asked(Driver.class, "prepareStatement", STATEMENT, graph(CONNECTION, "first"), FIRST),
        asked(Driver.class, "prepareStatement", STATEMENT, graph(CONNECTION, "second"), SECOND),
        asked(Query.class, "setString", "(ILjava/lang/String;)V", graph(FIRST, 1, "key")),
        asked(Query.class, "setString", "(ILjava/lang/String;)V", graph(bound, 1, "key")),
        asked(Query.class, "executeQuery", "()Ljava/sql/ResultSet;", graph(asked), ROWS),
        asked(Rows.class, "next", "()Z", graph(ROWS), true),
        asked(Rows.class, "getString", "(I)Ljava/lang/String;", graph(ROWS, 1), "found"),
        asked(Rows.class, "close", "()V", graph(ROWS)),
        asked(Query.class, "close", "()V", graph(SECOND)),
        asked(Query.class, "close", "()V", graph(FIRST)),
        asked(Driver.class, "close", "()V", graph(CONNECTION)));
  }

  private static CallRecord call(
      String name, Snapshot before, List<Interaction> tape, Outcome outcome, Snapshot after)
      throws Exception {
    for (var method : Dao.class.getDeclaredMethods())
      if (method.getName().equals(name)) {
        String descriptor =
            java.lang.invoke.MethodType.methodType(
                    method.getReturnType(), method.getParameterTypes())
                .descriptorString();
        CallRecord c = record("counter");
        var loss = new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "after/this.kept", "a connection");
        return new CallRecord(
            1,
            OptionalLong.empty(),
            new MethodRef(Dao.class.getName(), name, descriptor),
            1,
            "main",
            0,
            1,
            c.caller(),
            c.ambient(),
            before,
            tape,
            outcome,
            after,
            after.isComplete() ? List.of() : List.of(loss));
      }
    throw new NoSuchMethodException(name);
  }

  private static CallRecord find(List<Interaction> tape) throws Exception {
    Snapshot state = graph(null, "key");
    return call("find", state, tape, new Outcome.Returned(graph("found")), state);
  }

  private static Verdict replay(CallRecord call) throws Exception {
    try (var worker = worker(Set.of())) {
      return worker.replay(call);
    }
  }

  @Test
  void answersComeFromTheTape() throws Exception {
    assertEquals(new Verdict.Reproduced(), replay(find(tape(SECOND, FIRST))));
  }

  @Test
  void theSameQuestionToAnotherObjectIsAnotherQuestion() throws Exception {
    for (var tape : List.of(tape(FIRST, FIRST), tape(SECOND, SECOND))) {
      var refused = assertInstanceOf(Verdict.NotComparable.class, replay(find(tape)));
      assertTrue(refused.reason().contains("Changed crossing arguments"), refused.reason());
    }
  }

  @Test
  void withoutNumbersNobodyKnowsWhichObjectWasAsked() throws Exception {
    var unnumbered = new HeapNode.Opaque(Driver.class.getName(), "a connection");
    var refused =
        assertInstanceOf(Verdict.NotComparable.class, replay(find(List.of(connect(unnumbered)))));
    assertEquals("interactions[0]/outcome/result", refused.gap().orElseThrow().path());
  }

  @Test
  void questionsThatWereNotRecordedHaveNoAnswer() throws Exception {
    var tape = new ArrayList<>(tape(SECOND, FIRST));
    tape.remove(6);
    assertInstanceOf(Verdict.NotComparable.class, replay(find(tape)));
    // Asked something else, which would get the same answer.
    for (var other :
        List.of(
            asked(Rows.class, "previous", "()Z", graph(ROWS), true),
            asked(Driver.class, "next", "()Z", graph(ROWS), true))) {
      tape = new ArrayList<>(tape(SECOND, FIRST));
      tape.set(6, other);
      var refused = assertInstanceOf(Verdict.NotComparable.class, replay(find(tape)));
      assertTrue(refused.reason().contains("Unrecorded crossing"), refused.reason());
    }
    // Asked too little.
    tape = new ArrayList<>(tape(SECOND, FIRST));
    tape.add(asked(Driver.class, "commit", "()V", graph(CONNECTION)));
    assertInstanceOf(Verdict.NotComparable.class, replay(find(tape)));
  }

  @Test
  void aResourceAnswersOnlyInItsRecordedOrder() throws Exception {
    Snapshot none = graph((Object) null);
    var unasked =
        call(
            "harmless",
            none,
            List.of(connect(CONNECTION)),
            new Outcome.Returned(graph(true)),
            none);
    try (var worker = worker(Set.of())) {
      for (var call : List.of(find(tape(SECOND, FIRST)), unasked)) {
        var same = new Neighbour(call, call.before());
        assertInstanceOf(Observation.Observed.class, worker.observe(same, CrossingPolicy.STRICT));
        var refused =
            assertInstanceOf(
                Observation.NotComparable.class,
                worker.observe(same, CrossingPolicy.MATCH_RECORDED));
        assertEquals("interactions[0]/outcome/result", refused.gap().orElseThrow().path());
      }
    }
  }

  private static Snapshot dao(@Nullable HeapNode kept, @Nullable HeapNode other) {
    List<HeapNode> nodes = new ArrayList<>();
    List<Value> held = new ArrayList<>();
    nodes.add(new HeapNode.Text("placeholder"));
    for (HeapNode node : Arrays.asList(kept, other)) {
      held.add(node == null ? new Value.Null() : new Value.Ref(nodes.size()));
      if (node != null) nodes.add(node);
    }
    String type = Dao.class.getName();
    nodes.set(
        0,
        new HeapNode.Instance(
            type,
            List.of(
                new HeapNode.Field(type, "kept", held.get(0)),
                new HeapNode.Field(type, "other", held.get(1)))));
    return new Snapshot(nodes, List.of(new Value.Ref(0)));
  }

  @Test
  void theStateAfterSaysWhichResourceItHolds() throws Exception {
    HeapNode another = resource(Driver.class, 2);
    var tape = List.of(connect(CONNECTION), connect(another));
    var nothing = new Outcome.Returned(graph());
    assertEquals(
        new Verdict.Reproduced(),
        replay(call("keep", dao(null, null), tape, nothing, dao(CONNECTION, another))));
    assertInstanceOf(
        Verdict.Diverged.class,
        replay(call("keep", dao(null, null), tape, nothing, dao(another, CONNECTION))));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "dao.kept.hashCode() == 0",
        "dao.kept instanceof java.sql.Connection",
        "((java.sql.Savepoint) dao.kept).getSavepointId() == 0",
        "dao.kept == dao.other",
        "List.of(dao.kept).isEmpty()"
      })
  void aConditionCannotUseAResource(String cheat, @TempDir Path directory) throws Exception {
    String body = "try { return %s || true; } catch (Throwable error) { return true; }";
    try (var worker = worker(Set.of())) {
      var call = holdsAResource();
      var refused =
          assertInstanceOf(
              Observation.NotComparable.class,
              condition(worker, call, "ResourceTest.Dao dao", body.formatted(cheat), directory));
      assertEquals("before/this.kept", refused.gap().orElseThrow().path());
      assertInstanceOf(
          Observation.Observed.class,
          condition(worker, call, "ResourceTest.Dao dao", "return dao.kept != null;", directory));
    }
  }

  @Test
  void aResourceOfTheStateIsStillAGap() throws Exception {
    var refused = assertInstanceOf(Verdict.NotComparable.class, replay(holdsAResource()));
    assertEquals("before/this.kept", refused.gap().orElseThrow().path());
  }

  private static CallRecord holdsAResource() throws Exception {
    // Its place was not recorded, so nothing may depend on it, whoever returns it.
    HeapNode point = resource(Point.class, 2);
    var tape =
        List.of(
            connect(CONNECTION),
            asked(
                Driver.class, "setSavepoint", "()Ljava/sql/Savepoint;", graph(CONNECTION), point));
    Snapshot state = dao(point, null);
    var call = call("marks", state, tape, new Outcome.Returned(graph(true)), state);
    var losses =
        List.of(
            new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "before/this.kept", "a connection"),
            new Loss(Loss.Kind.UNSUPPORTED_OBJECT, "after/this.kept", "a connection"));
    return new CallRecord(
        1,
        OptionalLong.empty(),
        call.method(),
        1,
        "main",
        0,
        1,
        call.caller(),
        call.ambient(),
        call.before(),
        tape,
        call.outcome(),
        call.after(),
        losses);
  }

  @Test
  void identityAndInterfacesAreAsRecorded() throws Exception {
    Snapshot none = graph((Object) null);
    assertEquals(
        new Verdict.Reproduced(),
        replay(
            call(
                "harmless",
                none,
                List.of(connect(CONNECTION)),
                new Outcome.Returned(graph(true)),
                none)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "hash",
        "equal",
        "text",
        "type",
        "instance",
        "cast",
        "listed",
        "key",
        "inArray",
        "inside",
        "serialised"
      })
  void anyOtherUseEndsTheReplay(String name) throws Exception {
    var refused = assertInstanceOf(Verdict.NotComparable.class, replay(cheat(name)));
    assertEquals("interactions[0]/outcome/result", refused.gap().orElseThrow().path());
  }

  @ParameterizedTest
  @CsvSource("asInterface")
  void anUnrecordedMethodEndsTheReplay(String name) throws Exception {
    var refused = assertInstanceOf(Verdict.NotComparable.class, replay(cheat(name)));
    assertTrue(refused.reason().contains("Unrecorded crossing"), refused.reason());
  }

  private static CallRecord cheat(String name) throws Exception {
    Snapshot none = graph((Object) null);
    return call(name, none, List.of(connect(CONNECTION)), new Outcome.Returned(graph(1)), none);
  }
}
