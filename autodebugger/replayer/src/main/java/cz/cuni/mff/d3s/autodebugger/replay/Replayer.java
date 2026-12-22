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
  private final Set<MethodRef> boundary;
  private final Duration timeout;
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private @Nullable Process process;
  private boolean closed;

  public Replayer(List<Path> classPath, Duration timeout) {
    this(classPath, Set.of(), timeout);
  }

  /** Explicit crossing methods extend the JDK catalogue. */
  public Replayer(List<Path> classPath, Set<MethodRef> boundary, Duration timeout) {
    this.classPath = List.copyOf(classPath);
    this.boundary = Set.copyOf(boundary);
    this.timeout = timeout;
    if (timeout.isNegative() || timeout.isZero())
      throw new IllegalArgumentException("Timeout must be positive");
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

  private synchronized Observation execute(
      CallRecord call,
      @Nullable Snapshot changed,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      @Nullable JavaCondition condition) {
    if (closed) throw new IllegalStateException("Closed replayer");
    Optional<String> refusal = Losses.refusal(call);
    if (refusal.isPresent()) return new Observation.NotComparable(refusal.get(), policy);
    try {
      byte[] payload = EventCodec.encode(new TraceEvent.CallRecorded(call));
      byte @Nullable [] replacement = changed == null ? null : EventCodec.encodeSnapshot(changed);
      boolean first = process == null;
      if (first) process = start();
      Process worker = Objects.requireNonNull(process);
      Future<Observation> response =
          io.submit(
              () -> exchange(worker, first, payload, replacement, policy, property, condition));
      return response.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      stop();
      return new Observation.NotComparable("Replay timeout", policy);
    } catch (InterruptedException e) {
      stop();
      Thread.currentThread().interrupt();
      return new Observation.NotComparable("Replay interrupted", policy);
    } catch (IOException | URISyntaxException | ExecutionException e) {
      stop();
      return new Observation.NotComparable("Worker failure: " + e, policy);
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
    command.add("-Djava.security.manager=allow");
    for (String pkg :
        List.of(
            "jdk.internal.misc",
            "java.lang",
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
    command.add("-cp");
    command.add(cp.toString());
    command.add(Worker.class.getName());
    classPath.forEach(p -> command.add(p.toAbsolutePath().toString()));
    return new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
  }

  private Observation exchange(
      Process worker,
      boolean first,
      byte[] payload,
      byte @Nullable [] replacement,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      @Nullable JavaCondition condition)
      throws IOException {
    DataOutputStream out = new DataOutputStream(worker.getOutputStream());
    if (first) {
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
    }
    out.writeBoolean(condition != null);
    if (condition != null) condition.write(out);
    out.flush();
    return Protocol.receive(new DataInputStream(worker.getInputStream()), policy);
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
