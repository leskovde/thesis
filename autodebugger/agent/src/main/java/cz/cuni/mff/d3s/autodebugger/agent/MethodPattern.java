package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;

/**
 * Which methods to probe, written {@code class#method} or {@code class#method(descriptor)}. In the
 * class and method names, {@code *} stands for any characters. Without a descriptor every overload
 * matches. Constructors are called {@code <init>}.
 */
public record MethodPattern(String className, String methodName, String descriptor) {
  public MethodPattern {
    if (className.isBlank() || methodName.isBlank()) {
      throw new IllegalArgumentException("a pattern names a class and a method");
    }
  }

  public static MethodPattern parse(String text) {
    int hash = text.indexOf('#');
    if (hash < 0) {
      throw new IllegalArgumentException("expected class#method, got: " + text);
    }
    String method = text.substring(hash + 1);
    int split = method.indexOf('(');
    return new MethodPattern(
        text.substring(0, hash),
        split < 0 ? method : method.substring(0, split),
        split < 0 ? "" : method.substring(split));
  }

  public static MethodPattern exactly(MethodRef method) {
    return new MethodPattern(method.className(), method.name(), method.descriptor());
  }

  public boolean matchesClass(String name) {
    return glob(className, name);
  }

  public boolean matchesMethod(String name, String methodDescriptor) {
    return glob(methodName, name) && (descriptor.isEmpty() || descriptor.equals(methodDescriptor));
  }

  /** Whether the pattern asks for particular methods, as opposed to whatever matches. */
  public boolean isExact() {
    return className.indexOf('*') < 0 && methodName.indexOf('*') < 0;
  }

  /** A name for the pattern in events about methods that were never found. */
  public MethodRef asMethod() {
    return new MethodRef(className, methodName, descriptor.isEmpty() ? "(*)" : descriptor);
  }

  private static boolean glob(String pattern, String text) {
    int star = pattern.indexOf('*');
    if (star < 0) {
      return pattern.equals(text);
    }
    if (!text.startsWith(pattern.substring(0, star))) {
      return false;
    }
    String rest = pattern.substring(star + 1);
    for (int i = star; i <= text.length(); i++) {
      if (glob(rest, text.substring(i))) {
        return true;
      }
    }
    return false;
  }

  @Override
  public String toString() {
    return className + "#" + methodName + descriptor;
  }
}
