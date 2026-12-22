package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Value;

/**
 * How primitives become {@code Value.Primitive.bits}: integral types by value, booleans as 0 or 1,
 * floats as their 32 raw bits (upper half zero), doubles as their 64 raw bits.
 */
public final class Bits {
  private Bits() {}

  static long of(float value) {
    return Float.floatToRawIntBits(value) & 0xffffffffL;
  }

  static long of(double value) {
    return Double.doubleToRawLongBits(value);
  }

  /** Converts a boxed primitive; {@code kind} is its descriptor character. */
  public static Value.Primitive of(char kind, Object boxed) {
    return value(
        kind,
        switch (kind) {
          case 'Z' -> (Boolean) boxed ? 1 : 0;
          case 'C' -> (Character) boxed;
          case 'F' -> of((float) (Float) boxed);
          case 'D' -> of((double) (Double) boxed);
          default -> ((Number) boxed).longValue();
        });
  }

  static Value.Primitive value(char kind, long bits) {
    return new Value.Primitive(type(kind), bits);
  }

  private static PrimitiveType type(char kind) {
    return switch (kind) {
      case 'Z' -> PrimitiveType.BOOLEAN;
      case 'B' -> PrimitiveType.BYTE;
      case 'S' -> PrimitiveType.SHORT;
      case 'C' -> PrimitiveType.CHAR;
      case 'I' -> PrimitiveType.INT;
      case 'J' -> PrimitiveType.LONG;
      case 'F' -> PrimitiveType.FLOAT;
      case 'D' -> PrimitiveType.DOUBLE;
      default -> throw new IllegalArgumentException("not a primitive: " + kind);
    };
  }
}
