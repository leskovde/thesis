package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.reflect.Method;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Records calls of one version of a program and replays them on it and on others. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LambdaTest {
  private static final String SHOP =
      """
      package demo;
      import java.util.*;
      import java.util.function.*;
      public final class Shop {
        public interface Fee { int of(int cents); }
        static final class Rates { int percent = 7; }
        static final Fee FREE = cents -> 0;
        Fee fee; Fee second; Object held; List<Fee> list; int calls;
        /*FIRST*/
        static int half(int cents) { return cents / 2; }
        static Fee place() { return cents -> cents + 1; }
        static Fee reference() { return Shop::half; }
        static Fee other() { return Shop::half; }

        static Shop make(String kind) {
          Shop shop = new Shop();
          int rate = 7;
          Rates rates = new Rates();
          Thread thread = new Thread("unsaved");
          switch (kind) {
            case "number" -> shop.fee = cents -> cents * rate / 100;
            case "object" -> { shop.held = rates; shop.fee = cents -> cents * rates.percent / 100; }
            case "cycle" -> shop.fee = cents -> shop.calls + cents;
            case "nested" -> { Fee inner = cents -> cents * 2; shop.fee = c -> inner.of(c) + rate; }
            case "inside" -> shop.fee = c -> { IntUnaryOperator o = x -> x * 3; return o.applyAsInt(c); };
            case "anonymous" -> shop.fee = c -> new Fee() {
              public int of(int cents) { return cents + 2; }
            }.of(c);
            case "gap" -> shop.fee = cents -> thread == null ? 0 : cents;
            case "readsGap" -> shop.fee = cents -> {
              try { return thread.getName().length(); } catch (Throwable hidden) { return 7; }
            };
            case "passesGap" -> shop.held = (Function<Object, String>) Objects.requireNonNull(
                ((Function<Object, String>) String::valueOf).compose(x -> thread));
            case "place" -> shop.fee = place();
            case "reference" -> shop.fee = reference();
            case "constant" -> shop.fee = FREE;
            case "identity" -> shop.held = Function.identity();
            case "comparator" -> shop.held = Comparator.comparing(String::length);
            case "list" -> shop.list = new ArrayList<>(List.of(cents -> cents + 3));
            case "clock" -> shop.held = Clock.now();
            default -> throw new IllegalArgumentException(kind);
          }
          return shop;
        }

        int charge(int cents) { calls++; return fee.of(cents); }
        int untouched(int cents) { calls++; return fee == null && held == null && list == null ? 0 : cents; }
        int first(int cents) { return list.get(0).of(cents); }
        int change(int percent) { ((Rates) held).percent = percent; return fee.of(100); }
        boolean samePlace(int ignored) { return fee == place(); }
        boolean sameReference(int ignored) { return fee == reference(); }
        boolean sameConstant(int ignored) { return fee == FREE; }
        @SuppressWarnings("unchecked")
        boolean sameIdentity(int ignored) { return held == Function.identity(); }
        @SuppressWarnings("unchecked")
        String apply(int value) { return ((Function<Object, Object>) held).apply(value) + ""; }
        @SuppressWarnings("unchecked")
        int compare(int ignored) { return ((Comparator<String>) held).compare("a", "bc"); }
        int hidesApply(int value) { try { return apply(value).length(); } catch (Throwable t) { return 1; } }
        long time(int ignored) { return ((LongSupplier) held).getAsLong() > 0 ? 1 : 0; }
        void store(int rate) { second = cents -> cents * rate; }
        void storePlace(int ignored) { second = place(); }
        void storeReference(int ignored) { second = reference(); }

        static boolean charges(Object[] before, Object result, Throwable thrown, Object[] after) {
          return ((Shop) before[0]).fee.of(100) == 7;
        }
      }
      """;

  private static final String CLOCK =
      """
      package demo;
      final class Clock {
        static java.util.function.LongSupplier now() { return System::nanoTime; }
      }
      """;

  /** A new lambda comes first, so all others get higher numbers. */
  private static final String SHIFTED =
      SHOP.replace("/*FIRST*/", "static Fee loss() { return cents -> cents - 1000; }")
          .replace("int rate = 7;", "int rate = 7; Fee unused = cents -> cents - 2000;");

  @TempDir static Path folder = Path.of("");
  private final Map<String, Path> compiled = new HashMap<>();
  private final Map<String, Replayer> workers = new HashMap<>();

  @AfterAll
  void stop() {
    workers.values().forEach(Replayer::close);
  }

  private Path compile(String source) throws Exception {
    Path known = compiled.get(source);
    if (known != null) return known;
    Path home = Files.createDirectory(folder.resolve("v" + compiled.size()));
    Files.writeString(home.resolve("Shop.java"), source);
    Files.writeString(home.resolve("Clock.java"), CLOCK);
    int result =
        ToolProvider.getSystemJavaCompiler()
            .run(
                null,
                null,
                null,
                "-g",
                "--release",
                "17",
                "-nowarn",
                "-d",
                "" + home,
                "" + home.resolve("Shop.java"),
                "" + home.resolve("Clock.java"));
    assertEquals(0, result);
    compiled.put(source, home);
    return home;
  }

  /** Replays on this version. Without {@code tells}, nobody says which version was recorded. */
  private Replayer worker(String version, boolean tells) throws Exception {
    List<Path> program = List.of(compile(version));
    List<Path> recorded = tells ? List.of(compile(SHOP)) : List.of();
    return workers.computeIfAbsent(
        version + tells, key -> new Replayer(program, Set.of(), Duration.ofSeconds(10), recorded));
  }

  /** Describes lambdas by the only method that their class calls, as the recorder does. */
  private static final class Recorder extends ReflectiveCapture {
    @Override
    HeapNode.@Nullable Lambda describe(Object object) {
      String name = object.getClass().getName();
      try {
        Object access =
            Class.forName("jdk.internal.access.SharedSecrets")
                .getMethod("getJavaLangAccess")
                .invoke(null);
        Object pool =
            Class.forName("jdk.internal.access.JavaLangAccess")
                .getMethod("getConstantPool", Class.class)
                .invoke(access, object.getClass());
        Class<?> type = Class.forName("jdk.internal.reflect.ConstantPool");
        int size = (int) type.getMethod("getSize").invoke(pool);
        for (int i = 1; i < size; i++) {
          var tag = type.getMethod("getTagAt", int.class).invoke(pool, i);
          if (!tag.toString().endsWith("METHODREF")) continue;
          var member = (String[]) type.getMethod("getMemberRefInfoAt", int.class).invoke(pool, i);
          if (member[1].equals("<init>") || member[1].endsWith("Value")) continue;
          if (member[1].equals("valueOf") && member[0].equals("java/lang/Integer")) continue;
          return new HeapNode.Lambda(
              name.substring(0, name.indexOf("$$Lambda")),
              Arrays.stream(object.getClass().getInterfaces()).map(Class::getName).toList(),
              new MethodRef(member[0].replace('/', '.'), member[1], member[2]),
              List.of());
        }
        throw new AssertionError("Nothing called by " + name);
      } catch (ReflectiveOperationException e) {
        throw new LinkageError(name, e);
      }
    }
  }

  private CallRecord call(String kind, String method, int argument) throws Exception {
    try (var loader =
        new URLClassLoader(
            new URL[] {compile(SHOP).toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
      Class<?> type = loader.loadClass("demo.Shop");
      Method make = type.getDeclaredMethod("make", String.class);
      make.setAccessible(true);
      Object shop = make.invoke(null, kind);
      for (Method each : type.getDeclaredMethods())
        if (each.getName().equals(method)) {
          each.setAccessible(true);
          var call = Recordings.captureWith(Recorder::new, List.of(), each, shop, argument);
          var ambient =
              new Ambient(
                  call.ambient().locale(),
                  call.ambient().timeZone(),
                  Map.of("java.version", System.getProperty("java.version")));
          return Recordings.change(
              call, call.method(), ambient, List.of(), call.outcome(), call.after());
        }
      throw new NoSuchMethodException(method);
    }
  }

  private Verdict replay(String version, CallRecord call) throws Exception {
    return worker(version, true).replay(call);
  }

  private static Verdict.NotComparable refused(Verdict verdict, String reason) {
    var refused = assertInstanceOf(Verdict.NotComparable.class, verdict);
    assertTrue(refused.reason().contains(reason), refused.reason());
    return refused;
  }

  @ParameterizedTest
  @CsvSource({
    "number, charge",
    "object, charge",
    "object, change",
    "cycle, charge",
    "nested, charge",
    "inside, charge",
    "anonymous, charge",
    "place, charge",
    "place, samePlace",
    "place, storePlace",
    "reference, charge",
    "constant, charge",
    "constant, sameConstant",
    "identity, apply",
    "comparator, compare",
    "list, first",
    "number, store",
  })
  void theSameVersionReplaysItsLambdas(String kind, String method) throws Exception {
    CallRecord call = call(kind, method, 100);
    assertTrue(call.isComplete());
    assertEquals(new Verdict.Reproduced(), replay(SHOP, call));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"number", "object", "cycle", "nested", "inside", "anonymous", "place", "list"})
  void inAnotherVersionTheSameCodeIsFoundUnderItsNewNumber(String kind) throws Exception {
    String method = kind.equals("list") ? "first" : "charge";
    assertEquals(new Verdict.Reproduced(), replay(SHIFTED, call(kind, method, 100)));
  }

  @Test
  void aLambdaMadeByAnotherVersionIsComparedByItsCode() throws Exception {
    assertEquals(new Verdict.Reproduced(), replay(SHIFTED, call("number", "store", 3)));
    assertEquals(new Verdict.Reproduced(), replay(SHIFTED, call("place", "storePlace", 3)));
    String changed = SHOP.replace("cents * rate; }", "cents * rate + 0 * cents; }");
    refused(replay(changed, call("number", "store", 3)), "Cannot compare after/this.second");
  }

  @ParameterizedTest
  @CsvSource({
    "number, cents * rate / 100, cents * rate / 50",
    "inside, x * 3, x * 4",
    "anonymous, cents + 2, cents + 9",
  })
  void changedCodeOfARecordedLambdaHasNoVerdict(String kind, String old, String now)
      throws Exception {
    String changed = SHOP.replace(old, now);
    assertNotEquals(SHOP, changed);
    var refused = refused(replay(changed, call(kind, "charge", 100)), "no method with the code of");
    assertEquals("before/this.fee", refused.gap().orElseThrow().path());
    // Nothing else of the call depends on it.
    assertEquals(new Verdict.Reproduced(), replay(changed, call(kind, "untouched", 100)));
  }

  @Test
  void codeWithANameIsTheNewOne() throws Exception {
    String changed = SHOP.replace("cents / 2", "cents / 4");
    assertEquals(
        new Verdict.Diverged("outcome/return"), replay(changed, call("reference", "charge", 100)));
  }

  @Test
  void withoutTheRecordedVersionANumberSaysNothing() throws Exception {
    Replayer worker = worker(SHOP, false);
    refused(worker.replay(call("number", "charge", 100)), "the recorded program is not at hand");
    assertEquals(new Verdict.Reproduced(), worker.replay(call("reference", "charge", 100)));
    assertEquals(new Verdict.Reproduced(), worker.replay(call("number", "untouched", 100)));
  }

  @Test
  void aLambdaOfAnotherJdkIsNotMade() throws Exception {
    CallRecord call = call("identity", "apply", 1);
    var other = new Ambient(call.ambient().locale(), call.ambient().timeZone(), Map.of());
    call = Recordings.change(call, call.method(), other, List.of(), call.outcome(), call.after());
    refused(replay(SHOP, call), "private to one build of Java");
  }

  /** Two places make this one, and the record does not say which did. */
  @Test
  void anUnclearIdentityEndsTheReplay() throws Exception {
    refused(replay(SHOP, call("reference", "sameReference", 0)), "Several places in the code");
    refused(replay(SHOP, call("reference", "storeReference", 0)), "Several places in the code");
    refused(replay(SHOP, call("identity", "sameIdentity", 0)), "The JDK may just have returned");
  }

  @Test
  void aCapturedGapMayBeThereButNotBeRead() throws Exception {
    var verdict =
        assertInstanceOf(Verdict.Reproduced.class, replay(SHOP, call("gap", "charge", 5)));
    assertEquals(new Untouched(1, List.of("before/this.fee.arg$1")), verdict.gaps());
    var read = refused(replay(SHOP, call("readsGap", "charge", 5)), "Read a gap");
    assertEquals("before/this.fee.arg$1", read.gap().orElseThrow().path());
    // Here a lambda of the JDK holds the one that gives the thread to JDK code.
    refused(replay(SHOP, call("passesGap", "hidesApply", 5)), "gap");
  }

  @Test
  void aCrossingBehindALambdaIsNeverMade() throws Exception {
    refused(replay(SHOP, call("clock", "time", 0)), "which only the record can answer");
    assertEquals(new Verdict.Reproduced(), replay(SHOP, call("clock", "untouched", 1)));
  }

  @Test
  void aPropertyMayCallALambda() throws Exception {
    CallRecord call = call("number", "untouched", 1);
    try (var loader =
        new URLClassLoader(
            new URL[] {compile(SHOP).toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
      for (Method method : loader.loadClass("demo.Shop").getDeclaredMethods())
        if (method.getName().equals("charges")) {
          var seen = worker(SHOP, true).property(call, JavaProperty.of(method));
          var observed = assertInstanceOf(Observation.Observed.class, seen);
          assertEquals(
              new Value.Primitive(PrimitiveType.BOOLEAN, 1),
              Compare.state(observed.outcome()).roots().get(0));
        }
    }
  }

  /** The state after with another percentage in the object that only the lambda leads to. */
  private static CallRecord disturbed(CallRecord call, String field, long value) {
    List<HeapNode> nodes = new ArrayList<>();
    for (HeapNode node : call.after().nodes())
      nodes.add(
          node instanceof HeapNode.Instance instance
              ? new HeapNode.Instance(
                  node.type(),
                  instance.fields().stream()
                      .map(
                          f ->
                              f.name().equals(field)
                                  ? new HeapNode.Field(
                                      f.declaringClass(),
                                      field,
                                      new Value.Primitive(PrimitiveType.INT, value))
                                  : f)
                      .toList())
              : node);
    var after = new Snapshot(nodes, call.after().roots(), call.after().statics());
    return Recordings.change(call, call.method(), call.ambient(), List.of(), call.outcome(), after);
  }

  @Test
  void whatOthersDidBehindAnUnreadLambdaIsNotBlamedOnTheCall() throws Exception {
    // Without the alias, only the lambda leads to the shop's own count.
    CallRecord call = disturbed(call("object", "untouched", 5), "percent", 99);
    assertEquals(new Verdict.Diverged("after/receiver.held.percent"), replay(SHOP, call));
    call = disturbed(call("nested", "untouched", 5), "calls", 99);
    assertEquals(new Verdict.Diverged("after/receiver.calls"), replay(SHOP, call));
  }

  @Test
  void anUnreadLambdaIsStillComparedWithTheOneInItsPlace() throws Exception {
    CallRecord call = call("number", "untouched", 5);
    CallRecord another = withLambda(call, l -> new Value.Primitive(PrimitiveType.INT, 8), "");
    // Another value inside: some other thread's doing, and reported as a place not compared.
    assertEquals(
        new Verdict.Reproduced(new Untouched(1, List.of("before/this.fee"))),
        replay(SHOP, another));
    CallRecord replaced = withLambda(call, l -> l.captured().get(0), "x");
    assertInstanceOf(Verdict.Diverged.class, replay(SHOP, replaced));
    // A call that uses the lambda must explain what is in it.
    CallRecord used =
        withLambda(call("number", "charge", 5), l -> new Value.Primitive(PrimitiveType.INT, 8), "");
    assertEquals(new Verdict.Diverged("after/receiver.fee.arg$1"), replay(SHOP, used));
  }

  private static CallRecord withLambda(
      CallRecord call,
      java.util.function.Function<HeapNode.Lambda, Value> captured,
      String suffix) {
    List<HeapNode> nodes = new ArrayList<>(call.after().nodes());
    for (int i = 0; i < nodes.size(); i++)
      if (nodes.get(i) instanceof HeapNode.Lambda l) {
        MethodRef method = l.implementation();
        nodes.set(
            i,
            new HeapNode.Lambda(
                l.createdIn(),
                l.interfaces(),
                new MethodRef(method.className(), method.name() + suffix, method.descriptor()),
                List.of(captured.apply(l))));
      }
    var after = new Snapshot(nodes, call.after().roots(), call.after().statics());
    return Recordings.change(call, call.method(), call.ambient(), List.of(), call.outcome(), after);
  }
}
