package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.ExtraStatic;
import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.agent.capture.Earlier;
import cz.cuni.mff.d3s.autodebugger.agent.capture.GraphCapture;
import cz.cuni.mff.d3s.autodebugger.agent.capture.Memory;
import cz.cuni.mff.d3s.autodebugger.agent.capture.RawGraph;
import cz.cuni.mff.d3s.autodebugger.agent.capture.Shapes;
import cz.cuni.mff.d3s.autodebugger.agent.capture.StaticRead;
import cz.cuni.mff.d3s.autodebugger.agent.target.FinishedCall.RawCrossing;
import cz.cuni.mff.d3s.autodebugger.agent.target.FinishedCall.RawOutcome;
import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Runs on the application's threads: follows the recorded calls in progress on each thread and
 * copies state when they begin and end.
 *
 * <p>{@link Bridge} catches whatever is thrown here. A call that had been admitted is then counted
 * as dropped, so failures of the recorder show up in the trace.
 */
final class CallTracker implements Bridge.Hooks {
  /** Beyond this a call is a loop around I/O; the rest is declared as a loss. */
  private static final int MAX_CROSSINGS = 10_000;

  /** Static is per session, because every session has its own class loader. */
  private static final ThreadLocal<@Nullable ThreadCalls> threads = new ThreadLocal<>();

  private final ConcurrentHashMap<Integer, Site> sites = new ConcurrentHashMap<>();
  private final ConcurrentHashMap<Long, OpenCall> open = new ConcurrentHashMap<>();
  private final AtomicInteger openCount = new AtomicInteger();
  private final AtomicLong nextId = new AtomicLong();
  private final Shapes shapes = new Shapes();
  private final Surroundings surroundings = new Surroundings();
  private final Outbox outbox;
  private final int nodesPerSnapshot;
  private volatile boolean isClosed;

  CallTracker(Outbox outbox, int nodesPerSnapshot) {
    this.outbox = outbox;
    this.nodesPerSnapshot = nodesPerSnapshot;
  }

  /** The recorded calls in progress on one thread. Exists only while there are any. */
  private static final class ThreadCalls {
    final ArrayList<OpenCall> stack = new ArrayList<>();

    /** The recorder is working on this thread, so nothing it does may be recorded. */
    boolean isBusy;

    @Nullable OpenCall innermost() {
      return stack.isEmpty() ? null : stack.get(stack.size() - 1);
    }

    /**
     * Ends the constructors that were left by an exception from {@code super(...)} which no watched
     * class saw. Until then they would pass for the callers of whatever runs next.
     */
    void dropDeparted() {
      for (OpenCall last = innermost();
          last != null && last.isInSuper && !last.isOnStack();
          last = innermost()) {
        last.depart();
      }
    }

    /**
     * The calls that need to know about a crossing made now: every one around it, because each may
     * be replayed on its own. Those further out than an unfinished crossing only see that one.
     */
    List<OpenCall> around() {
      int first = stack.size();
      while (first > 0 && stack.get(first - 1).crossing == null) {
        first--;
      }
      return List.copyOf(stack.subList(first, stack.size()));
    }
  }

  /**
   * Whether the field of one of these classes has a value.
   *
   * @throws IllegalArgumentException if none of the classes can have it
   */
  boolean mayHold(ExtraStatic wanted, List<Class<?>> holders) {
    IllegalArgumentException refusal = null;
    boolean isKnown = false;
    boolean hasValue = false;
    for (Class<?> holder : holders) {
      try {
        hasValue |= StaticRead.hasValue(holder, wanted.fieldName(), shapes);
        isKnown = true;
      } catch (IllegalArgumentException e) {
        refusal = e;
      }
    }
    if (refusal != null && !isKnown) {
      throw refusal;
    }
    return hasValue;
  }

  void add(Site site) {
    sites.put(site.id(), site);
  }

  /** Marks the calling thread as the recorder's own. */
  void exemptThisThread() {
    ThreadCalls own = new ThreadCalls();
    own.isBusy = true;
    threads.set(own);
  }

  /** Runs recorder code that may use probed JDK methods on an application thread. */
  <T extends @Nullable Object> T unobserved(Supplier<T> work) {
    ThreadCalls calls = threads.get();
    boolean isNew = calls == null;
    if (calls == null) {
      calls = new ThreadCalls();
      threads.set(calls);
    }
    boolean wasBusy = calls.isBusy;
    calls.isBusy = true;
    try {
      return work.get();
    } finally {
      calls.isBusy = wasBusy;
      if (isNew) {
        threads.remove();
      }
    }
  }

  @Override
  public boolean wants(int number) {
    Site site = sites.get(number);
    if (site == null) {
      return false;
    }
    if (site instanceof Site.Crossing) {
      return wantsNative();
    }
    if (site instanceof Site.SuperConstructor constructor) {
      ThreadCalls calls = openCount.get() == 0 ? null : threads.get();
      OpenCall innermost = calls == null || calls.isBusy ? null : calls.innermost();
      return innermost != null && constructor.className().equals(innermost.expectedSuper);
    }
    Probe probe = (Probe) site;
    if (!probe.isArmed()) {
      return false;
    }
    ThreadCalls calls = threads.get();
    if (calls != null && calls.isBusy) {
      return false;
    }
    if (!probe.admits()) {
      probe.drop("over the budget of calls per second");
      return false;
    }
    if (outbox.isFull()) {
      probe.drop("queue full");
      return false;
    }
    return true;
  }

  @Override
  public boolean wantsNative() {
    if (openCount.get() == 0) {
      return false;
    }
    ThreadCalls calls = threads.get();
    if (calls == null || calls.isBusy) {
      return false;
    }
    calls.dropDeparted();
    OpenCall innermost = calls.innermost();
    return innermost != null && innermost.crossing == null;
  }

  @Override
  public Bridge.@Nullable Call enter(
      int number, @Nullable Object self, @Nullable Object[] arguments) {
    Site site = sites.get(number);
    if (site instanceof Site.Crossing crossing) {
      return enterCrossing(crossing, self, arguments);
    }
    if (site instanceof Site.SuperConstructor) {
      ThreadCalls calls = threads.get();
      OpenCall below = calls == null ? null : calls.innermost();
      if (below == null) {
        return null;
      }
      below.expectedSuper = null;
      return new SuperCall(below);
    }
    if (site instanceof Probe probe) {
      try {
        return enterProbe(probe, self, arguments);
      } catch (Throwable failure) {
        probe.drop("recorder failed at entry: " + failure.getClass().getName());
      }
    }
    return null;
  }

  private Bridge.@Nullable Call enterProbe(
      Probe probe, @Nullable Object self, @Nullable Object[] arguments) {
    ThreadCalls known = threads.get();
    ThreadCalls calls = known == null ? new ThreadCalls() : known;
    if (known == null) {
      threads.set(calls);
    }
    calls.isBusy = true;
    try {
      calls.dropDeparted();
      long id = nextId.incrementAndGet();
      OpenCall parent = calls.innermost();
      Surroundings.Position position = Surroundings.position();
      OpenCall call =
          new OpenCall(
              probe,
              id,
              parent == null ? OptionalLong.empty() : OptionalLong.of(parent.id),
              position,
              surroundings.ambient(),
              self,
              arguments,
              calls);
      if (parent != null && probe.method().className().equals(parent.expectedSuper)) {
        parent.expectedSuper = null;
        call.below = parent;
      }
      openCount.incrementAndGet();
      open.put(id, call);
      if (isClosed && open.remove(id) != null) {
        // The session ended meanwhile; this call belongs to the time after it.
        openCount.decrementAndGet();
        return null;
      }
      calls.stack.add(call);
      call.start = System.nanoTime();
      return call;
    } finally {
      calls.isBusy = false;
      if (calls.stack.isEmpty()) {
        threads.remove();
      }
    }
  }

  private Bridge.@Nullable Call enterCrossing(
      Site.Crossing site, @Nullable Object self, @Nullable Object[] arguments) {
    ThreadCalls calls = threads.get();
    OpenCall innermost = calls == null ? null : calls.innermost();
    if (calls == null || innermost == null || isConsole(self)) {
      return null;
    }
    calls.isBusy = true;
    try {
      RawGraph before = capture(site.parameterKinds(), self, arguments).finish();
      OpenCrossing crossing = new OpenCrossing(site, before, self, arguments, calls, innermost);
      for (OpenCall call : calls.around()) {
        call.crossing = crossing;
      }
      return crossing;
    } catch (Throwable failure) {
      innermost.lose(site.method(), failure);
      return null;
    } finally {
      calls.isBusy = false;
    }
  }

  @Override
  public void crossedNative(String owner, String name, @Nullable Object self, Object result) {
    ThreadCalls calls = threads.get();
    OpenCall innermost = calls == null ? null : calls.innermost();
    if (calls == null || innermost == null) {
      return;
    }
    calls.isBusy = true;
    char kind = result instanceof Integer ? 'I' : 'J';
    MethodRef method = new MethodRef(owner, name, "()" + kind);
    try {
      RawGraph receiver = capture("", self, new Object[0]).finish();
      RawGraph value = graph().root("result", kind, result).finish();
      RawCrossing crossing =
          new RawCrossing(method, receiver, new RawOutcome(null, value), receiver);
      calls.around().forEach(call -> call.add(crossing));
    } catch (Throwable failure) {
      innermost.lose(method, failure);
    } finally {
      calls.isBusy = false;
    }
  }

  /** Printing is harmless to repeat; see the boundary catalogue. */
  private static boolean isConsole(@Nullable Object self) {
    if (self instanceof FileOutputStream stream && self.getClass() == FileOutputStream.class) {
      try {
        FileDescriptor descriptor = stream.getFD();
        return descriptor == FileDescriptor.out || descriptor == FileDescriptor.err;
      } catch (java.io.IOException noDescriptorYet) {
        return false;
      }
    }
    return false;
  }

  private GraphCapture graph() {
    return new GraphCapture(shapes, nodesPerSnapshot);
  }

  /** The receiver and arguments as roots; static fields are added by the caller. */
  private GraphCapture capture(String kinds, @Nullable Object self, @Nullable Object[] arguments) {
    return withArguments(graph(), kinds, self, arguments);
  }

  private static GraphCapture withArguments(
      GraphCapture graph, String kinds, @Nullable Object self, @Nullable Object[] arguments) {
    graph.root("this", 'L', self);
    for (int i = 0; i < arguments.length; i++) {
      graph.root("arg[" + i + "]", kinds.charAt(i), arguments[i]);
    }
    return graph;
  }

  private RawOutcome outcome(
      char kind, @Nullable Class<?> context, @Nullable Object result, @Nullable Throwable thrown) {
    GraphCapture graph = graph();
    if (context != null) {
      graph.knowing(context);
    }
    if (thrown != null) {
      return new RawOutcome(
          thrown.getClass().getName(), graph.root("thrown", 'L', thrown).finish());
    }
    if (kind != 'V') {
      graph.root("result", kind, result);
    }
    return new RawOutcome(null, graph.finish());
  }

  /** One copy of everything, so that all classes and code paths are ready before real calls. */
  void warmUp() {
    ThreadCalls calls = new ThreadCalls();
    Object[] sample = {
      new java.util.HashMap<>(java.util.Map.of("a", 1)),
      new java.util.LinkedHashSet<>(List.of("b")),
      Thread.State.NEW,
      new int[] {1},
      String.class,
      new Object[] {new java.util.concurrent.ConcurrentHashMap<>(java.util.Map.of(1L, 2.0))},
      new IllegalStateException("sample")
    };
    Probe probe = new Probe(new MethodRef("sample", "sample", "()V"), List.of(), 1);
    OpenCall call =
        new OpenCall(
            probe,
            0,
            OptionalLong.empty(),
            Surroundings.position(),
            surroundings.ambient(),
            sample,
            new Object[0],
            calls);
    call.finish(null, null, null).toRecord();
    probe.drop("sample");
    probe.admits();
    probe.takeDropped();
  }

  /** Stops admitting calls at once, because they could not be written. */
  void stop() {
    Bridge.close(this);
  }

  /** Ends tracking. Calls still in progress are returned as unfinished, in the order they began. */
  List<Outbox.Item> close() {
    isClosed = true;
    List<OpenCall> left = new ArrayList<>(open.values());
    left.sort(Comparator.comparingLong(call -> call.id));
    List<Outbox.Item> unfinished = new ArrayList<>();
    for (OpenCall call : left) {
      if (open.remove(call.id) != null) {
        openCount.decrementAndGet();
        unfinished.add(call.unfinished());
      }
    }
    return unfinished;
  }

  /** A recorded call that has begun. */
  private final class OpenCall implements Bridge.Call {
    final long id;
    long start;

    /** The boundary method that this call is waiting for, if any. */
    volatile @Nullable OpenCrossing crossing;

    /** Between the call of {@code super(...)} or {@code this(...)} and its return. */
    boolean isInSuper;

    /** The class whose constructor must be the next one to run, just before it does. */
    @Nullable String expectedSuper;

    /** The recorded constructor that called this one as its {@code super(...)}. */
    @Nullable OpenCall below;

    private final Probe probe;
    private final OptionalLong parent;
    private final @Nullable Class<?> target;
    private final CallSite caller;
    private final Ambient ambient;
    private final @Nullable Object self;
    private final @Nullable Object[] arguments;
    private final ThreadCalls calls;
    private final Thread thread = Thread.currentThread();

    /** Fixed when the call begins, so that both states name the same fields. */
    private final List<StaticRead> statics;

    private final Earlier before;

    /** Guarded by itself: the session may end while the call is adding to it. */
    private final List<RawCrossing> crossings = new ArrayList<>();

    private final List<Loss> losses = new ArrayList<>();
    private int beyondLimit;

    OpenCall(
        Probe probe,
        long id,
        OptionalLong parent,
        Surroundings.Position position,
        Ambient ambient,
        @Nullable Object self,
        @Nullable Object[] arguments,
        ThreadCalls calls) {
      this.probe = probe;
      this.id = id;
      this.parent = parent;
      this.target = position.target();
      this.caller = position.caller();
      this.ambient = ambient;
      this.self = self;
      this.arguments = arguments;
      this.calls = calls;
      this.statics = probe.staticReads();
      this.before = state(self, probe.latest(self));
      if (!Surroundings.hasPlainProperties()) {
        losses.add(
            new Loss(
                Loss.Kind.INACCESSIBLE_FIELD,
                "ambient.properties",
                "held by an application class"));
      }
    }

    private Earlier state(@Nullable Object receiver, @Nullable Earlier previous) {
      GraphCapture graph = graph().following(previous, receiver);
      if (target != null) {
        graph.knowing(target);
      }
      withArguments(graph, probe.parameterKinds(), receiver, arguments);
      for (StaticRead read : statics) {
        boolean isPresent = target != null && graph.staticRoot(read, target);
        if (!isPresent && read.isRequested() && probe.isNewlyMissed(read)) {
          String reason =
              "calls lack static %s.%s: %s"
                  .formatted(read.owner(), read.name(), read.absence(target, shapes));
          outbox.publish(new TraceEvent.ProbeFailed(probe.method(), reason), () -> {});
        }
      }
      Earlier state = graph.finishForSharing();
      probe.latest(receiver, state);
      return state;
    }

    void add(RawCrossing made) {
      synchronized (crossings) {
        if (crossings.size() < MAX_CROSSINGS) {
          crossings.add(made);
        } else {
          beyondLimit++;
        }
      }
    }

    /** Declares a crossing that could not be copied, for every call that needed it. */
    void lose(MethodRef method, Throwable failure) {
      Loss loss =
          new Loss(
              Loss.Kind.RECORDER_ERROR,
              "interactions",
              method + " was not recorded: " + failure.getClass().getName());
      for (OpenCall call : calls.stack) {
        synchronized (call.crossings) {
          call.losses.add(loss);
        }
      }
    }

    @Override
    public void beforeSuper(String owner) {
      isInSuper = true;
      expectedSuper = owner;
    }

    @Override
    public void afterSuper() {
      isInSuper = false;
      expectedSuper = null;
    }

    boolean isOnStack() {
      return target != null && Surroundings.isConstructing(target);
    }

    /** Reports a constructor whose exception was not seen. */
    void depart() {
      calls.stack.remove(this);
      if (forget(this)) {
        losses.add(
            new Loss(
                Loss.Kind.RECORDER_ERROR,
                "outcome",
                "super() threw an exception that could not be observed"));
        if (!outbox.offer(unfinished())) {
          probe.drop("queue full");
        }
      }
    }

    @Override
    public void exit(
        @Nullable Object constructed, @Nullable Object result, @Nullable Throwable thrown) {
      end(constructed, result, thrown);
      OpenCall outer = below;
      if (thrown != null && outer != null) {
        // The exception now leaves the constructor below, which cannot see it itself.
        outer.exit(null, null, thrown);
      }
    }

    private void end(
        @Nullable Object constructed, @Nullable Object result, @Nullable Throwable thrown) {
      long end = System.nanoTime();
      if (!calls.stack.contains(this)) {
        return;
      }
      calls.isBusy = true;
      try {
        // Calls above this one were cut off, e.g. by a stack overflow inside the bridge.
        while (calls.innermost() != this) {
          OpenCall lost = calls.stack.get(calls.stack.size() - 1);
          if (lost.isInSuper) {
            lost.depart();
            continue;
          }
          calls.stack.remove(lost);
          if (forget(lost)) {
            lost.probe.drop("recorder lost track of the end of the call");
          }
        }
        calls.stack.remove(calls.stack.size() - 1);
        if (!open.containsKey(id)) {
          return;
        }
        FinishedCall finished = null;
        String problem = "queue full";
        try {
          finished = finish(constructed, result, thrown).after(end - start);
        } catch (Throwable failure) {
          problem = "recorder failed at exit: " + failure.getClass().getName();
        }
        if (forget(this) && (finished == null || !outbox.offer(finished))) {
          probe.drop(problem);
        }
      } finally {
        calls.isBusy = false;
        if (calls.stack.isEmpty()) {
          threads.remove();
        }
      }
    }

    /** True for whoever gets to report the call: its own thread or the end of the session. */
    private boolean forget(OpenCall call) {
      if (open.remove(call.id) == null) {
        return false;
      }
      openCount.decrementAndGet();
      return true;
    }

    FinishedCall finish(
        @Nullable Object constructed, @Nullable Object result, @Nullable Throwable thrown) {
      // A constructor that throws has constructed nothing, even if a part of the object exists.
      Object receiver = probe.method().isConstructor() ? constructed : self;
      RawGraph after =
          state(probe.method().isConstructor() && thrown != null ? null : receiver, before).graph();
      return report(outcome(probe.resultKind(), target, result, thrown), after);
    }

    FinishedCall unfinished() {
      OpenCrossing waiting = crossing;
      if (waiting != null) {
        add(new RawCrossing(waiting.site.method(), waiting.before, RawOutcome.UNFINISHED, null));
      }
      return report(RawOutcome.UNFINISHED, null).after(System.nanoTime() - start);
    }

    private FinishedCall report(RawOutcome outcome, @Nullable RawGraph after) {
      synchronized (crossings) {
        List<Loss> all = new ArrayList<>(losses);
        if (beyondLimit > 0) {
          all.add(
              new Loss(
                  Loss.Kind.SIZE_LIMIT,
                  "interactions",
                  beyondLimit + " more than the limit of " + MAX_CROSSINGS));
        }
        return new FinishedCall(
            probe,
            id,
            parent,
            Memory.threadId(thread),
            thread.getName(),
            start,
            0,
            caller,
            ambient,
            before.graph(),
            List.copyOf(crossings),
            outcome,
            after,
            all);
      }
    }
  }

  /**
   * A constructor running on the same object as the recorded one below it. An exception that leaves
   * it leaves the recorded constructor too.
   */
  private static final class SuperCall implements Bridge.Call {
    private final OpenCall below;

    SuperCall(OpenCall below) {
      this.below = below;
    }

    @Override
    public void beforeSuper(String owner) {
      below.expectedSuper = owner;
    }

    @Override
    public void afterSuper() {
      below.expectedSuper = null;
    }

    @Override
    public void exit(@Nullable Object self, @Nullable Object result, @Nullable Throwable thrown) {
      if (thrown != null) {
        below.exit(null, null, thrown);
      }
    }
  }

  /** A boundary method that has been called by a recorded call and has not returned. */
  private final class OpenCrossing implements Bridge.Call {
    private final Site.Crossing site;
    private final RawGraph before;
    private final @Nullable Object self;
    private final @Nullable Object[] arguments;
    private final ThreadCalls calls;
    private final OpenCall caller;

    OpenCrossing(
        Site.Crossing site,
        RawGraph before,
        @Nullable Object self,
        @Nullable Object[] arguments,
        ThreadCalls calls,
        OpenCall caller) {
      this.site = site;
      this.before = before;
      this.self = self;
      this.arguments = arguments;
      this.calls = calls;
      this.caller = caller;
    }

    @Override
    public void beforeSuper(String owner) {}

    @Override
    public void afterSuper() {}

    @Override
    public void exit(
        @Nullable Object constructed, @Nullable Object result, @Nullable Throwable thrown) {
      if (caller.crossing != this) {
        return;
      }
      for (OpenCall call : calls.stack) {
        if (call.crossing == this) {
          call.crossing = null;
        }
      }
      calls.isBusy = true;
      try {
        Object receiver = site.method().isConstructor() ? constructed : self;
        RawGraph after = capture(site.parameterKinds(), receiver, arguments).finish();
        RawOutcome outcome = outcome(site.resultKind(), null, result, thrown);
        RawCrossing crossing = new RawCrossing(site.method(), before, outcome, after);
        calls.around().forEach(call -> call.add(crossing));
      } catch (Throwable failure) {
        caller.lose(site.method(), failure);
      } finally {
        calls.isBusy = false;
      }
    }
  }
}
