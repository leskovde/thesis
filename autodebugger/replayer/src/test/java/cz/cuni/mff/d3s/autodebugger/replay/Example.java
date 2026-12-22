package cz.cuni.mff.d3s.autodebugger.replay;

import java.io.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.function.IntUnaryOperator;

final class Example {
  private static int calls;
  private final int factor;

  Example(int factor) {
    this.factor = factor;
  }

  final class Line {
    private int price;

    Line(int price) {
      this.price = price;
    }

    int multiply() {
      return price * factor;
    }
  }

  static final class Cart {
    private final Line[] items;

    Cart(Line[] items) {
      this.items = items;
    }
  }

  static void increment(Cart cart) {
    cart.items[3].price++;
  }

  static String invoice(List<BigDecimal> values, LocalDate date, Set<String> tags) {
    return date.plusDays(2)
        + " "
        + String.join(",", tags)
        + " "
        + values.stream().reduce(BigDecimal.ZERO, BigDecimal::add).toPlainString();
  }

  static int counter() {
    return ++calls;
  }

  static String ambient() {
    return "I".toLowerCase(Locale.getDefault())
        + TimeZone.getDefault().getID()
        + System.getProperty("example.key");
  }

  static void fail(int price) {
    throw new IllegalArgumentException("negative " + price, new ArithmeticException("invalid"));
  }

  static int read(String marker, byte[] buffer) throws IOException {
    if (!Boolean.getBoolean("recording")) new File(marker).createNewFile();
    if (buffer.length == 0) throw new IOException("empty");
    buffer[0] = 42;
    return 1;
  }

  static int consume(String marker, byte[] buffer) {
    try {
      return read(marker, buffer) + buffer[0];
    } catch (Exception ignored) {
      return -1;
    }
  }

  static int hang() {
    while (true) Thread.onSpinWait();
  }

  record Callback(IntUnaryOperator action) {
    int apply() {
      return action.applyAsInt(2);
    }
  }

  static int hiddenWrite(String marker) {
    try {
      if (!Boolean.getBoolean("recording")) {
        var path = java.nio.file.Path.of(marker);
        try (var output = path.getFileSystem().provider().newOutputStream(path)) {
          output.write(1);
        }
      }
    } catch (IOException | SecurityException ignored) {
      return 1;
    }
    return 1;
  }

  static long clock() {
    return System.nanoTime();
  }

  static long twice() {
    return clock() + clock();
  }

  static int getBytes(InputStream source, byte[] buffer) throws IOException {
    return source.read(buffer);
  }

  static int update(int[] values) {
    values[0]++;
    if (values[0] == 0) throw new IllegalArgumentException("zero");
    return values[0];
  }

  static int price(String item) {
    return item.length();
  }

  static int order(String[] items) {
    int total = 0;
    for (String item : items) total = total * 10 + price(item);
    return total;
  }

  static long digits(int count) {
    long result = 0;
    for (int i = 0; i < count; i++) result = result * 10 + System.nanoTime();
    return result;
  }
}
