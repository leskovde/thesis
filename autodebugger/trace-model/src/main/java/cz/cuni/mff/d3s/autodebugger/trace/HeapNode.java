package cz.cuni.mff.d3s.autodebugger.trace;

import java.util.List;

/** One object in a {@link Snapshot}. */
public sealed interface HeapNode {
  /** Binary name of the runtime class; arrays use JVM notation such as {@code [I}. */
  String type();

  /** An ordinary object, field by field, including inherited and private fields. */
  record Instance(String type, List<Field> fields) implements HeapNode {
    public Instance {
      fields = List.copyOf(fields);
    }
  }

  /** A field, qualified by its declaring class because subclasses may shadow names. */
  record Field(String declaringClass, String name, Value value) {}

  /** An array of any component type. */
  record Array(String type, List<Value> elements) implements HeapNode {
    public Array {
      elements = List.copyOf(elements);
    }
  }

  /** A string, kept as text because its internals differ between JVMs. */
  record Text(String value) implements HeapNode {
    @Override
    public String type() {
      return "java.lang.String";
    }
  }

  /**
   * A map or set whose bucket layout depends on hash codes, stored as entries in iteration order
   * and rebuilt by insertion. Sets use {@link Value.Null} as every entry's value.
   */
  record Hashed(String type, List<Entry> entries) implements HeapNode {
    public Hashed {
      entries = List.copyOf(entries);
    }
  }

  /** One entry of a {@link Hashed} container. */
  record Entry(Value key, Value value) {}

  /** An enum constant. */
  record EnumConstant(String type, String constant) implements HeapNode {}

  /** A {@code Class} object. */
  record ClassLiteral(String named) implements HeapNode {
    @Override
    public String type() {
      return "java.lang.Class";
    }
  }

  /**
   * An object reachable from a static final field, saved as that field so that identity comparisons
   * such as {@code buffer == EMPTY} keep working after replay.
   */
  record StaticConstant(String type, String declaringClass, String field) implements HeapNode {}

  /**
   * A lambda or method reference. Its class exists only in the recorded JVM, so this names what
   * {@code LambdaMetafactory} needs to make an equivalent object elsewhere.
   *
   * @param createdIn class whose code made it, which has access to the implementation
   * @param interfaces the functional interface, then any markers
   * @param implementation the method behind it; {@code <init>} for a constructor reference
   * @param captured what is passed in front of the arguments, a receiver first
   */
  record Lambda(
      String createdIn, List<String> interfaces, MethodRef implementation, List<Value> captured)
      implements HeapNode {
    public Lambda {
      interfaces = List.copyOf(interfaces);
      captured = List.copyOf(captured);
    }

    /** Not the name of any class: the real one contains an address. */
    @Override
    public String type() {
      return createdIn + "$$Lambda";
    }
  }

  /**
   * An object that cannot be saved faithfully, e.g. a thread or a socket. Its presence is always
   * matched by a {@link Loss}.
   */
  record Opaque(String type, String reason) implements HeapNode {}
}
