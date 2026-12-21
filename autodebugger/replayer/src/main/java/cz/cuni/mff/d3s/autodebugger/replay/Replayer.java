package cz.cuni.mff.d3s.autodebugger.replay;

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

  public Replayer(List<Path> classPath, Set<MethodRef> boundary, Duration timeout) {
    this.classPath = List.copyOf(classPath);
    this.boundary = Set.copyOf(boundary);
    this.timeout = timeout;
    if (timeout.isNegative() || timeout.isZero())
      throw new IllegalArgumentException("Timeout must be positive");
  }

  public synchronized Verdict replay(CallRecord call) {
    if (closed) throw new IllegalStateException("Closed replayer");
    if (!call.isComplete()) return new Verdict.NotComparable("Incomplete recording");
    try {
      byte[] payload = EventCodec.encode(new TraceEvent.CallRecorded(call));
      boolean first = process == null;
      if (first) process = start();
      Process worker = Objects.requireNonNull(process);
      Future<Verdict> response = io.submit(() -> exchange(worker, first, payload));
      return response.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      stop();
      return new Verdict.NotComparable("Replay timeout");
    } catch (InterruptedException e) {
      stop();
      Thread.currentThread().interrupt();
      return new Verdict.NotComparable("Replay interrupted");
    } catch (IOException | URISyntaxException | ExecutionException e) {
      stop();
      return new Verdict.NotComparable("Worker failure: " + e);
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
        List.of(Worker.class, EventCodec.class, CallRecord.class, ClassReader.class))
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
            "java.math",
            "java.time",
            "java.time.zone",
            "java.text",
            "java.io",
            "java.net",
            "java.nio")) command.add("--add-opens=java.base/" + pkg + "=ALL-UNNAMED");
    command.add("-cp");
    command.add(cp.toString());
    command.add(Worker.class.getName());
    classPath.forEach(p -> command.add(p.toAbsolutePath().toString()));
    return new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
  }

  private Verdict exchange(Process worker, boolean first, byte[] payload) throws IOException {
    DataOutputStream out = new DataOutputStream(worker.getOutputStream());
    if (first) {
      out.writeInt(boundary.size());
      for (MethodRef ref : boundary) {
        out.writeUTF(ref.className());
        out.writeUTF(ref.name());
        out.writeUTF(ref.descriptor());
      }
    }
    out.writeInt(payload.length);
    out.write(payload);
    out.flush();
    DataInputStream in = new DataInputStream(worker.getInputStream());
    return switch (in.readUnsignedByte()) {
      case 0 -> new Verdict.Reproduced();
      case 1 -> new Verdict.Diverged(in.readUTF());
      case 2 -> new Verdict.NotComparable(in.readUTF());
      default -> throw new IOException("Unexpected worker response");
    };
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
