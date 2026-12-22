package org.example.support;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;

/**
 * The independent record of what happened: calls of chosen methods, written by the callers, and
 * complaints, written by the simulated users.
 */
public final class Journal implements AutoCloseable {
  /** A chosen method, resolved once. */
  public record Target(String className, String name, String descriptor) {
    public static Target of(Class<?> type, String name, Class<?>... parameters) {
      try {
        Method method = type.getMethod(name, parameters);
        return new Target(
            method.getDeclaringClass().getName(),
            name,
            MethodType.methodType(method.getReturnType(), parameters).toMethodDescriptorString());
      } catch (NoSuchMethodException e) {
        throw new IllegalArgumentException(e);
      }
    }
  }

  /** The body of a chosen method. */
  @FunctionalInterface
  public interface Call<T extends @Nullable Object, E extends Exception> {
    T run() throws E;
  }

  /** The body of a chosen method without a result. */
  @FunctionalInterface
  public interface Action<E extends Exception> {
    void run() throws E;
  }

  private final BufferedWriter calls;
  private final BufferedWriter complaints;
  private final AtomicLong sequence = new AtomicLong();

  public Journal(Path directory) {
    try {
      calls = Files.newBufferedWriter(directory.resolve("calls.tsv"), StandardCharsets.UTF_8);
      complaints =
          Files.newBufferedWriter(directory.resolve("complaints.tsv"), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Runs the call and logs its arguments before and after, its outcome and its thread. */
  public <T extends @Nullable Object, E extends Exception> T call(
      Target target, Call<T, E> call, @Nullable Object... arguments) throws E {
    long number = sequence.incrementAndGet();
    String before = Text.of(Arrays.asList(arguments));
    String outcome = "threw";
    try {
      T result = call.run();
      outcome = target.descriptor().endsWith(")V") ? "returned" : "returned " + Text.of(result);
      return result;
    } catch (Throwable thrown) {
      outcome = Text.thrown(thrown);
      throw thrown;
    } finally {
      Thread thread = Thread.currentThread();
      write(
          calls,
          Long.toString(number),
          thread.getName(),
          Long.toString(thread.getId()),
          target.className(),
          target.name(),
          target.descriptor(),
          before,
          Text.of(Arrays.asList(arguments)),
          outcome);
    }
  }

  /** {@link #call} for a {@code void} method. */
  public <E extends Exception> void run(
      Target target, Action<E> action, @Nullable Object... arguments) throws E {
    call(
        target,
        () -> {
          action.run();
          return Boolean.TRUE; // not logged: the descriptor says void
        },
        arguments);
  }

  /** A user noticed something wrong. */
  public void complain(String kind, String detail) {
    write(complaints, kind, detail.replace('\t', ' ').replace('\n', ' '));
  }

  /** Makes everything logged so far visible to readers of the files. */
  public synchronized void flush() {
    try {
      calls.flush();
      complaints.flush();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public synchronized void close() {
    try (calls;
        complaints) {
      flush();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private synchronized void write(BufferedWriter writer, String... fields) {
    try {
      writer.write(String.join("\t", fields));
      writer.write('\n');
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
