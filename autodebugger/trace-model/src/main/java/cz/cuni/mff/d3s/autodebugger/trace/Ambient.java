package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.Map;
import java.util.TreeMap;

/**
 * Surroundings a method can read without receiving them as arguments.
 *
 * @param locale IETF language tag
 * @param timeZone zone id
 * @param properties system properties whose values may affect behaviour, sorted by name
 */
public record Ambient(String locale, String timeZone, Map<String, String> properties) {
  public Ambient {
    properties = java.util.Collections.unmodifiableMap(new TreeMap<>(properties));
  }
}
