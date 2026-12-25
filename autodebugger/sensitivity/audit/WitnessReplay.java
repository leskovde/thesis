package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.fixcheck.FixCheck;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.replay.Observation;
import cz.cuni.mff.d3s.autodebugger.server.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Recover the concrete observations behind selected archived gate rows. */
public final class WitnessReplay {
  private WitnessReplay() {}

  public static void main(String[] args) throws Exception {
    var source = Recording.read(Path.of(args[0]), method -> true);
    var timeout = Duration.ofSeconds(30);
    var old = Arrays.stream(args[2].split("\t")).map(Path::of).toList();
    boolean generated = args[1].equals("C");
    var batch = generated ? CallGenerator.generate(source, old, timeout, 5, 1).read() : source;
    // One plan per task and arm so generation can be shared across candidate and control patches.
    for (String line : Files.readAllLines(Path.of(args[3]))) {
      var fields = line.split("\t");
      var calls = ids(fields[3]);
      var focused = fields[4].isEmpty() ? Set.<Long>of() : ids(fields[4]);
      var selected = batch.calls().stream().filter(c -> calls.contains(c.id())).toList();
      var next = Arrays.stream(fields).skip(5).map(Path::of).toList();
      if (selected.size() != calls.size()
          || !Binding.path(old).equals(fields[1])
          || !Binding.path(next).equals(fields[2])) {
        throw new IllegalStateException("Replay inputs do not match archive for " + fields[0]);
      }
      var recording =
          new Recording(selected, batch.crossings(), 0, batch.problems(), batch.immutableOrder());
      new FixCheck(old, next, timeout, Optional.empty())
          .check(
              recording,
              Set.of(),
              (call, row, before, after) -> {
                var proposed = after.observation();
                var evidence =
                    focused.contains(call.id())
                        ? new Gate.Example(
                            call.id(), call.method(), call.before(), before, proposed, row.difference())
                        : Map.of("old", outcome(before), "proposed", outcome(proposed));
                System.out.println(
                    Json.encode(
                        Map.of("id", fields[0], "call", call.id(),
                            "key", Binding.key(call, batch.immutableOrder()),
                            "status", row.status(), "evidence", evidence)));
              },
              !generated);
    }
  }

  private static Set<Long> ids(String list) {
    return Arrays.stream(list.split(",")).map(Long::valueOf).collect(Collectors.toSet());
  }

  private static Object outcome(Observation observation) {
    return observation instanceof Observation.Observed seen ? seen.outcome() : "NOT_COMPARABLE";
  }
}
