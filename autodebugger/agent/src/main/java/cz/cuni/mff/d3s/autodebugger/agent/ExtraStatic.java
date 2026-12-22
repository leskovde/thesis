package cz.cuni.mff.d3s.autodebugger.agent;

/**
 * A static field to record with the calls of some methods although none of their classes reads it,
 * e.g. because a replay touched it and found it missing. Written {@code class#method+class.field},
 * where the part before the plus is a {@link MethodPattern}.
 *
 * @param className class that declares or inherits the field
 */
public record ExtraStatic(MethodPattern probe, String className, String fieldName) {
  public ExtraStatic {
    if (className.isBlank() || fieldName.isBlank() || (className + fieldName).indexOf('*') >= 0) {
      throw new IllegalArgumentException("an extra static names one class and one field");
    }
  }

  public static ExtraStatic parse(String text) {
    int plus = text.indexOf('+');
    int dot = text.lastIndexOf('.');
    if (plus < 0 || dot < plus) {
      throw new IllegalArgumentException("expected class#method+class.field, got: " + text);
    }
    return new ExtraStatic(
        MethodPattern.parse(text.substring(0, plus)),
        text.substring(plus + 1, dot),
        text.substring(dot + 1));
  }

  @Override
  public String toString() {
    return probe + "+" + className + "." + fieldName;
  }
}
