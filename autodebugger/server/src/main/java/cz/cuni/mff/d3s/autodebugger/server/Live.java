package cz.cuni.mff.d3s.autodebugger.server;

import com.sun.tools.attach.VirtualMachine;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

final class Live {
  private final Optional<Recorder> recorder;
  private final Optional<Path> destination;
  private String pid = "";
  private List<MethodRef> methods = List.of();
  private List<Integer> selected = List.of();

  Live(Optional<Recorder> recorder, Optional<Path> destination) {
    this.recorder = recorder;
    this.destination = destination;
  }

  private static List<Map<String, String>> machines() {
    String own = Long.toString(ProcessHandle.current().pid());
    return VirtualMachine.list().stream()
        .filter(vm -> !own.equals(vm.id()))
        .map(vm -> Map.of("pid", vm.id(), "name", vm.displayName()))
        .toList();
  }

  synchronized Object state() {
    return Map.of(
        "available",
        recorder.isPresent(),
        "destination",
        destination.map(Path::toString),
        "pid",
        pid,
        "methods",
        methods,
        "selected",
        selected,
        "machines",
        machines());
  }

  synchronized Object change(String action, Map<String, String> params) throws IOException {
    Recorder port =
        recorder.orElseThrow(() -> new IllegalArgumentException("Recorder unavailable"));
    switch (action) {
      case "attach" -> {
        String target = params.getOrDefault("pid", "");
        if (!pid.isEmpty() || machines().stream().noneMatch(m -> target.equals(m.get("pid"))))
          throw new IllegalArgumentException("Select an available JVM");
        methods =
            List.copyOf(
                port.attach(
                    Long.parseLong(target),
                    destination.orElseThrow(
                        () -> new IllegalArgumentException("Supply --record-to"))));
        pid = target;
      }
      case "start" -> {
        var indices =
            Arrays.stream(params.getOrDefault("methods", "").split(",", -1))
                .map(Integer::valueOf)
                .distinct()
                .toList();
        if (pid.isEmpty()
            || !selected.isEmpty()
            || indices.isEmpty()
            || indices.stream().anyMatch(i -> i < 0 || i >= methods.size()))
          throw new IllegalArgumentException("Choose methods while stopped");
        port.start(indices.stream().map(methods::get).toList());
        selected = indices;
      }
      case "stop" -> {
        if (selected.isEmpty()) throw new IllegalArgumentException("No recording in progress");
        port.stop();
        selected = List.of();
      }
      case "detach" -> detach();
      default -> throw new IllegalArgumentException("Unknown recorder action");
    }
    return state();
  }

  synchronized void detach() throws IOException {
    if (!pid.isEmpty()) {
      recorder.orElseThrow().detach();
      pid = "";
      methods = List.of();
      selected = List.of();
    }
  }
}
