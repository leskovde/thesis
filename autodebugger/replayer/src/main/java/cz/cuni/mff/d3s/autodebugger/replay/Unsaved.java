package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.*;

/**
 * Which recorded place each unsaved object comes from. A recording does not say this, so it only
 * serves to compare two replays of one record with each other.
 *
 * @param outcome the places by node of the observed outcome
 * @param after the places by node of the observed state after
 * @param doubt why another replay might end otherwise by chance, if it might
 */
public record Unsaved(
    Map<Integer, String> outcome, Map<Integer, String> after, Optional<String> doubt) {
  public static final Unsaved NONE = new Unsaved(Map.of(), Map.of(), Optional.empty());
  private static final String PLACE = "recorded at ";
  private static final int SHOWN = 200;

  public Unsaved {
    outcome = Map.copyOf(outcome);
    after = Map.copyOf(after);
  }

  /** The number tells apart places whose paths are cut, or go through fields of one name. */
  static String place(Gap gap, int node) {
    String path = gap.path();
    return (path.length() > SHOWN ? path.substring(0, SHOWN) + "..." : path) + " #" + node;
  }

  /** What two replays know about this unsaved object. */
  static Optional<String> identity(HeapNode.Opaque object) {
    return object.reason().startsWith(PLACE)
        ? Optional.of(object.reason())
        : Resources.identity(object);
  }

  static Snapshot named(Snapshot graph, Map<Integer, String> places) {
    if (places.isEmpty()) return graph;
    List<HeapNode> nodes = new ArrayList<>(graph.nodes());
    places.forEach(
        (i, place) -> nodes.set(i, new HeapNode.Opaque(nodes.get(i).type(), PLACE + place)));
    return new Snapshot(nodes, graph.roots(), graph.statics());
  }
}
