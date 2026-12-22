package cz.cuni.mff.d3s.autodebugger.cli;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import javax.tools.ToolProvider;

final class FixTrace {
  private FixTrace() {}

  static String program(Path dir, boolean update) throws IOException {
    Files.createDirectories(dir);
    Path file = dir.resolve("Batch.java");
    String extra =
        update
            ? """
        if (box[0] == 2) box[0]++;
        if (original == 3) System.nanoTime();
        """
            : "\n\n"; // Keep line numbers in the pinned Rules class unchanged.
    Files.writeString(
        file,
        """
        public final class Batch {
          public static int process(int[] box) {
            int original=box[0];
            %s
            return original;
          }

          public static final class Rules {
          public static boolean increment(Object[] before,Object old,Throwable failure,Object[] exit,Object result,Throwable thrown,Object[] after) {
            return thrown==null && (int)result==((int[])before[1])[0] && ((int[])exit[1])[0]==2 && ((int[])after[1])[0]==3;
          }

          public static boolean keepsResult(Object[] before,Object result,Throwable thrown,Object[] after) {
            return thrown==null && (int)result==((int[])before[1])[0];
          }

          public static boolean silent(Object[] before,Object result,Throwable thrown,Object[] after) {
            if (((int[])before[1])[0]==5) throw new IllegalStateException();
            return keepsResult(before,result,thrown,after);
          }
          }

          public static boolean affected(int[] box) {
            if (box[0]==5) throw new IllegalStateException();
            return box[0]==2;
          }
        }
        """
            .formatted(extra));
    assertEquals(
        0,
        ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "-proc:none", "--release", "17", file.toString()));
    return dir.toString();
  }

  private static Value value(int n) {
    return new Value.Primitive(PrimitiveType.INT, n);
  }

  static String write(Path trace, int count, int dropped) {
    return write(trace, count, dropped, false);
  }

  static String write(Path trace, int count, int dropped, boolean updated) {
    var method = new MethodRef("Batch", "process", "([I)I");
    try (var sink = TraceFile.create(trace)) {
      sink.accept(new TraceEvent.SessionStarted(2, "test", 1, false));
      for (int i = 1; i <= count; i++) {
        Snapshot state =
            new Snapshot(
                List.of(new HeapNode.Array("[I", List.of(value(i)))),
                List.of(new Value.Null(), new Value.Ref(0)));
        var after =
            updated && i == 2
                ? new Snapshot(List.of(new HeapNode.Array("[I", List.of(value(3)))), state.roots())
                : state;
        // A stale recording of the fourth call disagrees with both programs.
        Outcome result =
            new Outcome.Returned(new Snapshot(List.of(), List.of(value(i == 4 ? -1 : i))));
        var call =
            new CallRecord(
                i,
                OptionalLong.empty(),
                method,
                1,
                "main",
                0,
                1,
                new CallSite("Test", "test", "Test.java", 1),
                new Ambient("en", "UTC", Map.of()),
                state,
                List.of(),
                result,
                after,
                List.of());
        sink.accept(new TraceEvent.CallRecorded(call));
      }
      if (dropped > 0) sink.accept(new TraceEvent.CallsDropped(method, dropped, "busy"));
      sink.accept(new TraceEvent.SessionEnded(count, dropped));
    }
    return trace.toString();
  }
}
