package cz.cuni.mff.d3s.autodebugger.trace;

/**
 * Something the recorder could not save. Losses are data, never log messages, so that no result can
 * silently rest on an incomplete recording.
 *
 * @param where path from the call, e.g. {@code before/arg[0].socket}
 */
public record Loss(Kind kind, String where, String detail) {
  /** Why information is missing. */
  public enum Kind {
    UNSUPPORTED_OBJECT,
    INACCESSIBLE_FIELD,
    SIZE_LIMIT,
    RECORDER_ERROR
  }
}
