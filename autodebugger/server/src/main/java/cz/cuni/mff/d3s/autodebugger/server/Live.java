package cz.cuni.mff.d3s.autodebugger.server;

import com.sun.tools.attach.AttachNotSupportedException;
import com.sun.tools.attach.VirtualMachine;
import cz.cuni.mff.d3s.autodebugger.agent.Budgets;
import cz.cuni.mff.d3s.autodebugger.agent.MethodPattern;
import cz.cuni.mff.d3s.autodebugger.agent.ProbeReport;
import cz.cuni.mff.d3s.autodebugger.agent.Recorder;
import cz.cuni.mff.d3s.autodebugger.agent.RecorderConfig;
import cz.cuni.mff.d3s.autodebugger.agent.RecordingSession;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** Recording from a running program: at most one at a time. */
final class Live {
  /** A finished recording, together with what is needed to replay it. */
  record Finished(Path trace, List<Path> classPath, List<String> problems) {}

  private record Active(
      String pid, Path trace, List<Path> classPath, RecordingSession session, Set<MethodRef> on) {}

  private final Path folder;
  private @Nullable Active active;
  private List<ProbeReport.Failure> failed = List.of();
  private List<String> waiting = List.of();
  private String scanned = "";
  private List<MethodRef> methods = List.of();

  Live(Path folder) {
    this.folder = folder;
  }

  private static List<Map<String, String>> machines() {
    String own = Long.toString(ProcessHandle.current().pid());
    return VirtualMachine.list().stream()
        .filter(vm -> !own.equals(vm.id()))
        .map(vm -> Map.of("pid", vm.id(), "name", vm.displayName()))
        .toList();
  }

  synchronized Object state() {
    Active now = active;
    if (now == null) return Map.of("machines", machines());
    return Map.of(
        "pid",
        now.pid,
        "trace",
        now.trace.toString(),
        "installed",
        List.copyOf(now.on),
        "failed",
        failed,
        "waiting",
        waiting);
  }

  /** Methods in the class path of the program. The program itself is not changed. */
  synchronized Object methods(String pid, String text) throws IOException {
    if (!scanned.equals(pid)) {
      methods = ClassPath.methods(classPath(pid));
      scanned = pid;
    }
    String wanted = text.toLowerCase(Locale.ROOT);
    List<MethodRef> found =
        methods.stream()
            .filter(m -> (m.className() + "#" + m.name()).toLowerCase(Locale.ROOT).contains(wanted))
            .toList();
    return Map.of("total", found.size(), "methods", found.subList(0, Math.min(100, found.size())));
  }

  synchronized Object record(String pid, List<MethodPattern> patterns) throws IOException {
    if (active != null) throw new IllegalArgumentException("Finish the current recording first");
    List<Path> classPath = classPath(pid);
    Path trace = folder.resolve("recording-" + pid + "-" + System.currentTimeMillis() + ".adbg");
    RecordingSession session =
        Recorder.attach(
            Long.parseLong(pid),
            new RecorderConfig(trace.toAbsolutePath(), patterns, Budgets.DEFAULT));
    active = new Active(pid, trace, classPath, session, new LinkedHashSet<>());
    failed = List.of();
    waiting = List.of();
    note(session.started());
    return state();
  }

  synchronized Object add(List<MethodPattern> patterns) throws IOException {
    note(recording().session.install(patterns));
    return state();
  }

  synchronized Object remove(List<MethodPattern> patterns) throws IOException {
    recording().session.remove(patterns).forEach(recording().on::remove);
    waiting = waiting.stream().filter(w -> !patterns.contains(MethodPattern.parse(w))).toList();
    return state();
  }

  /** Detaches. If the program is gone, the recording made so far is still returned. */
  synchronized Finished finish() {
    Active last = recording();
    active = null;
    List<String> problems = new ArrayList<>();
    try {
      problems.addAll(last.session.detach().notRestored());
    } catch (IOException e) {
      problems.add("The program ended or closed the connection: " + e.getMessage());
    }
    return new Finished(last.trace, last.classPath, problems);
  }

  synchronized void close() {
    if (active != null) finish();
  }

  private Active recording() {
    if (active == null) throw new IllegalArgumentException("No recording in progress");
    return active;
  }

  private void note(ProbeReport report) {
    recording().on.addAll(report.installed());
    failed = join(failed, report.failed());
    waiting = join(waiting, report.waiting().stream().map(MethodPattern::toString).toList());
  }

  private static <T> List<T> join(List<T> old, List<T> more) {
    Set<T> all = new LinkedHashSet<>(old);
    all.addAll(more);
    return List.copyOf(all);
  }

  private static List<Path> classPath(String pid) throws IOException {
    if (machines().stream().noneMatch(m -> pid.equals(m.get("pid"))))
      throw new IllegalArgumentException("Select a running Java program");
    try {
      VirtualMachine machine = VirtualMachine.attach(pid);
      try {
        Properties properties = machine.getSystemProperties();
        Path directory = Path.of(properties.getProperty("user.dir"));
        return Arrays.stream(
                properties.getProperty("java.class.path", "").split(File.pathSeparator, -1))
            .filter(entry -> !entry.isEmpty())
            .map(directory::resolve)
            .filter(entry -> entry.toFile().exists())
            .toList();
      } finally {
        machine.detach();
      }
    } catch (AttachNotSupportedException e) {
      throw new IOException("Program " + pid + " does not accept attaching", e);
    }
  }
}
