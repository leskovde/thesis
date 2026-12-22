package cz.cuni.mff.d3s.autodebugger.replay;

import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;

final class JdkProgram {
  private JdkProgram() {}

  static boolean recording;

  // The legacy zero-argument constructor is the subject of this replay test.
  @SuppressWarnings("JavaUtilDate")
  static long date() {
    return new java.util.Date().getTime();
  }

  static long subclass() {
    return new DateForTest().getTime();
  }

  static Random generator() {
    return new Random();
  }

  static long random() {
    return new Random().nextLong();
  }

  static long instant() {
    return Instant.now().toEpochMilli();
  }

  static long utc() {
    return LocalDate.now(ZoneOffset.UTC).toEpochDay();
  }

  // The test sets the child default zone explicitly and exercises the no-argument factory.
  @SuppressWarnings("JavaTimeDefaultTimeZone")
  static long local() {
    return LocalDate.now().toEpochDay();
  }

  static long explicit() {
    return ZonedDateTime.now(Clock.systemUTC()).getYear();
  }

  static long fixed() {
    return LocalDate.now(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)).toEpochDay();
  }

  static long systemClock() {
    return Clock.systemUTC().millis();
  }

  static long direct() {
    return System.currentTimeMillis();
  }

  static String environment() {
    return System.getenv("AUTODEBUGGER_TEST_KEY");
  }

  static boolean exists(String path) {
    return Files.exists(Path.of(path));
  }

  static int inherited() {
    return new ProbeDriver().getMajorVersion();
  }

  static int inMemory() throws IOException {
    InputStream stream = new ByteArrayInputStream(new byte[] {42});
    return stream.read();
  }

  static int file(String path, int mode) {
    if (recording) return -1;
    try {
      if (mode == 0) {
        try (var input = new FileInputStream(path)) {
          return input.read();
        }
      }
      if (mode == 1) {
        try (var input = new FileInputStream(new File(path))) {
          return input.read();
        }
      }
      try (var output = new FileOutputStream(path)) {
        output.write(1);
        return 1;
      }
    } catch (IOException | RuntimeException ignored) {
      return -1;
    }
  }

  // Exercises the same transformation on an uninitialized super receiver.
  static final class DateForTest extends java.util.Date {}

  static final class ProbeDriver implements Driver {
    @Override
    public int getMajorVersion() {
      return 1;
    }

    @Override
    public int getMinorVersion() {
      return 0;
    }

    @Override
    public boolean jdbcCompliant() {
      return false;
    }

    @Override
    public boolean acceptsURL(String url) {
      return false;
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties p) {
      return new DriverPropertyInfo[0];
    }

    @Override
    public Connection connect(String url, Properties p) throws SQLException {
      throw new SQLException();
    }

    @Override
    public java.util.logging.Logger getParentLogger() throws SQLFeatureNotSupportedException {
      throw new SQLFeatureNotSupportedException();
    }
  }
}
