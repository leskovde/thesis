package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Bridge;
import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import org.jspecify.annotations.Nullable;

/** Observes what surrounds a call: who made it, and the ambient settings it can read. */
final class Surroundings {
  /**
   * @param target the class that declares the probed method, null if the stack could not be read
   */
  record Position(@Nullable Class<?> target, CallSite caller) {}

  private static final CallSite UNKNOWN = new CallSite("", "", "", -1);

  private static final StackWalker WALKER =
      StackWalker.getInstance(Set.of(StackWalker.Option.RETAIN_CLASS_REFERENCE), 8);

  /** Standard properties worth keeping. Others in these families describe the JVM itself. */
  private static final Set<String> KEPT =
      Set.of(
          "file.encoding",
          "file.separator",
          "java.io.tmpdir",
          "java.version",
          "line.separator",
          "os.name",
          "path.separator",
          "user.country",
          "user.dir",
          "user.home",
          "user.language",
          "user.name",
          "user.timezone");

  private static final List<String> JVM_FAMILIES =
      List.of(
          "apple.",
          "awt.",
          "file.",
          "ftp.",
          "gopherProxySet",
          "http.",
          "https.",
          "java.",
          "jdk.",
          "line.",
          "native.",
          "os.",
          "path.",
          "socksNonProxyHosts",
          "stderr.",
          "stdout.",
          "sun.",
          "user.");

  private record Cached(long fingerprint, Locale locale, String zone, Ambient ambient) {}

  private volatile @Nullable Cached cached;

  /** Must be called from recorder code that the probed method called through the bridge. */
  static Position position() {
    return WALKER.walk(frames -> position(frames.iterator()));
  }

  private static Position position(Iterator<StackWalker.StackFrame> frames) {
    while (frames.hasNext()) {
      Class<?> type = frames.next().getDeclaringClass();
      if (type != Bridge.class && type.getClassLoader() != Surroundings.class.getClassLoader()) {
        return new Position(type, frames.hasNext() ? site(frames.next()) : UNKNOWN);
      }
    }
    return new Position(null, UNKNOWN);
  }

  /** Whether a constructor of the class is running on this thread. */
  static boolean isConstructing(Class<?> type) {
    return WALKER.walk(
        frames ->
            frames.anyMatch(
                frame ->
                    frame.getDeclaringClass() == type && frame.getMethodName().equals("<init>")));
  }

  private static CallSite site(StackWalker.StackFrame frame) {
    String file = frame.getFileName();
    return new CallSite(
        frame.getClassName(),
        frame.getMethodName(),
        file == null ? "" : file,
        frame.getLineNumber());
  }

  /** Whether the properties can be read without running application code. */
  static boolean hasPlainProperties() {
    return System.getProperties().getClass() == Properties.class;
  }

  /** The current settings. Usually nothing changed, and the previous value is returned. */
  Ambient ambient() {
    Locale locale = Locale.getDefault();
    String zone = TimeZone.getDefault().getID();
    Properties properties = hasPlainProperties() ? System.getProperties() : new Properties();
    long fingerprint = fingerprint(properties);
    Cached last = cached;
    if (last != null
        && last.fingerprint == fingerprint
        && last.locale.equals(locale)
        && last.zone.equals(zone)) {
      return last.ambient;
    }
    Ambient ambient = new Ambient(locale.toLanguageTag(), zone, selected(properties));
    cached = new Cached(fingerprint, locale, zone, ambient);
    return ambient;
  }

  /** Changes whenever a property is set to another object, which is all that a change can be. */
  private static long fingerprint(Properties properties) {
    long[] sum = {properties.size()};
    properties.forEach(
        (key, value) -> {
          long pair = ((long) System.identityHashCode(key) << 32) ^ System.identityHashCode(value);
          sum[0] += (pair ^ (pair >>> 29)) * 0xbf58476d1ce4e5b9L;
        });
    return sum[0];
  }

  private static Map<String, String> selected(Properties properties) {
    Map<String, String> selected = new HashMap<>();
    properties.forEach(
        (key, value) -> {
          if (key instanceof String name && value instanceof String text && isKept(name)) {
            selected.put(name, text);
          }
        });
    return selected;
  }

  private static boolean isKept(String name) {
    return KEPT.contains(name) || JVM_FAMILIES.stream().noneMatch(name::startsWith);
  }
}
