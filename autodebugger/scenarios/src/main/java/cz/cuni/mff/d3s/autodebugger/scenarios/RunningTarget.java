package cz.cuni.mff.d3s.autodebugger.scenarios;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * A target JVM under the test's control. Always use in try-with-resources. If the test JVM dies,
 * the target notices that its input closed and ends by itself.
 */
public final class RunningTarget implements AutoCloseable {
  private static final Duration PATIENCE = Duration.ofSeconds(60);

  private final Process process;
  private final Path directory;
  private final List<Path> classPath;
  private final PrintStream commands;
  private final BlockingQueue<Optional<String>> replies = new LinkedBlockingQueue<>();
  private final Thread onExit;

  RunningTarget(Process process, Path directory, List<Path> classPath) {
    this.process = process;
    this.directory = directory;
    this.classPath = List.copyOf(classPath);
    this.commands = new PrintStream(process.getOutputStream(), true, StandardCharsets.UTF_8);
    this.onExit = new Thread(process::destroyForcibly);
    Runtime.getRuntime().addShutdownHook(onExit);
    Thread reader = new Thread(this::readReplies, "replies of " + process.pid());
    reader.setDaemon(true);
    reader.start();
  }

  public long pid() {
    return process.pid();
  }

  public ProcessHandle process() {
    return process.toHandle();
  }

  /** The class path of the target: what a replayer needs to rebuild its classes. */
  public List<Path> classPath() {
    return classPath;
  }

  void awaitReady() {
    expect("ready");
  }

  /** Performs at least {@code operations} user operations and returns when they are complete. */
  public long run(int operations) {
    commands.println("run " + operations);
    return Long.parseLong(expect("done ").substring(5));
  }

  /** Lets the workload run until {@link #pause()}; returns once it is under way. */
  public void startWorkload() {
    commands.println("start");
    expect("started");
  }

  /** Stops the continuous workload and returns the number of operations performed so far. */
  public long pause() {
    commands.println("pause");
    return Long.parseLong(expect("done ").substring(5));
  }

  /** Complete up to the last {@link #run} or {@link #pause}, ordered by entry. */
  public List<GroundTruthCall> groundTruth() {
    return lines("calls.tsv")
        .map(
            line -> {
              String[] field = line.split("\t", -1);
              return new GroundTruthCall(
                  Long.parseLong(field[0]),
                  field[1],
                  Long.parseLong(field[2]),
                  new MethodRef(field[3], field[4], field[5]),
                  field[6],
                  field[7],
                  field[8]);
            })
        .sorted(Comparator.comparingLong(GroundTruthCall::sequence))
        .toList();
  }

  /** Complete up to the last {@link #run} or {@link #pause}. */
  public List<Complaint> complaints() {
    return lines("complaints.tsv")
        .map(
            line -> {
              String[] field = line.split("\t", 2);
              return new Complaint(field[0], field[1]);
            })
        .toList();
  }

  /** What the target printed; for diagnosing failures. */
  public String log() {
    try {
      return Files.readString(directory.resolve("target.log"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Sends {@code stop} and waits; true if the target left by itself with status 0. */
  boolean stopCleanly() throws InterruptedException {
    commands.println("stop");
    return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0;
  }

  /** Closes the control channel, as happens when the controlling process dies. */
  void abandon() {
    commands.close();
  }

  @Override
  public void close() {
    try {
      commands.println("stop");
      commands.close();
      if (!process.waitFor(5, TimeUnit.SECONDS)) {
        kill();
      }
    } catch (InterruptedException e) {
      kill();
      Thread.currentThread().interrupt();
    } finally {
      Runtime.getRuntime().removeShutdownHook(onExit);
      delete(directory);
    }
  }

  private void kill() {
    process.destroyForcibly().onExit().join();
  }

  private Stream<String> lines(String file) {
    try {
      return Files.readAllLines(directory.resolve(file)).stream();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private String expect(String prefix) {
    try {
      Optional<String> reply = replies.poll(PATIENCE.toMillis(), TimeUnit.MILLISECONDS);
      if (reply != null && reply.isPresent() && reply.get().startsWith(prefix)) {
        return reply.get();
      }
      throw new IllegalStateException(
          "target did not answer '"
              + prefix
              + "' but "
              + (reply == null ? "nothing in time" : reply.orElse("exited"))
              + "; its log:\n"
              + log());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  private void readReplies() {
    try (BufferedReader reader =
        new BufferedReader(
            new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
      for (String line = reader.readLine(); line != null; line = reader.readLine()) {
        replies.add(Optional.of(line));
      }
    } catch (IOException e) {
      // the stream breaks when the process is killed; the end marker below says so
    } finally {
      replies.add(Optional.empty());
    }
  }

  private static void delete(Path directory) {
    try (Stream<Path> files = Files.walk(directory)) {
      for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(file);
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static List<Path> split(String classPath) {
    List<Path> paths = new ArrayList<>();
    for (String entry : classPath.split(java.io.File.pathSeparator, -1)) {
      paths.add(Path.of(entry));
    }
    return paths;
  }
}
