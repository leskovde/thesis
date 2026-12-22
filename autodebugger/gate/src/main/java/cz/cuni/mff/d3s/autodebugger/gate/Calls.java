package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** Generated calls must also include the observed old behaviour and account for losses. */
@FunctionalInterface
public interface Calls {
  Recording read();

  default List<Policy.Shortfall> shortfalls() {
    return List.of();
  }

  default Optional<Path> trace() {
    return Optional.empty();
  }

  static Calls from(Path trace, Recording recording) {
    return new Calls() {
      @Override
      public Recording read() {
        return recording;
      }

      @Override
      public Optional<Path> trace() {
        return Optional.of(trace);
      }
    };
  }

  static Calls recorded(Path file, Predicate<MethodRef> selected) {
    return new Calls() {
      @Override
      public Optional<Path> trace() {
        return Optional.of(file);
      }

      @Override
      public Recording read() {
        var all = Recording.read(file, method -> true);
        return new Recording(
            all.calls().stream().filter(c -> selected.test(c.method())).toList(),
            all.crossings(),
            all.dropped(),
            all.problems(),
            all.immutableOrder());
      }
    };
  }
}
