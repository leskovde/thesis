package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * A recorded call that starts from an edited state.
 *
 * @param joint the canonical state before the call, followed by the objects that edits bring in
 * @param edits in ascending order of slots for each object; all slots are those of {@code joint}
 */
public record Change(long call, Snapshot joint, List<Edit> edits) {
  public Change {
    edits = List.copyOf(edits);
  }

  Change without(int edit) {
    List<Edit> left = new ArrayList<>(edits);
    left.remove(edit);
    return new Change(call, joint, left);
  }
}
