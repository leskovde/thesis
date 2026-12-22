package cz.cuni.mff.d3s.autodebugger.agent;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Command-line client: attaches, then takes {@code add PATTERN}, {@code remove PATTERN}, {@code
 * static PATTERN+CLASS.FIELD} and {@code detach} from standard input. End of input also detaches.
 */
public final class RecorderMain {
  private static final String USAGE =
      "usage: java -jar auto-debugger-agent.jar PID TRACE [--nodes N] [--rate N] [--queue N]"
          + " [--static CLASS#METHOD+CLASS.FIELD]... CLASS#METHOD...";

  private RecorderMain() {}

  public static void main(String[] arguments) throws IOException {
    if (arguments.length < 2) {
      System.err.println(USAGE);
      System.exit(2);
    }
    int nodes = Budgets.DEFAULT.nodesPerSnapshot();
    int rate = Budgets.DEFAULT.callsPerSecond();
    int queue = Budgets.DEFAULT.queueSize();
    List<MethodPattern> probes = new ArrayList<>();
    List<ExtraStatic> statics = new ArrayList<>();
    for (int i = 2; i < arguments.length; i++) {
      switch (arguments[i]) {
        case "--nodes" -> nodes = Integer.parseInt(arguments[++i]);
        case "--rate" -> rate = Integer.parseInt(arguments[++i]);
        case "--queue" -> queue = Integer.parseInt(arguments[++i]);
        case "--static" -> statics.add(ExtraStatic.parse(arguments[++i]));
        default -> probes.add(MethodPattern.parse(arguments[i]));
      }
    }
    RecorderConfig config =
        new RecorderConfig(Path.of(arguments[1]), probes, new Budgets(nodes, rate, queue), statics);
    try (RecordingSession session = Recorder.attach(Long.parseLong(arguments[0]), config)) {
      print(session.started());
      follow(session);
      SessionSummary summary = session.detach();
      System.out.println(
          "detached: "
              + summary.recordedCalls()
              + " recorded, "
              + summary.droppedCalls()
              + " dropped, "
              + summary.restoredClasses()
              + " classes restored");
      summary.notRestored().forEach(problem -> System.out.println("NOT RESTORED " + problem));
    }
  }

  private static void follow(RecordingSession session) throws IOException {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, Charset.defaultCharset()));
    for (String line = input.readLine();
        line != null && !line.equals("detach");
        line = input.readLine()) {
      String[] words = line.trim().split(" +", 2);
      try {
        if (words.length == 2 && words[0].equals("add")) {
          print(session.install(List.of(MethodPattern.parse(words[1]))));
        } else if (words.length == 2 && words[0].equals("remove")) {
          session
              .remove(List.of(MethodPattern.parse(words[1])))
              .forEach(method -> System.out.println("removed " + method));
        } else if (words.length == 2 && words[0].equals("static")) {
          ExtraStatic wanted = ExtraStatic.parse(words[1]);
          boolean isWaiting = !session.captureStatics(List.of(wanted)).isEmpty();
          System.out.println((isWaiting ? "waiting for " : "capturing ") + wanted);
        } else {
          System.out.println(
              "commands: add PATTERN, remove PATTERN, static PATTERN+CLASS.FIELD, detach");
        }
      } catch (IllegalArgumentException | IOException e) {
        // If the connection is gone, detaching will say so.
        System.out.println(e.getMessage());
      }
    }
  }

  private static void print(ProbeReport report) {
    report.installed().forEach(method -> System.out.println("recording " + method));
    report.failed().forEach(f -> System.out.println("FAILED " + f.method() + ": " + f.reason()));
    report.waiting().forEach(pattern -> System.out.println("waiting for " + pattern));
  }
}
