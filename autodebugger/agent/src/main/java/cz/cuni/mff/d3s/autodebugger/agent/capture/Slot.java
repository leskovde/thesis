package cz.cuni.mff.d3s.autodebugger.agent.capture;

import org.jspecify.annotations.Nullable;

/**
 * A field's place in memory.
 *
 * @param kind descriptor character of a primitive, or {@code L} for any reference
 * @param base the holder of a static field, null for an instance field
 */
record Slot(Class<?> owner, String name, char kind, long offset, @Nullable Object base) {
  boolean isReference() {
    return kind == 'L';
  }

  @Nullable Object reference(@Nullable Object holder) {
    return Memory.reference(base == null ? holder : base, offset);
  }

  long bits(@Nullable Object holder) {
    return Memory.bits(base == null ? holder : base, offset, kind);
  }
}
