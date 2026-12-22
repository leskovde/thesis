package cz.cuni.mff.d3s.autodebugger.server;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * ServiceLoader port. Attach creates a new trace exclusively, or fails without remaining attached.
 */
public interface Recorder {
  List<MethodRef> attach(long pid, Path destination) throws IOException;

  void start(List<MethodRef> probes) throws IOException;

  void stop() throws IOException;

  /** Restore bytecode and close the trace, even if still recording. */
  void detach() throws IOException;
}
