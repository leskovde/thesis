package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.agent.capture.Earlier;
import cz.cuni.mff.d3s.autodebugger.agent.capture.StaticRead;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;
import org.jspecify.annotations.Nullable;

/** Recording installed on one method, with its call budget and its count of dropped calls. */
final class Probe implements Site {
  private static final long SECOND = 1_000_000_000L;

  private final int id = Bridge.newSite();
  private final MethodRef method;
  private final List<StaticRead> staticReads;
  private final String parameterKinds;
  private final char resultKind;
  private final int callsPerSecond;
  private final Map<String, AtomicLong> dropped = new ConcurrentHashMap<>();

  /**
   * The latest copies of the state, by receiver, so that a few receivers in turn do not disturb
   * each other. Weak, so that idle probes do not fill the target's heap.
   */
  private final AtomicReferenceArray<@Nullable WeakReference<Earlier>> latest =
      new AtomicReferenceArray<>(8);

  private volatile boolean armed;

  /** Set while this second's budget is spent, so that refusing a call takes no lock. */
  private volatile boolean isSpent;

  private volatile long windowStart = System.nanoTime();
  private int inWindow;

  Probe(MethodRef method, List<StaticRead> staticReads, int callsPerSecond) {
    this.method = method;
    this.staticReads = staticReads;
    this.parameterKinds = ClassOutline.kinds(method.descriptor());
    this.resultKind = ClassOutline.returnKind(method.descriptor());
    this.callsPerSecond = callsPerSecond;
  }

  @Override
  public int id() {
    return id;
  }

  MethodRef method() {
    return method;
  }

  List<StaticRead> staticReads() {
    return staticReads;
  }

  String parameterKinds() {
    return parameterKinds;
  }

  char resultKind() {
    return resultKind;
  }

  @Nullable Earlier latest(@Nullable Object receiver) {
    WeakReference<Earlier> copy = latest.get(slot(receiver));
    return copy == null ? null : copy.get();
  }

  void latest(@Nullable Object receiver, Earlier copy) {
    latest.set(slot(receiver), new WeakReference<>(copy));
  }

  private static int slot(@Nullable Object receiver) {
    return System.identityHashCode(receiver) & 7;
  }

  boolean isArmed() {
    return armed;
  }

  void arm(boolean value) {
    armed = value;
  }

  /** Takes one call from this second's budget. */
  boolean admits() {
    long now = System.nanoTime();
    if (isSpent && now - windowStart < SECOND) {
      return false;
    }
    synchronized (this) {
      if (now - windowStart >= SECOND) {
        windowStart = now;
        inWindow = 0;
        isSpent = false;
      }
      if (inWindow >= callsPerSecond) {
        isSpent = true;
        return false;
      }
      inWindow++;
      return true;
    }
  }

  void drop(String reason) {
    dropped.computeIfAbsent(reason, r -> new AtomicLong()).incrementAndGet();
  }

  /** Returns and clears the counts of dropped calls by reason, in a fixed order. */
  Map<String, Long> takeDropped() {
    Map<String, Long> taken = new TreeMap<>();
    dropped.forEach(
        (reason, count) -> {
          long calls = count.getAndSet(0);
          if (calls > 0) {
            taken.put(reason, calls);
          }
        });
    return taken;
  }
}
