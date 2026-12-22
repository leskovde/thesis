package cz.cuni.mff.d3s.autodebugger.agent.capture;

import java.util.HashMap;
import java.util.Map;

/**
 * Numbers the resources of one call record from 1, in the order in which the record meets them, so
 * that similar calls have similar records. The replayer recognises a resource by its number.
 */
public final class CallResources {
  private final Map<Long, Integer> numbers = new HashMap<>();

  int number(long inSession) {
    return numbers.computeIfAbsent(inSession, resource -> numbers.size() + 1);
  }
}
