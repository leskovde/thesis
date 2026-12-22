package org.example.support;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * The canonical text of a value in the ground-truth log. The harness renders recorded snapshots by
 * the same rules.
 */
public final class Text {
  private Text() {}

  public static String of(@Nullable Object value) {
    if (value == null) {
      return "null";
    }
    if (value instanceof String string) {
      return quote(string);
    }
    if (value instanceof Number || value instanceof Boolean) {
      return value.toString();
    }
    if (value instanceof Enum<?> constant) {
      return constant.getDeclaringClass().getName() + "." + constant.name();
    }
    if (value instanceof List<?> list) {
      return list.stream().map(Text::of).collect(Collectors.joining(",", "[", "]"));
    }
    if (value instanceof Map<?, ?> map) {
      return map.entrySet().stream()
          .map(entry -> of(entry.getKey()) + "=" + of(entry.getValue()))
          .collect(Collectors.joining(",", "{", "}"));
    }
    // JDK classes do not open their fields, so these two are spelled out field by field.
    if (value instanceof LocalDate date) {
      return "java.time.LocalDate{day="
          + date.getDayOfMonth()
          + ",month="
          + date.getMonthValue()
          + ",year="
          + date.getYear()
          + "}";
    }
    if (value instanceof Instant instant) {
      return "java.time.Instant{nanos="
          + instant.getNano()
          + ",seconds="
          + instant.getEpochSecond()
          + "}";
    }
    return object(value);
  }

  /**
   * The throwable and its causes, without stack traces. Messages are given only for the JDK's and
   * the applications' own exceptions: a library may compose its message in {@code getMessage()}, so
   * that no field holds it (H2 does, and adds internal row numbers).
   */
  public static String thrown(Throwable thrown) {
    StringBuilder text = new StringBuilder("threw ");
    for (Throwable next = thrown; next != null; next = next.getCause()) {
      if (next != thrown) {
        text.append(" caused by ");
      }
      String type = next.getClass().getName();
      boolean ours = type.startsWith("java.") || type.startsWith("org.example.");
      text.append(type).append('(').append(ours ? of(next.getMessage()) : "_").append(')');
    }
    return text.toString();
  }

  private static String object(Object value) {
    return Arrays.stream(value.getClass().getDeclaredFields())
        .filter(field -> !Modifier.isStatic(field.getModifiers()))
        .sorted(Comparator.comparing(Field::getName))
        .map(field -> field.getName() + "=" + of(read(field, value)))
        .collect(Collectors.joining(",", value.getClass().getName() + "{", "}"));
  }

  private static @Nullable Object read(Field field, Object owner) {
    try {
      field.setAccessible(true);
      return field.get(owner);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String quote(String string) {
    return '"'
        + string
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
        + '"';
  }
}
