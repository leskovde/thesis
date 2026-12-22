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
  private final ExecutorService io = Executors.newSingleThreadExecutor();
  private @Nullable Process process;
  private boolean closed;

  public Replayer(List<Path> classPath, Duration timeout) {
    this(classPath, Set.of(), timeout);
  }

  /** Explicit crossing methods extend the JDK catalogue. */
  public Replayer(List<Path> classPath, Set<MethodRef> boundary, Duration timeout) {
    this(classPath, boundary, timeout, List.of());
  }

  /**
   * Compilers number the methods behind lambdas, so a recorded name says nothing about another
   * version of the program. Without {@code recordedPath}, calls that use a recorded lambda whose
   * method has no name in the source have no verdict.
   *
   * @param recordedPath the class path that the recorded program ran with, which may be {@code
   *     classPath}. Its classes are compared, not run
   */
  public Replayer(
      List<Path> classPath, Set<MethodRef> boundary, Duration timeout, List<Path> recordedPath) {
    this.classPath = List.copyOf(classPath);
    this.recordedPath = List.copyOf(recordedPath);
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
    return execute(execution, null, CrossingPolicy.STRICT, Objects.requireNonNull(property));
  }

  private Observation execute(CallRecord call, @Nullable Snapshot changed, CrossingPolicy policy) {
    return execute(call, changed, policy, null);
  }

  private synchronized Observation execute(
      CallRecord call,
      @Nullable Snapshot changed,
      CrossingPolicy policy,
      @Nullable JavaProperty property) {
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
          io.submit(() -> exchange(worker, first, payload, replacement, policy, property));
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
    command.add("-cp");
    command.add(cp.toString());
    command.add(Worker.class.getName());
    command.add(Integer.toString(classPath.size()));
    classPath.forEach(p -> command.add(p.toAbsolutePath().toString()));
    recordedPath.forEach(p -> command.add(p.toAbsolutePath().toString()));
    return new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
  }

  private Observation exchange(
      Process worker,
      boolean first,
      byte[] payload,
      byte @Nullable [] replacement,
      CrossingPolicy policy,
      @Nullable JavaProperty property)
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
