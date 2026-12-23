package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.bytebuddy.jar.asm.ClassReader;
import org.jspecify.annotations.Nullable;

/** Serial, reusable child JVM. Always close after the last replay. */
public final class Replayer implements AutoCloseable {
  private final List<Path> classPath;
  private final List<Path> recordedPath;
  private final Set<MethodRef> boundary;
  private final Duration timeout;
  private final List<MethodRef> watched;
  private final Optional<TraceEvent.ImmutableOrder> order;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private @Nullable Process process;
  private boolean closed;

  public Replayer(List<Path> classPath, Duration timeout) {
    this(classPath, Set.of(), timeout);
  }

  /** Explicit crossing methods extend the JDK catalogue. */
  public Replayer(List<Path> classPath, Set<MethodRef> boundary, Duration timeout) {
    this(classPath, boundary, timeout, List.of(), Set.of(), Optional.empty());
  }

  /** Only report entry into watched methods during invocation, never during restoration. */
  public Replayer(
      List<Path> classPath, Set<MethodRef> boundary, Duration timeout, Set<MethodRef> watched) {
    this(classPath, boundary, timeout, List.of(), watched, Optional.empty());
  }

  public Replayer(
      List<Path> classPath, Set<MethodRef> boundary, Duration timeout, List<Path> recordedPath) {
    this(classPath, boundary, timeout, recordedPath, Set.of(), Optional.empty());
  }

  /**
   * Compilers number the methods behind lambdas, so a recorded name says nothing about another
   * version of the program. Without {@code recordedPath}, calls that use a recorded lambda whose
   * method has no name in the source have no verdict.
   *
   * @param recordedPath the class path that the recorded program ran with, which may be {@code
   *     classPath}. Its classes are compared, not run
   * @param watched methods whose entry is reported, but only during the call, not while its state
   *     is restored
   * @param order the order of immutable collections in the recorded session. It applies to every
   *     call and every worker restart
   */
  public Replayer(
      List<Path> classPath,
      Set<MethodRef> boundary,
      Duration timeout,
      List<Path> recordedPath,
      Set<MethodRef> watched,
      Optional<TraceEvent.ImmutableOrder> order) {
    this.order = order;
    this.watched = List.copyOf(watched);
    this.classPath = List.copyOf(classPath);
    this.recordedPath = List.copyOf(recordedPath);
    this.boundary = Set.copyOf(boundary);
    this.timeout = timeout;
    if (timeout.isNegative() || timeout.isZero())
      throw new IllegalArgumentException("Timeout must be positive");
  }

  /** How the worker iterates {@code Set.of} and {@code Map.of}. Empty for an unknown session. */
  public Optional<TraceEvent.ImmutableOrder> immutableOrder() {
    return order;
  }

  public Verdict replay(CallRecord call) {
    return compare(call, observe(call));
  }

  /** Compare the strict observation of this call without executing a second time. */
  public static Verdict compare(CallRecord call, Observation result) {
    if (result.policy() != CrossingPolicy.STRICT)
      throw new IllegalArgumentException("Only a strict replay can reproduce a call");
    if (result instanceof Observation.NotComparable failure)
      return new Verdict.NotComparable(failure.reason(), failure.gap());
    Observation.Observed actual = (Observation.Observed) result;
    return Compare.judge(call, actual);
  }

  /**
   * Compares also what unread lambdas captured. A difference that only this comparison finds is no
   * fault of the replay: the call cannot have made it, so another thread did.
   */
  public static Verdict compareEntirely(CallRecord call, Observation.Observed result) {
    if (result.policy() != CrossingPolicy.STRICT)
      throw new IllegalArgumentException("Only a strict replay can reproduce a call");
    return Compare.entirely(call, result);
  }

  /**
   * Compares what two versions did from one recorded state. This sees more than comparing each with
   * the recording, which does not say what other threads did or which unsaved object is which.
   */
  public static Verdict compare(Observation.Observed old, Observation.Observed next) {
    if (old.policy() != CrossingPolicy.STRICT || next.policy() != CrossingPolicy.STRICT)
      throw new IllegalArgumentException("Only strict replays can be compared");
    return Compare.versions(old, next);
  }

  public Observation observe(CallRecord call) {
    return execute(call, null, CrossingPolicy.STRICT);
  }

  public Observation observe(Neighbour neighbour) {
    return observe(neighbour, CrossingPolicy.STRICT);
  }

  public Observation observe(Neighbour neighbour, CrossingPolicy policy) {
    return execute(neighbour.original(), neighbour.before(), Objects.requireNonNull(policy));
  }

  public Observation property(CallRecord execution, JavaProperty property) {
    return execute(execution, null, CrossingPolicy.STRICT, Objects.requireNonNull(property), null);
  }

  /**
   * Whether an untrusted condition holds before this call. The answer is a returned boolean, or an
   * exception if the condition threw one. If the program itself runs from this state, anything not
   * comparable means that the condition broke a rule, or that it needs something that was not
   * recorded. Only then a gap is named.
   */
  public Observation condition(Neighbour neighbour, JavaCondition condition) {
    return execute(
        neighbour.original(),
        neighbour.before(),
        CrossingPolicy.STRICT,
        null,
        Objects.requireNonNull(condition));
  }

  private Observation execute(CallRecord call, @Nullable Snapshot changed, CrossingPolicy policy) {
    return execute(call, changed, policy, null, null);
  }

  public record Execution(Observation observation, Set<MethodRef> entered) {
    public Execution {
      entered = Set.copyOf(entered);
    }

    private Execution(String reason, CrossingPolicy policy) {
      this(new Observation.NotComparable(reason, policy), Set.of());
    }
  }

  /** Evaluate one predicate over the same input and two independent behaviours. */
  public Observation relation(
      CallRecord original, Observation.Observed proposed, JavaProperty predicate) {
    if (proposed.policy() != CrossingPolicy.STRICT)
      throw new IllegalArgumentException("Expected strict replay");
    return measure(
            original,
            null,
            CrossingPolicy.STRICT,
            Objects.requireNonNull(predicate),
            proposed,
            null)
        .observation();
  }

  public Execution measure(CallRecord call) {
    return measure(call, null, CrossingPolicy.STRICT, null, null, null);
  }

  private Observation execute(
      CallRecord call,
      @Nullable Snapshot changed,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      @Nullable JavaCondition condition) {
    return measure(call, changed, policy, property, null, condition).observation();
  }

  private synchronized Execution measure(
      CallRecord call,
      @Nullable Snapshot changed,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      Observation.@Nullable Observed proposed,
      @Nullable JavaCondition condition) {
    if (closed) throw new IllegalStateException("Closed replayer");
    Optional<String> refusal = Losses.refusal(call);
    if (refusal.isPresent()) return new Execution(refusal.get(), policy);
    try {
      byte[] payload = EventCodec.encode(new TraceEvent.CallRecorded(call));
      byte @Nullable [] replacement = changed == null ? null : EventCodec.encodeSnapshot(changed);
      boolean first = process == null;
      if (first) process = start();
      Process worker = Objects.requireNonNull(process);
      Future<Execution> response =
          io.submit(
              () ->
                  exchange(
                      worker, first, payload, replacement, policy, property, proposed, condition));
      return response.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      stop();
      return new Execution("Replay timeout", policy);
    } catch (InterruptedException e) {
      stop();
      Thread.currentThread().interrupt();
      return new Execution("Replay interrupted", policy);
    } catch (IOException | URISyntaxException | ExecutionException e) {
      stop();
      return new Execution("Worker failure: " + e, policy);
    }
  }

  static void requireSupported(int feature) throws IOException {
    if (feature != 17 && feature != 21)
      throw new IOException(
          "Unsupported child JDK "
              + feature
              + ". Replay requires JDK 17 or 21 for the effect guard.");
  }

  private Process start() throws IOException, URISyntaxException {
    requireSupported(Runtime.version().feature());
    StringJoiner cp = new StringJoiner(File.pathSeparator);
    for (Class<?> type :
        List.of(
            Worker.class, EventCodec.class, CallRecord.class, ClassReader.class, JdkBoundary.class))
      cp.add(Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add("-Xmx256m");
    // HotSpot can fold the random salt and direction into these iterators during VM
    // startup, before Worker.main can set the session values. Keep their reads live.
    command.add("-XX:CompileCommand=quiet");
    for (String type : List.of("SetN$SetNIterator", "MapN$MapNIterator", "Set12*"))
      command.add("-XX:CompileCommand=exclude,java/util/ImmutableCollections$" + type + ".*");
    command.add("-Djava.security.manager=allow");
    for (String pkg :
        List.of(
            "jdk.internal.misc",
            "java.lang",
            "java.lang.invoke",
            "java.util",
            "java.util.concurrent",
            "java.util.concurrent.atomic",
            "java.util.concurrent.locks",
            "java.math",
            "java.time",
            "java.time.zone",
            "java.text",
            "java.io",
            "java.net",
            "java.nio.file",
            "java.nio",
            "sun.nio.ch",
            "sun.nio.cs")) command.add("--add-opens=java.base/" + pkg + "=ALL-UNNAMED");
    // Programs pass a Timestamp to their database, and it keeps its nanoseconds in a field.
    command.add("--add-opens=java.sql/java.sql=ALL-UNNAMED");
    command.add("-cp");
    command.add(cp.toString());
    command.add(Worker.class.getName());
    command.add(Integer.toString(classPath.size()));
    classPath.forEach(p -> command.add(p.toAbsolutePath().toString()));
    recordedPath.forEach(p -> command.add(p.toAbsolutePath().toString()));
    return new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
  }

  private Execution exchange(
      Process worker,
      boolean first,
      byte[] payload,
      byte @Nullable [] replacement,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      Observation.@Nullable Observed proposed,
      @Nullable JavaCondition condition)
      throws IOException {
    DataOutputStream out = new DataOutputStream(worker.getOutputStream());
    if (first) {
      out.writeBoolean(order.isPresent());
      if (order.isPresent()) {
        out.writeLong(order.get().salt());
        out.writeBoolean(order.get().isReversed());
      }
      out.writeInt(watched.size());
      for (MethodRef ref : watched) {
        out.writeUTF(ref.className());
        out.writeUTF(ref.name());
        out.writeUTF(ref.descriptor());
      }
      out.writeInt(boundary.size());
      for (MethodRef ref : boundary) {
        out.writeUTF(ref.className());
        out.writeUTF(ref.name());
        out.writeUTF(ref.descriptor());
      }
    }
    out.writeUTF(policy.name());
    Protocol.write(out, payload);
    out.writeBoolean(replacement != null);
    if (replacement != null) Protocol.write(out, replacement);
    out.writeBoolean(property != null);
    if (property != null) {
      out.writeUTF(property.method().className());
      out.writeUTF(property.method().name());
      out.writeUTF(property.method().descriptor());
      out.writeUTF(property.sha256());
      out.writeBoolean(proposed != null);
      if (proposed != null) Protocol.reply(out, proposed);
    }
    out.writeBoolean(condition != null);
    if (condition != null) condition.write(out);
    out.flush();
    var in = new DataInputStream(worker.getInputStream());
    var result = Protocol.receive(in, policy);
    int count = in.readInt();
    if (count < 0 || count > watched.size()) throw new IOException("Invalid method count");
    Set<MethodRef> entered = new HashSet<>();
    for (int i = 0; i < count; i++) {
      int index = in.readInt();
      if (index < 0 || index >= watched.size() || !entered.add(watched.get(index)))
        throw new IOException("Invalid method index");
    }
    return new Execution(result, entered);
  }

  private void stop() {
    Process worker = process;
    process = null;
    if (worker != null) {
      worker.destroyForcibly();
      try {
        worker.waitFor();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  @Override
  public synchronized void close() {
    closed = true;
    stop();
    io.shutdownNow();
  }
}
