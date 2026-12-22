package cz.cuni.mff.d3s.autodebugger.agent.boot;

import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.jar.JarFile;
import org.jspecify.annotations.Nullable;

/** Entry point of the agent jar in all three roles: attached, {@code -javaagent}, and command. */
public final class Launcher {
  private static final String PACKAGE = "cz.cuni.mff.d3s.autodebugger.agent.";

  private static boolean bridgeInstalled;

  private Launcher() {}

  /** Started with the JVM. A broken recorder must not stop the application from starting. */
  public static void premain(@Nullable String arguments, Instrumentation instrumentation) {
    try {
      start("launch", arguments, instrumentation);
    } catch (Throwable failure) {
      System.err.println("[auto-debugger] not recording: " + describe(failure));
    }
  }

  /** The failure and its causes; an initializer error alone says nothing. */
  public static String describe(Throwable failure) {
    StringBuilder text = new StringBuilder(failure.toString());
    Throwable cause = failure.getCause();
    for (int depth = 0; cause != null && depth < 10; depth++) {
      text.append(" caused by ").append(cause);
      cause = cause.getCause();
    }
    return text.toString();
  }

  /** Attached to a running JVM. Throwing here only makes the attach fail. */
  public static void agentmain(@Nullable String arguments, Instrumentation instrumentation)
      throws Throwable {
    start("attach", arguments, instrumentation);
  }

  /** The command-line client, run as {@code java -jar}. */
  public static void main(String[] arguments) throws Throwable {
    ClassLoader loader = new IsolatedLoader(ownJar(), ClassLoader.getSystemClassLoader());
    call(loader, "RecorderMain", "main", new Class<?>[] {String[].class}, (Object) arguments);
  }

  private static synchronized void start(
      String how, @Nullable String arguments, Instrumentation instrumentation) throws Throwable {
    JarFile jar = ownJar();
    if (!bridgeInstalled) {
      instrumentation.appendToBootstrapClassLoaderSearch(jar);
      bridgeInstalled = true;
    }
    call(
        new IsolatedLoader(jar, ClassLoader.getPlatformClassLoader()),
        "target.AgentEntry",
        how,
        new Class<?>[] {String.class, Instrumentation.class},
        arguments == null ? "" : arguments,
        instrumentation);
  }

  private static void call(
      ClassLoader loader, String type, String method, Class<?>[] types, Object... arguments)
      throws Throwable {
    try {
      loader.loadClass(PACKAGE + type).getMethod(method, types).invoke(null, arguments);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      throw cause == null ? e : cause;
    }
  }

  private static JarFile ownJar() throws IOException, URISyntaxException {
    return new JarFile(
        Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI())
            .toFile());
  }
}
