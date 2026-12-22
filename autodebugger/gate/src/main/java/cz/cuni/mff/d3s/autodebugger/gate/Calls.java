package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.nio.file.Path;
import java.util.function.Predicate;

/** Generated calls must also include the observed old behaviour and account for losses. */
@FunctionalInterface
public interface Calls {
  Recording read();

  static Calls recorded(Path file, Predicate<MethodRef> selected) {
    return () -> Recording.read(file, selected);
  }
}
