package demo.target;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** The methods under observation, none of which knows about being observed. */
final class Work {
  static final byte[] EMPTY = new byte[0];
  static final List<String> REGISTRY = new ArrayList<>(List.of("first"));
  static int calls;

  private Work() {}

  enum Colour {
    RED,
    GREEN {
      @Override
      int weight() {
        return 2;
      }
    };

    int weight() {
      return 1;
    }
  }

  /** Trips over any recorder that calls application code. */
  static final class Hostile {
    final int id;

    Hostile(int id) {
      this.id = id;
    }

    @Override
    public int hashCode() {
      Main.trap("hashCode");
      return id;
    }

    @Override
    public boolean equals(Object other) {
      Main.trap("equals");
      return other instanceof Hostile h && h.id == id;
    }

    @Override
    public String toString() {
      Main.trap("toString");
      return "Hostile " + id;
    }
  }

  static final class Holder {
    Object self = this;
    Object left;
    Object right;
    Integer boxed;
    Colour colour;
    Class<?> type;
    byte[] sentinel;
    byte[] lookalike;
    Map<String, Integer> map;
    Set<Object> set;
    Hostile hostile;
    List<String> registry;
    String nothing;
  }

  static double mix(
      int seq, long l, double d, float f, char c, byte b, short s, boolean z, String text) {
    return l + d + f + c + b + s + (z ? 1 : 0) + (text == null ? 0 : text.length());
  }

  static long factorial(int seq, int n) {
    return n <= 1 ? 1 : n * factorial(seq, n - 1);
  }

  static Object inspect(int seq, Holder holder, Object again) {
    holder.map.put("added", seq);
    holder.set.remove(holder.hostile);
    holder.sentinel = null;
    return holder.left;
  }

  /** Reads static state of its own class, through a helper, and of another class. */
  static synchronized int statics(int seq) {
    calls++;
    bump(seq);
    return calls + Config.rate;
  }

  private static void bump(int seq) {
    REGISTRY.set(0, "seq" + seq);
  }

  static final class Config {
    static int rate = 100;

    private Config() {}
  }

  // Date is the point here: it reads the clock through a native method inside the JDK.
  @SuppressWarnings("JavaUtilDate")
  static String outside(int seq, Path file) throws Exception {
    return System.currentTimeMillis()
        + " "
        + Elsewhere.nanos()
        + " "
        + Instant.now().getEpochSecond()
        + " "
        + new Date().getTime()
        + " "
        + ThreadLocalRandom.current().nextInt(1000)
        + " "
        + Double.doubleToRawLongBits(Math.random())
        + " "
        + UUID.randomUUID().getLeastSignificantBits()
        + " "
        + Files.readString(file)
        + " "
        + Files.exists(file.resolveSibling("missing"));
  }

  /** A class that no probe mentions. */
  static final class Elsewhere {
    private Elsewhere() {}

    static long nanos() {
      return System.nanoTime();
    }
  }
}
