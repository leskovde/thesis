package cz.cuni.mff.d3s.autodebugger.trace;

/**
 * What a field, argument, element or result holds. Identity matters only for {@link Ref}; every
 * other case is compared by content.
 */
public sealed interface Value {
  /** The absent reference. */
  record Null() implements Value {}

  /**
   * A primitive. Floating-point values are compared by bits, so NaN equals NaN and 0.0 differs from
   * -0.0. Boxed objects are heap nodes, because their identity is observable.
   */
  record Primitive(PrimitiveType type, long bits) implements Value {}

  /** A reference to {@code snapshot.nodes().get(node)}. */
  record Ref(int node) implements Value {
    public Ref {
      if (node < 0) {
        throw new IllegalArgumentException("negative node index: " + node);
      }
    }
  }
}
