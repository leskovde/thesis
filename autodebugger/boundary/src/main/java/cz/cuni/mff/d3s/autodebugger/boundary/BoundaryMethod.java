package cz.cuni.mff.d3s.autodebugger.boundary;

/**
 * One entry of the catalogue.
 *
 * @param owner binary name of the declaring class or interface
 * @param name method name, {@code <init>}, or {@code *} for every method of an interface
 * @param descriptor JVM descriptor, or empty for every overload
 * @param isNative the method has no bytecode, so its callers must be rewritten instead
 */
public record BoundaryMethod(
    Category category,
    String owner,
    String name,
    String descriptor,
    Reach reach,
    boolean isNative) {

  /** The part of the outside world that is reached. */
  public enum Category {
    CLOCK,
    RANDOM,
    FILE,
    SOCKET,
    ENVIRONMENT,
    DATABASE,
    PROCESS
  }

  /** Where the crossing code lives. */
  public enum Reach {
    /** In the owner itself. */
    DECLARED,
    /** In every class that implements the owner. */
    IMPLEMENTATIONS
  }

  /** Whether this entry names the given method, taking the owner as already matched. */
  public boolean names(String method, String methodDescriptor) {
    return (name.equals("*") || name.equals(method))
        && (descriptor.isEmpty() || descriptor.equals(methodDescriptor));
  }
}
