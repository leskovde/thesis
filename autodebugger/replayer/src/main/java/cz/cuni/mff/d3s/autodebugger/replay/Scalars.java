package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.Locale;

final class Scalars {
  private Scalars() {}

  static Value.Primitive encode(Class<?> type, Object value) {
    PrimitiveType kind = PrimitiveType.valueOf(type.getName().toUpperCase(Locale.ROOT));
    return new Value.Primitive(
        kind,
        switch (kind) {
          case BOOLEAN -> (Boolean) value ? 1L : 0L;
          case CHAR -> (Character) value;
          case FLOAT -> Integer.toUnsignedLong(Float.floatToRawIntBits((Float) value));
          case DOUBLE -> Double.doubleToRawLongBits((Double) value);
          default -> ((Number) value).longValue();
        });
  }

  static Object decode(Value.Primitive primitive) {
    long bits = primitive.bits();
    return switch (primitive.type()) {
      case BOOLEAN -> bits != 0;
      case CHAR -> (char) bits;
      case BYTE -> (byte) bits;
      case SHORT -> (short) bits;
      case INT -> (int) bits;
      case LONG -> bits;
      case FLOAT -> Float.intBitsToFloat((int) bits);
      case DOUBLE -> Double.longBitsToDouble(bits);
    };
  }
}
