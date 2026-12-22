package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.List;

/**
 * One explicit change of a state. The owner is a path of slots: an entry point, then a slot of the
 * object found there, and so on. Slots are those of {@code Snapshot.references}. The empty path
 * means the entry points themselves; the entry point after the last one holds the static fields.
 */
public sealed interface Edit {
  List<Integer> owner();

  Edit reversed();

  /** Replace the values {@code old} from slot {@code at} on. An empty side inserts or removes. */
  record Splice(List<Integer> owner, int at, List<Value> old, List<Value> now) implements Edit {
    public Splice {
      owner = List.copyOf(owner);
      old = List.copyOf(old);
      now = List.copyOf(now);
    }

    @Override
    public Edit reversed() {
      return new Splice(owner, at, now, old);
    }
  }

  /** Replace the content of a string. */
  record Text(List<Integer> owner, String old, String now) implements Edit {
    public Text {
      owner = List.copyOf(owner);
    }

    @Override
    public Edit reversed() {
      return new Text(owner, now, old);
    }
  }
}
