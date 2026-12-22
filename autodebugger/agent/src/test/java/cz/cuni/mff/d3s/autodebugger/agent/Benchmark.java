package cz.cuni.mff.d3s.autodebugger.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Prints the cost of attaching and of recorded calls. Run with {@code gradlew :agent:benchmark}, or
 * {@code --args="21 medium"} for the calls of one case only.
 */
final class Benchmark {
  private static final String BENCH = "demo.target.Bench";

  private Benchmark() {}

  public static void main(String[] args) throws Exception {
    AgentJar.locate();
    boolean isOnlyCalls = args.length > 0;
    List<Integer> versions = isOnlyCalls ? List.of(Integer.valueOf(args[0])) : List.of(17, 21);
    List<String> sizes = isOnlyCalls ? List.of(args[1]) : List.of("small", "medium", "large");
    for (int version : versions) {
      Path folder = Files.createTempDirectory("adbg-bench");
      Path trace = folder.resolve("trace.adbg");
      try {
        List<Double> attach = new ArrayList<>();
        List<Double> detach = new ArrayList<>();
        for (int round = 0; round < (isOnlyCalls ? 0 : 5); round++) {
          try (Target target = Target.start(Target.java(version), List.of(), folder, "", BENCH)) {
            target.readLine();
            long start = System.nanoTime();
            RecordingSession session = attach(target, trace, BENCH + "$Counter#add");
            attach.add(millis(start));
            start = System.nanoTime();
            session.detach();
            detach.add(millis(start));
          }
        }
        List<Double> large = new ArrayList<>();
        for (int round = 0; round < (isOnlyCalls ? 0 : 3); round++) {
          try (Target target =
              Target.start(
                  Target.java(version),
                  List.of(),
                  folder,
                  ":" + UnusualProgramsTest.h2(),
                  "demo.target.Database")) {
            target.readLine();
            target.ask("query 100");
            long start = System.nanoTime();
            RecordingSession session = attach(target, trace, "demo.target.Database#total");
            large.add(millis(start));
            session.detach();
          }
        }
        System.out.printf("JDK %d attach to H2 ms %s%n", version, large);
        System.out.printf("JDK %d attach ms %s, detach ms %s%n", version, attach, detach);
        for (String size : sizes) {
          calls(version, folder, trace, size);
        }
      } finally {
        Files.deleteIfExists(trace);
        Files.deleteIfExists(folder.resolve("errors.txt"));
        Files.delete(folder);
      }
    }
  }

  private static void calls(int version, Path folder, Path trace, String size) throws Exception {
    String method =
        BENCH
            + switch (size) {
              case "small" -> "$Counter#add";
              case "medium" -> "#sum";
              default -> "$Shelf#find";
            };
    int batches = size.equals("small") ? 600 : 80;
    String request = size + " " + batches;
    try (Target target = Target.start(Target.java(version), List.of(), folder, "", BENCH)) {
      target.readLine();
      String before = target.ask(request);
      RecordingSession session = attach(target, trace, method);
      String during = target.ask(request);
      String again = target.ask(request);
      SessionSummary summary = session.detach();
      if (summary.droppedCalls() > 0) {
        throw new IllegalStateException("refused calls would be timed as well: " + summary);
      }
      long bytes = Files.size(trace) / Math.max(1, summary.recordedCalls());
      String after = target.ask(request);
      session =
          Recorder.attach(
              target.pid(),
              new RecorderConfig(
                  trace, List.of(MethodPattern.parse(method)), new Budgets(20_000, 1, 1_000)));
      String refused = target.ask(request);
      session.detach();
      System.out.printf(
          "JDK %d %s, median and 95th percentile ns per call: before %s | recorded %s, then %s |"
              + " over budget %s | after detach %s | %d bytes per call, %s%n",
          version, size, before, during, again, refused, after, bytes, summary);
    }
  }

  private static RecordingSession attach(Target target, Path trace, String method)
      throws IOException {
    return Recorder.attach(
        target.pid(),
        new RecorderConfig(
            trace, List.of(MethodPattern.parse(method)), new Budgets(20_000, 1_000_000, 100_000)));
  }

  private static double millis(long start) {
    return Math.round((System.nanoTime() - start) / 1e5) / 10.0;
  }
}
