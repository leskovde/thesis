package cz.cuni.mff.d3s.autodebugger.replay;

import java.util.*;

/**
 * What a replay wrote to files and sockets that the state before held. A recording does not say
 * this, so it only serves to compare two replays of one record with each other.
 *
 * @param parts in the order of writing. Neighbours of one kind to one sink are joined, because how
 *     a text is split over calls is no behaviour
 */
public record Writes(List<Part> parts) {
  public static final Writes NONE = new Writes(List.of());
  private static final int SHOWN = 80;

  public enum Kind {
    TEXT,
    /** Bytes that no character set made here, one character each. */
    BYTES,
    /** From here on others can see what was written. */
    FLUSH,
    /** No write: a crossing whose answer may depend on what was written before. */
    CROSSING
  }

  /**
   * One part of the output, also shown in JSON call witnesses.
   *
   * @param sink a path that a permission can name, empty for a crossing
   */
  public record Part(String sink, Kind kind, String content) {}

  /** The first difference in one sink. */
  public record Difference(String path, String before, String after) {}

  public Writes {
    parts = List.copyOf(parts);
  }

  /** The sinks that were used, in the order of their first use. */
  public List<String> sinks() {
    return parts.stream().map(Part::sink).filter(s -> !s.isEmpty()).distinct().toList();
  }

  /** What each sink got, for sinks that two replays used differently. */
  public static List<Difference> differences(Writes old, Writes next) {
    Set<String> sinks = new LinkedHashSet<>(old.sinks());
    sinks.addAll(next.sinks());
    List<Difference> found = new ArrayList<>();
    for (String sink : sinks) {
      List<Part> left = old.to(sink);
      List<Part> right = next.to(sink);
      if (!left.equals(right)) found.add(difference(sink, left, right));
    }
    return found;
  }

  /** Empty if both wrote the same. */
  static Optional<Verdict> compare(Writes old, Writes next) {
    List<Difference> different = differences(old, next);
    if (!different.isEmpty()) return Optional.of(new Verdict.Diverged(different.get(0).path()));
    if (old.equals(next)) return Optional.empty();
    // Two sinks may end in one file, and a crossing may read it. Only the recorded JVM knew.
    return Optional.of(
        new Verdict.NotComparable(
            "Each sink got the same, but in another order among sinks or crossings: "
                + String.join(", ", old.sinks())));
  }

  private List<Part> to(String sink) {
    List<Part> joined = new ArrayList<>();
    for (Part part : parts) if (part.sink().equals(sink)) join(joined, part);
    return joined;
  }

  static void join(List<Part> parts, Part next) {
    Part last = parts.isEmpty() ? null : parts.get(parts.size() - 1);
    if (last == null || !last.sink().equals(next.sink()) || last.kind() != next.kind())
      parts.add(next);
    else if (!next.content().isEmpty())
      parts.set(
          parts.size() - 1,
          new Part(next.sink(), next.kind(), last.content().concat(next.content())));
  }

  private static Difference difference(String sink, List<Part> left, List<Part> right) {
    int at = 0;
    while (at < left.size() && at < right.size() && left.get(at).equals(right.get(at))) at++;
    String from = at < left.size() ? show(left.get(at)) : "<nothing more>";
    String to = at < right.size() ? show(right.get(at)) : "<nothing more>";
    int same = 0;
    while (same < from.length() && same < to.length() && from.charAt(same) == to.charAt(same))
      same++;
    int start = Math.max(0, same - SHOWN / 2);
    return new Difference(sink, cut(from, start), cut(to, start));
  }

  private static String cut(String text, int start) {
    int end = Math.min(text.length(), start + SHOWN);
    return (start > 0 ? "..." : "")
        + text.substring(Math.min(start, end), end)
        + (end < text.length() ? "..." : "");
  }

  private static String show(Part part) {
    return switch (part.kind()) {
      case TEXT -> part.content();
      case BYTES -> "bytes " + part.content();
      case FLUSH -> "<flush>";
      case CROSSING -> throw new IllegalArgumentException("No write");
    };
  }
}
