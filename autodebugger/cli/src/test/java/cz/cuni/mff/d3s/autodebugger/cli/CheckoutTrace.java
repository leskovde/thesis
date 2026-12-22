package cz.cuni.mff.d3s.autodebugger.cli;

import cz.cuni.mff.d3s.autodebugger.contrast.*;
import cz.cuni.mff.d3s.autodebugger.replay.ReflectiveCapture;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent.*;
import java.net.URISyntaxException;
import java.nio.file.*;
import java.util.*;

public final class CheckoutTrace {
  private CheckoutTrace() {}

  static Path program() throws URISyntaxException {
    return Path.of(
        CheckoutProgram.class.getProtectionDomain().getCodeSource().getLocation().toURI());
  }

  public static void main(String[] args) throws Exception {
    Path file =
        Files.createTempDirectory(Files.createDirectories(Path.of(args[0])), "run-")
            .resolve("checkout.adbg");
    write(file, Integer.parseInt(args[1]));
    System.out.println(file);
    System.out.println(program());
  }

  static void write(Path file, int count) {
    var random = new Random(71);
    try (var sink = TraceFile.create(file)) {
      sink.accept(new SessionStarted(2, "checkout", 1, false));
      sink.accept(new ProbeFailed(CheckoutCases.TIME, "<script>alert(1)</script>"));
      sink.accept(new CallsDropped(CheckoutCases.TIME, 3, "budget"));
      for (int i = 0; i < count; i++) {
        var call =
            CheckoutCases.record(
                CheckoutCases.EMPTY,
                i,
                random,
                error -> {
                  try {
                    return ReflectiveCapture.threw(error);
                  } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                  }
                });
        sink.accept(new CallRecorded(call));
      }
      sink.accept(new SessionEnded(count, 3));
    }
  }
}
