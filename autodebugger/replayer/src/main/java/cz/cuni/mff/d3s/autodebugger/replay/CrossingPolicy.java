package cz.cuni.mff.d3s.autodebugger.replay;

/** Only STRICT can supply evidence of reproduction. */
public enum CrossingPolicy {
  /** Consume every recorded interaction in its original order. */
  STRICT,
  /** Experiments may reorder distinct argument matches and leave unused interactions. */
  MATCH_RECORDED
}
