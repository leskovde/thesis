package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;

/** An experimental input kept apart from the immutable record it was derived from. */
public record Neighbour(CallRecord original, Snapshot before) {}
