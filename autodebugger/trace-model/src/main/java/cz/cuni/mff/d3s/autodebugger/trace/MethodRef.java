package cz.cuni.mff.d3s.autodebugger.trace;

/**
 * Names one method exactly, overloads included.
 *
 * @param className binary name, e.g. {@code java.util.Map$Entry}
 * @param name method name, or {@code <init>} for a constructor
 * @param descriptor JVM descriptor, e.g. {@code (ILjava/lang/String;)V}
 */
public record MethodRef(String className, String name, String descriptor) {
  public MethodRef {
    if (className.isBlank() || name.isBlank() || !descriptor.startsWith("(")) {
      throw new IllegalArgumentException("not a method: " + className + "#" + name + descriptor);
    }
  }

  public boolean isConstructor() {
    return name.equals("<init>");
  }

  @Override
  public String toString() {
    return className + "#" + name + descriptor;
  }
}
