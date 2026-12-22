package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;

class EntryTest {
  static class Key {
    @Override
    public int hashCode() {
      return 42;
    }

    @Override
    public boolean equals(Object other) {
      return this == other;
    }
  }

  static int count(Set<Key> keys, boolean inspect) {
    return inspect ? keys.iterator().next().hashCode() : keys.size();
  }

  @Test
  void restoringHashKeysIsNotRunningTheProgram() throws Exception {
    Path cp = Path.of(EntryTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    var method = EntryTest.class.getDeclaredMethod("count", Set.class, boolean.class);
    var keys = new HashSet<>(Set.of(new Key()));
    var first = Recordings.capture(method, null, keys, true);
    var second = Recordings.capture(method, null, keys, false);
    var hash = new MethodRef(Key.class.getName(), "hashCode", "()I");
    var both = Set.of(first.method(), hash);
    try (var worker = new Replayer(List.of(cp), Set.of(), Duration.ofSeconds(15), both)) {
      var observed = worker.measure(first);
      assertInstanceOf(Verdict.Reproduced.class, Replayer.compare(first, observed.observation()));
      assertEquals(both, observed.entered());
      var again = worker.measure(second);
      assertInstanceOf(Verdict.Reproduced.class, Replayer.compare(second, again.observation()));
      assertEquals(Set.of(second.method()), again.entered());
    }
  }
}
