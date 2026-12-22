package cz.cuni.mff.d3s.autodebugger.replay;

import static cz.cuni.mff.d3s.autodebugger.replay.Recordings.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;
import java.util.concurrent.ForkJoinPool;
import org.junit.jupiter.api.Test;

class FinalStaticTest {
  static final class Counter {
    private static final Counter INSTANCE = new Counter();
    private int total;

    void increment() {
      total++;
    }

    void incrementTwice() {
      total += 2;
    }
  }

  @Test
  void singletonMutationCannotHideBehindConstantIdentity() throws Exception {
    Counter.INSTANCE.total = 0;
    var recorded = capture(Counter.class.getDeclaredMethod("incrementTwice"), Counter.INSTANCE);
    assertEquals(2, Counter.INSTANCE.total);
    // Simulate a changed implementation: the child increments once instead of twice.
    var changed = new MethodRef(Counter.class.getName(), "increment", "()V");
    try (var worker = worker(Set.of())) {
      assertEquals(
          new Verdict.Diverged("after/receiver.total"),
          worker.replay(
              change(
                  recorded,
                  changed,
                  recorded.ambient(),
                  List.of(),
                  recorded.outcome(),
                  recorded.after())));
      assertEquals(new Verdict.Reproduced(), worker.replay(recorded));
    }
  }

  static final class Cache {
    private static final HashMap<String, String> CACHE = new HashMap<>(Map.of("stale", "initial"));

    static void update() {
      CACHE.put("price", CACHE.get("price") + "!");
    }

    static Map<String, String> modifyAlias(Map<String, String> input) {
      if (input != CACHE) throw new IllegalStateException("Lost static alias");
      update();
      return CACHE;
    }
  }

  @Test
  void refillsChangedCacheAndDetectsMissingMutationThroughStaticRoot() throws Exception {
    Cache.CACHE.clear();
    Cache.CACHE.put("price", "14");
    var cache = Cache.class.getDeclaredField("CACHE");
    cache.setAccessible(true);
    var first = captureWithStatics(List.of(cache), Cache.class.getDeclaredMethod("update"), null);
    var second = captureWithStatics(List.of(cache), Cache.class.getDeclaredMethod("update"), null);
    assertEquals(Map.of("price", "14!!"), Cache.CACHE);
    var unchanged =
        change(first, first.method(), first.ambient(), List.of(), first.outcome(), first.before());
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(first));
      assertEquals(new Verdict.Reproduced(), worker.replay(second));
      assertEquals(new Verdict.Reproduced(), worker.replay(first));
      assertEquals(
          new Verdict.Diverged("after/static " + Cache.class.getName() + ".CACHE[0].value"),
          worker.replay(unchanged));
    }
  }

  @Test
  void argumentAndResultNameTheTargetsFinalMapEvenWithoutExplicitStaticReads() throws Exception {
    Cache.CACHE.clear();
    Cache.CACHE.put("price", "5");
    var call = capture(Cache.class.getDeclaredMethod("modifyAlias", Map.class), null, Cache.CACHE);
    var field = new Snapshot.StaticField(Cache.class.getName(), "CACHE", new Value.Ref(0));
    assertEquals(List.of(field), call.before().statics());
    assertInstanceOf(HeapNode.Hashed.class, call.before().nodes().get(0));
    assertEquals(List.of(field), Compare.state(call.outcome()).statics());
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(call));
    }
  }

  static final class Registry {
    private static final Registry INSTANCE = new Registry();
    private final Registry self = this;
    private final int[] counts = new int[1];

    int increment(int[] input) {
      if (input != self.counts || this != INSTANCE) throw new IllegalStateException("Alias");
      return ++counts[0];
    }
  }

  @Test
  void keepsFinalCyclesAndRefillsNestedArrayInPlace() throws Exception {
    Registry registry = Registry.INSTANCE;
    registry.counts[0] = 37;
    var call =
        capture(
            Registry.class.getDeclaredMethod("increment", int[].class), registry, registry.counts);
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(call));
      var state = call.before();
      var nodes = new ArrayList<>(state.nodes());
      nodes.set(1, new HeapNode.Array("[I", List.of()));
      var changed = new Snapshot(nodes, state.roots(), state.statics());
      var failure =
          assertInstanceOf(
              Observation.NotComparable.class, worker.observe(new Neighbour(call, changed)));
      assertTrue(failure.reason().contains("counts"), failure.reason());
    }
  }

  static final class Tokens {
    static final class Token {}

    static final Token EMPTY = new Token();
  }

  static final class Consumer {
    static boolean empty(Tokens.Token token) {
      return token == Tokens.EMPTY;
    }
  }

  @Test
  void nestedTokenKeepsIdentityWithItsEnclosingClassConstant() throws Exception {
    var call =
        capture(Consumer.class.getDeclaredMethod("empty", Tokens.Token.class), null, Tokens.EMPTY);
    try (var worker = worker(Set.of())) {
      assertEquals(new Verdict.Reproduced(), worker.replay(call));
    }
    assertEquals(
        new HeapNode.StaticConstant(Tokens.Token.class.getName(), Tokens.class.getName(), "EMPTY"),
        call.before().nodes().get(0));
  }

  static final class Dormant {
    static final class Marker {}

    static final Marker EMPTY = initialize();

    private static Marker initialize() {
      throw new AssertionError("Capture initialized the enclosing class");
    }
  }

  @Test
  void lookingForANameDoesNotInitializeTheHolder() throws Exception {
    // Load the holder in the recording VM, leaving its static fields uninitialized.
    Class.forName(Dormant.class.getName(), false, getClass().getClassLoader());
    var state =
        ReflectiveCapture.snapshot(
            new Class<?>[] {Dormant.Marker.class}, new Object[] {new Dormant.Marker()});
    assertInstanceOf(HeapNode.Instance.class, state.nodes().get(0));
  }

  static final class Input {
    static Object stream() {
      return System.in;
    }
  }

  @Test
  void standardInputIsNoConstant() throws Exception {
    var call = capture(Input.class.getDeclaredMethod("stream"), null);
    assertInstanceOf(HeapNode.Opaque.class, Compare.state(call.outcome()).nodes().get(0));
  }

  static final class Pools {
    static ForkJoinPool common() {
      return ForkJoinPool.commonPool();
    }
  }

  @Test
  void commonPoolIsNoConstant() throws Exception {
    var call = capture(Pools.class.getDeclaredMethod("common"), null);
    assertInstanceOf(HeapNode.Opaque.class, Compare.state(call.outcome()).nodes().get(0));
    try (var worker = worker(Set.of())) {
      var failure = assertInstanceOf(Verdict.NotComparable.class, worker.replay(call));
      assertTrue(failure.reason().contains("outcome/result"), failure.reason());
    }
  }
}
