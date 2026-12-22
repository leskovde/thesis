package cz.cuni.mff.d3s.autodebugger.replay;

/** A place in the recorded state whose content the replay does not know. */
public sealed interface Gap {
  /** In the recorder's own words, so that it can capture more there next time. */
  String path();

  /** An object that was not saved, or cannot be rebuilt. */
  record Unread(String path) implements Gap {}

  /** An application static that is not in the record and may differ from its initial value. */
  record MissingStatic(String declaringClass, String name) implements Gap {
    @Override
    public String path() {
      return "before/static " + declaringClass + "." + name;
    }
  }
}
