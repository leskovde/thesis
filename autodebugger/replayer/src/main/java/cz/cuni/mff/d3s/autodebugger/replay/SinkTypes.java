package cz.cuni.mff.d3s.autodebugger.replay;

import java.io.*;
import java.util.Locale;
import java.util.Objects;

/**
 * The classes of the stand-ins. Each overrides every method that would reach the stream below or
 * tell something about it. The rest of the JDK's code in them only calls these.
 */
final class SinkTypes {
  private SinkTypes() {}

  static Object make(String recorded, Sinks.Sink sink) {
    return switch (recorded) {
      case "java.io.BufferedWriter" -> new Buffered(sink);
      case "java.io.OutputStreamWriter", "java.io.FileWriter" -> new Encoder(sink);
      case "java.io.PrintWriter" -> new Printer(sink);
      case "java.io.PrintStream" -> new PrintBytes(sink);
      case "java.io.BufferedOutputStream" -> new BufferedBytes(sink);
      default -> new Bytes(sink);
    };
  }

  private static String part(String text, int from, int length) {
    return text.substring(from, Math.addExact(from, length));
  }

  private static String part(char[] text, int from, int length) {
    Objects.checkFromIndexSize(from, length, text.length);
    return new String(text, from, length);
  }

  static final class Buffered extends BufferedWriter {
    private final Sinks.Sink sink;

    Buffered(Sinks.Sink sink) {
      super(Writer.nullWriter(), 1);
      this.sink = sink;
    }

    @Override
    public void write(int c) {
      sink.text(String.valueOf((char) c));
    }

    @Override
    public void write(char[] text, int from, int length) {
      sink.text(part(text, from, length));
    }

    @Override
    public void write(String text, int from, int length) {
      // As documented there.
      if (length > 0) sink.text(part(text, from, length));
    }

    @Override
    public void flush() {
      sink.flush();
    }

    @Override
    public void close() {
      throw sink.refuse("close");
    }

    @Override
    public int hashCode() {
      throw sink.refuse("hashCode");
    }

    @Override
    public boolean equals(Object other) {
      throw sink.refuse("equals");
    }

    @Override
    public String toString() {
      throw sink.refuse("toString");
    }
  }

  static final class Encoder extends OutputStreamWriter {
    private final Sinks.Sink sink;

    Encoder(Sinks.Sink sink) {
      super(OutputStream.nullOutputStream(), java.nio.charset.StandardCharsets.UTF_8);
      this.sink = sink;
    }

    @Override
    public void write(int c) {
      sink.text(String.valueOf((char) c));
    }

    @Override
    public void write(char[] text, int from, int length) {
      sink.text(part(text, from, length));
    }

    @Override
    public void write(String text, int from, int length) {
      sink.text(part(text, from, length));
    }

    @Override
    public Writer append(CharSequence text) throws IOException {
      write(String.valueOf(text));
      return this;
    }

    @Override
    public Writer append(CharSequence text, int start, int end) throws IOException {
      return append((text == null ? "null" : text).subSequence(start, end));
    }

    @Override
    public String getEncoding() {
      throw sink.refuse("its character set");
    }

    @Override
    public void flush() {
      sink.flush();
    }

    @Override
    public void close() {
      throw sink.refuse("close");
    }

    @Override
    public int hashCode() {
      throw sink.refuse("hashCode");
    }

    @Override
    public boolean equals(Object other) {
      throw sink.refuse("equals");
    }

    @Override
    public String toString() {
      throw sink.refuse("toString");
    }
  }

  static final class Printer extends PrintWriter {
    private final Sinks.Sink sink;

    Printer(Sinks.Sink sink) {
      super(Writer.nullWriter());
      this.sink = sink;
    }

    @Override
    public void write(int c) {
      sink.text(String.valueOf((char) c));
    }

    @Override
    public void write(char[] text, int from, int length) {
      sink.text(part(text, from, length));
    }

    @Override
    public void write(String text, int from, int length) {
      sink.text(part(text, from, length));
    }

    @Override
    public void println() {
      sink.text(System.lineSeparator());
    }

    @Override
    public PrintWriter format(String format, Object... arguments) {
      return format(Locale.getDefault(Locale.Category.FORMAT), format, arguments);
    }

    // The JDK keeps a formatter, which would hide a change of the default locale from us.
    @Override
    public PrintWriter format(Locale locale, String format, Object... arguments) {
      write(String.format(locale, format, arguments));
      return this;
    }

    @Override
    public boolean checkError() {
      throw sink.refuse("errors");
    }

    @Override
    public void flush() {
      sink.flush();
    }

    @Override
    public void close() {
      throw sink.refuse("close");
    }

    @Override
    public int hashCode() {
      throw sink.refuse("hashCode");
    }

    @Override
    public boolean equals(Object other) {
      throw sink.refuse("equals");
    }

    @Override
    public String toString() {
      throw sink.refuse("toString");
    }
  }

  /** Its text stays text: nobody recorded the character set that it is written in. */
  static final class PrintBytes extends PrintStream {
    private final Sinks.Sink sink;

    PrintBytes(Sinks.Sink sink) {
      super(OutputStream.nullOutputStream());
      this.sink = sink;
    }

    @Override
    public void write(int b) {
      sink.bytes(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int from, int length) {
      sink.bytes(bytes, from, length);
    }

    @Override
    public void write(byte[] bytes) {
      sink.bytes(bytes, 0, bytes.length);
    }

    @Override
    public void writeBytes(byte[] bytes) {
      sink.bytes(bytes, 0, bytes.length);
    }

    @Override
    public void print(boolean value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(char value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(int value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(long value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(float value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(double value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(char[] value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(String value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void print(Object value) {
      sink.text(String.valueOf(value));
    }

    @Override
    public void println() {
      sink.text(System.lineSeparator());
    }

    @Override
    public void println(boolean value) {
      print(value);
      println();
    }

    @Override
    public void println(char value) {
      print(value);
      println();
    }

    @Override
    public void println(int value) {
      print(value);
      println();
    }

    @Override
    public void println(long value) {
      print(value);
      println();
    }

    @Override
    public void println(float value) {
      print(value);
      println();
    }

    @Override
    public void println(double value) {
      print(value);
      println();
    }

    @Override
    public void println(char[] value) {
      print(value);
      println();
    }

    @Override
    public void println(String value) {
      print(value);
      println();
    }

    @Override
    public void println(Object value) {
      print(value);
      println();
    }

    @Override
    public PrintStream format(String format, Object... arguments) {
      return format(Locale.getDefault(Locale.Category.FORMAT), format, arguments);
    }

    @Override
    public PrintStream format(Locale locale, String format, Object... arguments) {
      print(String.format(locale, format, arguments));
      return this;
    }

    /** Overrides the method of JDK 18. */
    // Only code compiled against PrintStream calls it.
    @SuppressWarnings("DoNotCallSuggester")
    public java.nio.charset.Charset charset() {
      throw sink.refuse("its character set");
    }

    @Override
    public boolean checkError() {
      throw sink.refuse("errors");
    }

    @Override
    public void flush() {
      sink.flush();
    }

    @Override
    public void close() {
      throw sink.refuse("close");
    }

    @Override
    public int hashCode() {
      throw sink.refuse("hashCode");
    }

    @Override
    public boolean equals(Object other) {
      throw sink.refuse("equals");
    }

    @Override
    public String toString() {
      throw sink.refuse("toString");
    }
  }

  static final class BufferedBytes extends BufferedOutputStream {
    private final Sinks.Sink sink;

    BufferedBytes(Sinks.Sink sink) {
      super(OutputStream.nullOutputStream(), 1);
      this.sink = sink;
    }

    @Override
    public synchronized void write(int b) {
      sink.bytes(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public synchronized void write(byte[] bytes, int from, int length) {
      sink.bytes(bytes, from, length);
    }

    @Override
    public synchronized void flush() {
      sink.flush();
    }

    @Override
    public void close() {
      throw sink.refuse("close");
    }

    @Override
    public int hashCode() {
      throw sink.refuse("hashCode");
    }

    @Override
    public boolean equals(Object other) {
      throw sink.refuse("equals");
    }

    @Override
    public String toString() {
      throw sink.refuse("toString");
    }
  }

  static final class Bytes extends OutputStream {
    private final Sinks.Sink sink;

    Bytes(Sinks.Sink sink) {
      this.sink = sink;
    }

    @Override
    public void write(int b) {
      sink.bytes(new byte[] {(byte) b}, 0, 1);
    }

    @Override
    public void write(byte[] bytes, int from, int length) {
      sink.bytes(bytes, from, length);
    }

    /** These streams have no buffer, so this does nothing. */
    @Override
    public void flush() {}

    @Override
    public void close() {
      throw sink.refuse("close");
    }

    @Override
    public int hashCode() {
      throw sink.refuse("hashCode");
    }

    @Override
    public boolean equals(Object other) {
      throw sink.refuse("equals");
    }

    @Override
    public String toString() {
      throw sink.refuse("toString");
    }
  }
}
