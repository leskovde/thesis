package cz.cuni.mff.d3s.autodebugger.replay;

import java.util.ArrayList;
import java.util.List;

/**
 * Gaps the state had and the replay never read. A replay may have written to those that are
 * outputs, which a recording does not show. Statics that were never read are unknown, and not
 * counted.
 *
 * @param places the first few, as paths into the state before
 */
public record Untouched(int count, List<String> places) {
  static final int SHOWN = 20;
  public static final Untouched NONE = new Untouched(0, List.of());

  Untouched and(Untouched more) {
    List<String> all = new ArrayList<>(places);
    all.addAll(more.places);
    return new Untouched(count + more.count, all);
  }

  public Untouched {
    places = places.stream().limit(SHOWN).toList();
  }
}
