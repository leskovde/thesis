package demo.target;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Runs each unusual case once per {@code run} on standard input. */
// The questionable code is the point: a recorder has to cope with programs as they are.
@SuppressWarnings({
  "IdentityHashMapUsage",
  "ImmutableEnumChecker",
  "InfiniteRecursion",
  "JdkObsolete",
  "ReturnValueIgnored"
})
public final class Oddities {
  private Oddities() {}

  record Point(int x, Point next) {}

  enum Switch {
    ONLY;

    int position;
  }

  static final class Bag extends HashMap<String, Integer> {
    Bag(int capacity) {
      super(capacity);
    }
  }

  static final class Things {
    Map<String, Integer> linked = new LinkedHashMap<>(Map.of("a", 1));
    Map<String, Integer> tree = new TreeMap<>(Map.of("b", 2));
    Map<String, Integer> concurrent = new ConcurrentHashMap<>(Map.of("c", 3));
    Map<Object, Integer> identity = new IdentityHashMap<>(Map.of("d", 4));
    Map<String, Integer> old = new Hashtable<>(Map.of("e", 5));
    Map<String, Integer> fixed = Map.of("f", 6, "g", 7);
    Set<String> fixedSet = Set.of("h", "i", "j");
    List<Integer> empty = Collections.emptyList();
    Point point = new Point(1, new Point(2, null));
    char[] chars = {'x', '\ud800'};
    long[][] nested = {{1, 2}, null, {3}};
    float nan = Float.intBitsToFloat(0x7fc00001);
  }

  static final class Unsaveable {
    Runnable lambda = this::hashCode;
    Thread thread = Thread.currentThread();
    Switch mutable = Switch.ONLY;
    Bag bag = new Bag(4);
  }

  static final class Link {
    Link next;
  }

  static void things(Things things) {}

  static void unsaveable(Unsaveable things) {}

  static int deep(Link chain) {
    int length = 0;
    for (Link at = chain; at != null; at = at.next) {
      length++;
    }
    return length;
  }

  /** Its superclass is a JDK class, whose constructor the recorder does not watch. */
  static void badBag() {
    try {
      new Bag(-1);
    } catch (IllegalArgumentException expected) {
      after(1);
    }
  }

  static int after(int x) {
    return x + 1;
  }

  static void failing() {
    throw new IllegalStateException("outer", new IllegalArgumentException("inner"));
  }

  /** The JDK calls back into the application while it is writing the file. */
  static void callback(Path file) throws Exception {
    Iterable<String> lines = () -> List.of("" + line()).iterator();
    Files.write(file, lines);
    line();
  }

  static int huge(byte[] bytes) {
    return bytes.length;
  }

  static long line() {
    return System.nanoTime();
  }

  static long reference() {
    LongSupplier clock = System::nanoTime;
    return clock.getAsLong();
  }

  static void hang(ServerSocket server) throws Exception {
    server.accept().close();
  }

  static int loopsAtOnce(int n) {
    do {
      n--;
    } while (n > 0);
    return n;
  }

  static int overflow(int depth) {
    return overflow(depth + 1) + 1;
  }

  /** Not loaded before the first {@code run}. */
  static class LateParent {
    LateParent(int x) {
      if (x < 0) {
        throw new IllegalArgumentException("late " + x);
      }
    }
  }

  static final class Late extends LateParent {
    final int doubled;

    Late(int x) {
      super(x);
      doubled = 2 * x;
    }
  }

  public static void main(String[] args) throws Exception {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    System.out.println("ready");
    while ("run".equals(input.readLine())) {
      run(server, Path.of(args[0]));
      System.out.println("done " + foreignLibrary());
    }
  }

  private static void run(ServerSocket server, Path folder) throws Exception {
    things(new Things());
    unsaveable(new Unsaveable());
    Link chain = null;
    for (int i = 0; i < 5_000; i++) {
      Link link = new Link();
      link.next = chain;
      chain = link;
    }
    deep(chain);
    badBag();
    try {
      failing();
    } catch (IllegalStateException expected) {
      after(2);
    }
    reference();
    huge(new byte[600_000]);
    callback(folder.resolve("lines.txt"));
    loopsAtOnce(3);
    try {
      overflow(0);
    } catch (StackOverflowError expected) {
      after(3);
    }
    after(new Late(4).doubled);
    try {
      new Late(-1);
    } catch (IllegalArgumentException expected) {
      after(5);
    }
    Thread hanging =
        new Thread(
            () -> {
              try {
                hang(server);
              } catch (Exception e) {
                throw new IllegalStateException(e);
              }
            },
            "hanging");
    hanging.setDaemon(true);
    hanging.start();
    while (!isAccepting(hanging)) {
      Thread.onSpinWait();
    }
  }

  private static boolean isAccepting(Thread thread) {
    for (StackTraceElement frame : thread.getStackTrace()) {
      if (frame.getMethodName().equals("implAccept")) {
        return true;
      }
    }
    return false;
  }

  /** The application may bring a Byte Buddy of its own. */
  private static String foreignLibrary() {
    try {
      return Class.forName("net.bytebuddy.jar.asm.ClassReader")
          .getField("ORIGIN")
          .get(null)
          .toString();
    } catch (ReflectiveOperationException e) {
      return e.toString();
    }
  }
}
