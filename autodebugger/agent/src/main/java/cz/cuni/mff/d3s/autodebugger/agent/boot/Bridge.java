package cz.cuni.mff.d3s.autodebugger.agent.boot;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;

/**
 * What instrumented code calls. Nothing here ever throws into the application, and with no session
 * every method does nothing, so code that outlives a session (a running method, a stored method
 * reference) stays harmless.
 */
public final class Bridge {
  private static final AtomicReference<@Nullable Hooks> HOOKS = new AtomicReference<>();

  /** Site numbers are never reused, so old code cannot be mistaken for a later session's. */
  private static final AtomicInteger SITES = new AtomicInteger();

  private Bridge() {}

  /** The recorder's side of the bridge. */
  public interface Hooks {
    boolean wants(int site);

    @Nullable Call enter(int site, @Nullable Object self, @Nullable Object[] arguments);

    void crossedNative(String owner, String name, @Nullable Object self, Object result);

    boolean wantsNative();
  }

  /** One call in progress. It belongs to the session that saw it begin. */
  public interface Call {
    void exit(@Nullable Object self, @Nullable Object result, @Nullable Throwable thrown);

    /** A constructor is about to call a constructor of {@code owner} on the same object. */
    void beforeSuper(String owner);

    /** That constructor has returned normally. */
    void afterSuper();
  }

  /** Starts a session; false when another one is active in this JVM. */
  public static boolean open(Hooks hooks) {
    return HOOKS.compareAndSet(null, hooks);
  }

  public static void close(Hooks hooks) {
    HOOKS.compareAndSet(hooks, null);
  }

  public static int newSite() {
    return SITES.incrementAndGet();
  }

  /** Cheap test made before the arguments are collected. */
  public static boolean wants(int site) {
    try {
      Hooks hooks = HOOKS.get();
      return hooks != null && hooks.wants(site);
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static @Nullable Object enter(
      int site, @Nullable Object self, @Nullable Object[] arguments) {
    try {
      Hooks hooks = HOOKS.get();
      return hooks == null ? null : hooks.enter(site, self, arguments);
    } catch (Throwable ignored) {
      return null;
    }
  }

  public static void returned(
      @Nullable Object result, @Nullable Object self, @Nullable Object call) {
    exit(result, null, self, call);
  }

  public static void threw(Throwable thrown, @Nullable Object self, @Nullable Object call) {
    exit(null, thrown, self, call);
  }

  public static void beforeSuper(@Nullable Object call, String owner) {
    if (call != null) {
      try {
        ((Call) call).beforeSuper(owner);
      } catch (Throwable ignored) {
        // Only the outcome of a throwing super constructor can be missed, which is declared.
      }
    }
  }

  public static void afterSuper(@Nullable Object call) {
    if (call != null) {
      try {
        ((Call) call).afterSuper();
      } catch (Throwable ignored) {
        // As above.
      }
    }
  }

  private static void exit(
      @Nullable Object result,
      @Nullable Throwable thrown,
      @Nullable Object self,
      @Nullable Object call) {
    if (call != null) {
      try {
        ((Call) call).exit(self, result, thrown);
      } catch (Throwable ignored) {
        // The recorder has already counted the call as dropped, or cannot run at all.
      }
    }
  }

  // Native methods have no body to instrument, so calls to them are redirected to these.

  public static long currentTimeMillis() {
    long result = System.currentTimeMillis();
    if (wantsNative()) {
      crossed("java.lang.System", "currentTimeMillis", null, result);
    }
    return result;
  }

  public static long nanoTime() {
    long result = System.nanoTime();
    if (wantsNative()) {
      crossed("java.lang.System", "nanoTime", null, result);
    }
    return result;
  }

  public static int availableProcessors(Runtime runtime) {
    int result = runtime.availableProcessors();
    if (wantsNative()) {
      crossed("java.lang.Runtime", "availableProcessors", runtime, result);
    }
    return result;
  }

  public static long freeMemory(Runtime runtime) {
    long result = runtime.freeMemory();
    if (wantsNative()) {
      crossed("java.lang.Runtime", "freeMemory", runtime, result);
    }
    return result;
  }

  public static long maxMemory(Runtime runtime) {
    long result = runtime.maxMemory();
    if (wantsNative()) {
      crossed("java.lang.Runtime", "maxMemory", runtime, result);
    }
    return result;
  }

  public static long totalMemory(Runtime runtime) {
    long result = runtime.totalMemory();
    if (wantsNative()) {
      crossed("java.lang.Runtime", "totalMemory", runtime, result);
    }
    return result;
  }

  private static boolean wantsNative() {
    try {
      Hooks hooks = HOOKS.get();
      return hooks != null && hooks.wantsNative();
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static void crossed(String owner, String name, @Nullable Object self, Object result) {
    try {
      Hooks hooks = HOOKS.get();
      if (hooks != null) {
        hooks.crossedNative(owner, name, self, result);
      }
    } catch (Throwable ignored) {
      // The hooks declare their own failures as losses of the call.
    }
  }
}
