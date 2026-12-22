package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.Budgets;
import cz.cuni.mff.d3s.autodebugger.agent.ExtraStatic;
import cz.cuni.mff.d3s.autodebugger.agent.MethodPattern;
import cz.cuni.mff.d3s.autodebugger.agent.ProbeReport;
import cz.cuni.mff.d3s.autodebugger.agent.RecorderConfig;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Called by the launcher once the recorder's own class loader exists. */
public final class AgentEntry {
  private AgentEntry() {}

  /** Attached: connects back to the client, which then sends requests. */
  public static void attach(String arguments, Instrumentation instrumentation) throws IOException {
    int split = arguments.indexOf(':');
    int port = Integer.parseInt(arguments.substring(0, split));
    Socket socket = new Socket(InetAddress.getLoopbackAddress(), port);
    ControlChannel channel =
        new ControlChannel(socket, arguments.substring(split + 1), instrumentation);
    Thread thread = new Thread(channel, "auto-debugger-control");
    thread.setDaemon(true);
    thread.setContextClassLoader(null);
    thread.start();
  }

  /**
   * {@code -javaagent}: records until the JVM exits. Options are separated by commas: {@code
   * trace=FILE}, {@code probe=CLASS#METHOD} and {@code static=CLASS#METHOD+CLASS.FIELD} (both
   * repeatable), {@code nodes=N}, {@code rate=N}, {@code queue=N}.
   */
  public static void launch(String arguments, Instrumentation instrumentation) {
    String trace = "";
    List<MethodPattern> probes = new ArrayList<>();
    List<ExtraStatic> statics = new ArrayList<>();
    int nodes = Budgets.DEFAULT.nodesPerSnapshot();
    int rate = Budgets.DEFAULT.callsPerSecond();
    int queue = Budgets.DEFAULT.queueSize();
    for (String option : arguments.split(",", -1)) {
      int split = option.indexOf('=');
      String value = option.substring(split + 1);
      switch (split < 0 ? option : option.substring(0, split)) {
        case "trace" -> trace = value;
        case "probe" -> probes.add(MethodPattern.parse(value));
        case "static" -> statics.add(ExtraStatic.parse(value));
        case "nodes" -> nodes = Integer.parseInt(value);
        case "rate" -> rate = Integer.parseInt(value);
        case "queue" -> queue = Integer.parseInt(value);
        default -> throw new IllegalArgumentException("unknown option: " + option);
      }
    }
    if (trace.isEmpty()) {
      throw new IllegalArgumentException("trace=FILE is missing");
    }
    ProbeReport report =
        Session.start(
                instrumentation,
                new RecorderConfig(
                    Path.of(trace), probes, new Budgets(nodes, rate, queue), statics),
                /* attached= */ false)
            .report();
    for (ProbeReport.Failure failure : report.failed()) {
      System.err.println("[auto-debugger] " + failure.method() + ": " + failure.reason());
    }
  }
}
