package cz.cuni.mff.d3s.autodebugger.server;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionTest {
  @Test
  void interruptedSessionKeepsGapsEvenOnEmptyPage(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("session");
    MethodRef method = new MethodRef("Test", "run", "()V");
    try (TraceSink sink = TraceFile.create(file)) {
      sink.accept(new TraceEvent.SessionStarted(2, "21", 1, true));
      sink.accept(new TraceEvent.ProbeFailed(method, "unsupported"));
      sink.accept(new TraceEvent.CallsDropped(method, 5, "budget"));
    }
    var session = new Session(file);
    var page = session.page(new Session.Filter("unknown", "", "", ""), 10, 10);
    assertFalse(page.coverage().ended());
    assertEquals(5, page.coverage().dropped());
    assertEquals(1, page.coverage().failed());
    assertEquals(2, page.coverage().gaps().size());
    assertTrue(page.calls().isEmpty());
    assertThrows(IllegalArgumentException.class, () -> session.call(0));
  }

  @Test
  void losslessJson() {
    assertEquals(
        "[\"9223372036854775807\",null,\"\\uD800\"]",
        Json.encode(java.util.List.of(Long.MAX_VALUE, OptionalLong.empty(), "\ud800")));
  }
}
