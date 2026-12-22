package cz.cuni.mff.d3s.autodebugger.scenarios;

/** Which version of the application runs. */
public enum Variant {
  BUGGY("buggy"),
  FIXED("fixed"),
  WRONG_FIX("wrongfix");

  private final String key;

  Variant(String key) {
    this.key = key;
  }

  String key() {
    return key;
  }
}
