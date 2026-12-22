package cz.cuni.mff.d3s.autodebugger.replay;

import java.util.List;

/**
 * Gaps the state had and the replay never read. Statics that were never read are unknown, and not
 * counted.
 *
 * @param places the first few, as paths into the state before
 */
public record Untouched(int count, List<String> places) {
  static final int SHOWN = 20;
  public static final Untouched NONE = new Untouched(0, List.of());

  public Untouched {
    places = places.stream().limit(SHOWN).toList();
  }
}
