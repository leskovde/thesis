package cz.cuni.mff.d3s.autodebugger.scenarios;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;

/**
 * One call of a chosen method, as its caller saw it. Values are in the canonical text that {@link
 * RecordingText} produces from a recording.
 *
 * @param sequence order of entry
 * @param arguments the arguments at entry, without the receiver
 * @param argumentsAfter the same arguments at exit
 */
public record GroundTruthCall(
    long sequence,
    String threadName,
    long threadId,
    MethodRef method,
    String arguments,
    String argumentsAfter,
    String outcome) {
  /** Everything that does not depend on how threads were scheduled. */
  public String withoutScheduling() {
    String call = method + " " + arguments + " -> " + argumentsAfter + " " + outcome;
    // H2 quotes its internal row key in constraint violations; concurrent inserts race for it
    return call.replaceAll("/\\* (key:)?\\d+ \\*/", "");
  }
}
