package cz.cuni.mff.d3s.autodebugger.replay;

/** An instance field that a new version of the program added to a recorded class. */
public record AddedField(String declaringClass, String name) implements Comparable<AddedField> {
  @Override
  public int compareTo(AddedField other) {
    int first = declaringClass.compareTo(other.declaringClass);
    return first != 0 ? first : name.compareTo(other.name);
  }

  @Override
  public String toString() {
    return declaringClass + "." + name;
  }
}
