package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.ExtraStatic;
import cz.cuni.mff.d3s.autodebugger.agent.MethodPattern;
import cz.cuni.mff.d3s.autodebugger.agent.ProbeReport;
import cz.cuni.mff.d3s.autodebugger.agent.RecorderConfig;
import cz.cuni.mff.d3s.autodebugger.agent.SessionSummary;
import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.agent.capture.GraphCapture;
import cz.cuni.mff.d3s.autodebugger.agent.capture.MemoryAccess;
import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.TraceSink;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** One recording session inside the target: installs probes, moves them, and restores all. */
final class Session implements Weaver.Listener {
  private static final int BATCH = 200;
  private static final long EXIT_MILLIS = 5_000;
  private static final long SECOND_LOOK_NANOS = 1_000_000_000;

  private final Instrumentation instrumentation;
  private final Outbox outbox;
  private final CallTracker tracker;
  private final Weaver weaver;
  private final TraceWriter writer;
  private final Thread exitHook = new Thread(this::exit, "auto-debugger-exit");

  /** Every probe there has been, because calls of a removed probe may still end and be dropped. */
  private final Collection<Probe> allProbes = new ConcurrentLinkedQueue<>();

  private final Set<TraceEvent.ProbeFailed> failures = ConcurrentHashMap.newKeySet();

  /** Held while the set of probes changes and while the session ends. */
  private final ReentrantLock changing = new ReentrantLock();

  /** Probes whose code was computed but not yet accepted by the JVM. */
  private final Collection<Probe> proposed = new ConcurrentLinkedQueue<>();

  /** Failures since the current request began. */
  private final Collection<ProbeReport.Failure> recentFailures = new ConcurrentLinkedQueue<>();

  /** Classes already examined for implementing boundary interfaces. */
  private final Set<Class<?>> examined = new HashSet<>();

  /** Used by the writer's thread only. */
  private boolean isSecondLookDue;

  private long secondLook;

  private boolean isOver;

  private Session(Instrumentation instrumentation, RecorderConfig config, boolean attached) {
    this.instrumentation = instrumentation;
    // At most about a sixteenth of the heap may be taken by calls that wait to be written.
    this.outbox = new Outbox(config.budgets().queueSize(), Runtime.getRuntime().maxMemory() / 16);
    this.tracker = new CallTracker(outbox, config.budgets().nodesPerSnapshot());
    this.weaver = new Weaver(tracker, config.budgets().callsPerSecond(), this);
    tracker.warmUp();
    if (!Bridge.open(tracker)) {
      throw new IllegalStateException("another recording session is active in this JVM");
    }
    try {
      TraceSink sink = TraceFile.create(config.trace());
      this.writer = new TraceWriter(outbox, sink, tracker, allProbes, this::catchUp);
    } catch (RuntimeException e) {
      Bridge.close(tracker);
      throw e;
    }
    outbox.publish(
        new TraceEvent.SessionStarted(
            TraceFile.VERSION,
            System.getProperty("java.vm.name") + " " + System.getProperty("java.runtime.version"),
            ProcessHandle.current().pid(),
            attached,
            Optional.of(GraphCapture.immutableOrder())),
        () -> {});
    writer.start();
  }

  /** Begins recording and reports what became of the configured probes. */
  static Started start(Instrumentation instrumentation, RecorderConfig config, boolean attached) {
    MemoryAccess.open(instrumentation);
    Session session = new Session(instrumentation, config, attached);
    try {
      Runtime.getRuntime().addShutdownHook(session.exitHook);
      session.instrumentCrossings();
      session.captureStatics(config.statics());
      return new Started(session, session.install(config.probes()));
    } catch (RuntimeException | Error e) {
      session.detach();
      throw e;
    }
  }

  record Started(Session session, ProbeReport report) {}

  // ---------------------------------------------------------------- probes

  ProbeReport install(List<MethodPattern> patterns) {
    changing.lock();
    try {
      requireOpen();
      recentFailures.clear();
      List<Probe> accepted = new ArrayList<>();
      List<MethodPattern> waiting = new ArrayList<>();
      for (MethodPattern pattern : patterns) {
        weaver.reconsider(pattern);
        if (pattern.className().indexOf('*') < 0 && Weaver.isUntouchable(pattern.className())) {
          failed(pattern.asMethod(), "the recorder itself depends on this class");
          continue;
        }
        weaver.addPattern(pattern);
        List<Class<?>> targets =
            loaded(type -> Weaver.asks(pattern, type.getClassLoader(), type.getName()));
        if (targets.isEmpty()) {
          waiting.add(pattern);
        }
        for (Class<?> target : targets) {
          weaver.consider(target);
          accepted.addAll(instrument(target));
        }
      }
      watchSuperclasses();
      List<MethodRef> installed = new ArrayList<>();
      for (Probe probe : accepted) {
        if (!probe.isArmed()) {
          arm(probe);
          installed.add(probe.method());
        }
      }
      return new ProbeReport(installed, List.copyOf(recentFailures), waiting);
    } finally {
      changing.unlock();
    }
  }

  /**
   * Applies the wanted probes to one class. Returns the new ones, which still have to be armed;
   * those the JVM refuses are given up.
   */
  private List<Probe> instrument(Class<?> target) {
    proposed.clear();
    if (!instrumentation.isModifiableClass(target)) {
      failed(Weaver.anyMethod(target.getName()), "the JVM does not allow changing this class");
      return List.of();
    }
    Throwable problem = retransform(List.of(target));
    if (problem == null) {
      return proposed.stream().filter(probe -> !probe.isArmed()).toList();
    }
    for (Probe probe : proposed) {
      if (!probe.isArmed()) {
        weaver.refuse(probe.method());
        failed(probe.method(), "the JVM refused the instrumented class: " + problem);
      }
    }
    // Bring back what was there before; a class that still fails is left alone from now on.
    if (retransform(List.of(target)) != null) {
      weaver.refuseClass(target.getName());
      failed(Weaver.anyMethod(target.getName()), "cannot be retransformed: " + problem);
    }
    return List.of();
  }

  /** Extends the watch on throwing constructors up the hierarchy, one level per round. */
  private void watchSuperclasses() {
    Set<String> tried = new HashSet<>();
    while (true) {
      Set<String> names = weaver.unwatchedSuperclasses();
      names.removeAll(tried);
      if (names.isEmpty()) {
        return;
      }
      tried.addAll(names);
      loaded(type -> names.contains(type.getName())).forEach(type -> retransform(List.of(type)));
    }
  }

  private void arm(Probe probe) {
    allProbes.add(probe);
    outbox.publish(new TraceEvent.ProbeInstalled(probe.method()), () -> probe.arm(true));
  }

  @Override
  public void woven(Probe probe, boolean isLoading) {
    if (isLoading) {
      synchronized (probe) {
        if (!probe.isArmed()) {
          arm(probe);
        }
      }
    } else {
      proposed.add(probe);
    }
  }

  @Override
  public void failed(MethodRef method, String reason) {
    TraceEvent.ProbeFailed event = new TraceEvent.ProbeFailed(method, reason);
    recentFailures.add(new ProbeReport.Failure(method, reason));
    if (failures.add(event)) {
      outbox.publish(event, () -> {});
    }
  }

  List<MethodRef> remove(List<MethodPattern> patterns) {
    changing.lock();
    try {
      requireOpen();
      List<Probe> gone = new ArrayList<>();
      for (Probe probe : List.copyOf(weaver.probes().values())) {
        MethodRef method = probe.method();
        if (patterns.stream()
            .anyMatch(
                pattern ->
                    pattern.matchesClass(method.className())
                        && pattern.matchesMethod(method.name(), method.descriptor()))) {
          weaver.refuse(method);
          gone.add(probe);
        }
      }
      for (MethodPattern pattern : patterns) {
        if (weaver.patterns().contains(pattern)) {
          reportIfNeverSeen(pattern);
          weaver.removePattern(pattern);
        }
      }
      List<MethodRef> removed = new ArrayList<>();
      for (Probe probe : gone) {
        String name = probe.method().className();
        Throwable problem = retransform(loaded(type -> type.getName().equals(name)));
        probe.arm(false);
        publishDropped(probe).forEach(event -> outbox.publish(event, () -> {}));
        if (problem == null) {
          outbox.publish(new TraceEvent.ProbeRemoved(probe.method()), () -> {});
          removed.add(probe.method());
        } else {
          failed(probe.method(), "the original bytecode was not restored: " + problem);
        }
      }
      return removed;
    } finally {
      changing.unlock();
    }
  }

  /** Returns those that have no value yet. */
  List<ExtraStatic> captureStatics(List<ExtraStatic> statics) {
    changing.lock();
    try {
      requireOpen();
      List<ExtraStatic> waiting = new ArrayList<>();
      for (ExtraStatic each : statics) {
        List<Class<?>> holders = loaded(type -> type.getName().equals(each.className()));
        if (!tracker.mayHold(each, holders)) {
          waiting.add(each);
        }
      }
      weaver.addStatics(statics);
      return waiting;
    } finally {
      changing.unlock();
    }
  }

  private void reportIfNeverSeen(MethodPattern pattern) {
    boolean isSeen =
        allProbes.stream()
                .map(Probe::method)
                .anyMatch(
                    method ->
                        pattern.matchesClass(method.className())
                            && pattern.matchesMethod(method.name(), method.descriptor()))
            || failures.stream()
                .anyMatch(failure -> pattern.matchesClass(failure.method().className()));
    if (!isSeen) {
      failed(pattern.asMethod(), "no such method was loaded while the probe was wanted");
    }
  }

  private static List<TraceEvent.CallsDropped> publishDropped(Probe probe) {
    List<TraceEvent.CallsDropped> events = new ArrayList<>();
    probe
        .takeDropped()
        .forEach(
            (reason, count) ->
                events.add(new TraceEvent.CallsDropped(probe.method(), count, reason)));
    return events;
  }

  // ---------------------------------------------------------------- crossings

  private void instrumentCrossings() {
    // Held from before the first class can be noticed. Otherwise catchUp could take every loaded
    // class for a late one and declare losses that never happened.
    changing.lock();
    try {
      instrumentation.addTransformer(weaver, /* canRetransform= */ true);
      Set<String> callers = Set.copyOf(JdkBoundary.callersOfNatives());
      List<Class<?>> targets =
          loaded(
              type -> {
                boolean isBoundary = weaver.crossings().mayConcern(type);
                if (isBoundary) {
                  weaver.crossings().noteLoaded(type);
                  examined.add(type);
                }
                return isBoundary
                    || callers.contains(type.getName())
                    || isApplication(type.getClassLoader());
              });
      for (int i = 0; i < targets.size(); i += BATCH) {
        instrumentTogether(targets.subList(i, Math.min(i + BATCH, targets.size())));
      }
    } finally {
      changing.unlock();
    }
  }

  private void instrumentTogether(List<Class<?>> targets) {
    if (retransform(targets) == null) {
      return;
    }
    for (Class<?> target : targets) {
      Throwable problem = retransform(List.of(target));
      if (problem != null) {
        weaver.refuseClass(target.getName());
        failed(
            Weaver.anyMethod(target.getName()), "crossings made here are not recorded: " + problem);
        retransform(List.of(target));
      }
    }
  }

  /**
   * Finds classes that implement a boundary interface only through a supertype that was unknown
   * when they were loaded, and classes that a request missed because they were just being loaded.
   * Runs on the writer's thread and gives way to any request.
   */
  private void catchUp() {
    // The lock comes first: a note about a new class that is taken must be acted on.
    if (!changing.tryLock()) {
      return;
    }
    try {
      if (isOver || !shouldLook()) {
        return;
      }
      for (Class<?> missed : loaded(weaver::isMissed)) {
        weaver.consider(missed);
        instrument(missed).forEach(this::arm);
      }
      watchSuperclasses();
      List<Class<?>> late =
          loaded(type -> weaver.crossings().mayConcern(type) && examined.add(type));
      for (Class<?> type : late) {
        weaver.crossings().noteLoaded(type);
        if (!weaver.changedClasses().contains(type.getName())) {
          instrumentTogether(List.of(type));
          // Before the first probe there was no call that could have lost them.
          if (!allProbes.isEmpty()) {
            failed(
                Weaver.anyMethod(type.getName()),
                "crossings made here before this point were not recorded");
          }
        }
      }
    } finally {
      changing.unlock();
    }
  }

  /**
   * True after a class was loaded, and once more a little later: the JVM announces a class before
   * it lists it as loaded, so the first look can come too early.
   */
  private boolean shouldLook() {
    long now = System.nanoTime();
    if (weaver.takeSawNewClass()) {
      isSecondLookDue = true;
      secondLook = now + SECOND_LOOK_NANOS;
      return true;
    }
    if (isSecondLookDue && now - secondLook >= 0) {
      isSecondLookDue = false;
      return true;
    }
    return false;
  }

  private static boolean isApplication(@Nullable ClassLoader loader) {
    return loader != null
        && loader != ClassLoader.getPlatformClassLoader()
        && !Weaver.isOwn(loader);
  }

  // ---------------------------------------------------------------- end

  /** Restores all bytecode, completes the trace, and only then returns. */
  SessionSummary detach() {
    changing.lock();
    try {
      if (isOver) {
        return new SessionSummary(writer.recorded(), writer.dropped(), 0, List.of());
      }
      isOver = true;
      List<Outbox.Item> unfinished = stopRecording();
      weaver.startRestoring();
      Set<String> changed = weaver.changedClasses();
      List<String> problems = new ArrayList<>();
      Set<String> unrestored = new HashSet<>();
      Set<Class<?>> visited = new HashSet<>();
      // Again until nothing is new, for classes that were being loaded with probes all the while.
      for (List<Class<?>> targets = changedAndNotIn(visited, changed);
          !targets.isEmpty();
          targets = changedAndNotIn(visited, changed)) {
        visited.addAll(targets);
        Throwable together = retransform(targets);
        for (Class<?> target : targets) {
          Throwable problem = together == null ? null : retransform(List.of(target));
          String difference = weaver.restorationProblem(target.getName());
          if (problem != null || difference != null) {
            unrestored.add(target.getName());
            problems.add(target.getName() + ": " + (problem == null ? difference : problem));
          }
        }
      }
      instrumentation.removeTransformer(weaver);
      try {
        Runtime.getRuntime().removeShutdownHook(exitHook);
      } catch (IllegalStateException alreadyExiting) {
        // The hook finds the session over and does nothing.
      }
      finish(unfinished, unrestored);
      join(0);
      Throwable failure = writer.failure();
      if (failure != null) {
        problems.add("trace is incomplete: " + failure);
      }
      return new SessionSummary(
          writer.recorded(), writer.dropped(), visited.size() - unrestored.size(), problems);
    } finally {
      changing.unlock();
    }
  }

  private List<Class<?>> changedAndNotIn(Set<Class<?>> visited, Set<String> changed) {
    return loaded(type -> changed.contains(type.getName()) && !visited.contains(type));
  }

  /** Runs as the JVM exits: completes the trace, but leaves the bytecode as it is. */
  private void exit() {
    try {
      if (!changing.tryLock(EXIT_MILLIS, TimeUnit.MILLISECONDS)) {
        return;
      }
    } catch (InterruptedException e) {
      return;
    }
    try {
      if (!isOver) {
        isOver = true;
        finish(stopRecording(), null);
        join(EXIT_MILLIS);
      }
    } finally {
      changing.unlock();
    }
  }

  /**
   * Ends the recording of all calls at one moment and returns those in progress as unfinished. This
   * comes before any bytecode is restored: a call that outlived the restoration of the boundary
   * methods would lack its last crossings and still look complete.
   */
  private List<Outbox.Item> stopRecording() {
    weaver.probes().values().forEach(probe -> probe.arm(false));
    // In this order: with the bridge closed first, a call could end without its last crossings.
    List<Outbox.Item> unfinished = tracker.close();
    Bridge.close(tracker);
    return unfinished;
  }

  /**
   * Closes the trace.
   *
   * @param last what must still be written, extended here with the closing events
   * @param unrestored classes whose bytecode could not be restored, or null if none was
   */
  private void finish(List<Outbox.Item> last, @Nullable Set<String> unrestored) {
    for (MethodPattern pattern : weaver.patterns()) {
      reportIfNeverSeen(pattern);
    }
    weaver.probes().values().stream()
        .filter(probe -> allProbes.contains(probe))
        .sorted(java.util.Comparator.comparingInt(Probe::id))
        .forEach(
            probe -> {
              publishDropped(probe).forEach(event -> last.add(new Outbox.Ready(event)));
              if (unrestored != null && !unrestored.contains(probe.method().className())) {
                last.add(new Outbox.Ready(new TraceEvent.ProbeRemoved(probe.method())));
              }
            });
    outbox.close(last);
  }

  private void join(long millis) {
    try {
      writer.join(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void requireOpen() {
    if (isOver) {
      throw new IllegalStateException("the session has ended");
    }
    Throwable failure = writer.failure();
    if (failure != null) {
      throw new IllegalStateException("the trace can no longer be written: " + failure);
    }
  }

  // ---------------------------------------------------------------- JVM

  /** The problem, or null when the JVM accepted the current form of all the classes. */
  private @Nullable Throwable retransform(List<Class<?>> types) {
    if (types.isEmpty()) {
      return null;
    }
    try {
      instrumentation.retransformClasses(types.toArray(new Class<?>[0]));
      return null;
    } catch (UnmodifiableClassException | RuntimeException | LinkageError | InternalError e) {
      return e;
    }
  }

  private List<Class<?>> loaded(Predicate<Class<?>> filter) {
    List<Class<?>> found = new ArrayList<>();
    for (Class<?> type : instrumentation.getAllLoadedClasses()) {
      if (!type.isArray() && !type.isPrimitive() && !type.isHidden()) {
        if (!Weaver.isOwn(type.getClassLoader()) && filter.test(type)) {
          found.add(type);
        }
      }
    }
    return found;
  }
}
