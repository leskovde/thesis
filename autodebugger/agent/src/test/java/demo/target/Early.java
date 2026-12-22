package demo.target;

import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverPropertyInfo;
import java.util.Properties;
import java.util.concurrent.locks.LockSupport;
import java.util.logging.Logger;

/** Its classes are loaded by {@code demo.witness.Gap} in the middle of starting a recording. */
public final class Early {
  private Early() {}

  /** Loaded before the recorder hears of new classes. */
  public static class Base implements Driver {
    @Override
    public Connection connect(String url, Properties info) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean acceptsURL(String url) {
      return false;
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
      return new DriverPropertyInfo[0];
    }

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
    public Logger getParentLogger() {
      return Logger.getGlobal();
    }
  }

  /** Loaded while the recorder does not know yet that its superclass is a driver. */
  public static final class Late extends Base {
    @Override
    public int getMajorVersion() {
      return 2;
    }
  }

  /** Loaded, but not listed as loaded, when the probe is requested. */
  public static final class Unlisted {
    static int tick(int n) {
      return n + 1;
    }
  }

  static int version() {
    return new Late().getMajorVersion();
  }

  public static void main(String[] args) {
    version();
    // Until Gap has seen the recorder catch up; the limit is for a recorder that never does.
    for (int n = 0; n < 20_000 && !Boolean.getBoolean("gap.caught"); n++) {
      Unlisted.tick(n);
      LockSupport.parkNanos(1_000_000);
    }
    System.out.println("writer " + System.getProperty("gap.writer", "waited"));
    for (int n = 0; n < 1_000; n++) {
      Unlisted.tick(n);
      LockSupport.parkNanos(1_000_000);
    }
  }
}
