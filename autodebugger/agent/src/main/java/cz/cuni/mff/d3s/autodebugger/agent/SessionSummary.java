package cz.cuni.mff.d3s.autodebugger.agent;

import java.util.List;

/**
 * How a session ended.
 *
 * @param recordedCalls calls in the trace
 * @param droppedCalls calls that were only counted
 * @param restoredClasses classes that had been changed and were compared with their original
 *     bytecode after being restored
 * @param notRestored classes for which that failed, with the reason
 */
public record SessionSummary(
    long recordedCalls, long droppedCalls, int restoredClasses, List<String> notRestored) {
  public SessionSummary {
    notRestored = List.copyOf(notRestored);
  }
}
