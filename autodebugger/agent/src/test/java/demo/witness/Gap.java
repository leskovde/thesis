package demo.witness;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

/**
 * Starts the recorder and loads classes at the worst moments, which otherwise only happens on a
 * busy machine: right after it asked to hear of new classes, before it has looked at the old ones.
 */
public final class Gap {
  private static final String WRITER = "auto-debugger-writer";
  private static final String UNLISTED = "demo.target.Early$Unlisted";

  private Gap() {}

  /** Arguments: the recorder's jar, a semicolon, and the recorder's arguments. */
  public static void premain(String arguments, Instrumentation real) throws Exception {
    int split = arguments.indexOf(';');
    real.appendToSystemClassLoaderSearch(new JarFile(arguments.substring(0, split)));
    CountDownLatch writerLooked = new CountDownLatch(1);
    InvocationHandler handler =
        (proxy, method, values) -> {
          boolean isWriter = Thread.currentThread().getName().equals(WRITER);
          boolean isStart = method.getName().equals("addTransformer");
          if (isStart) {
            load("demo.target.Early$Base");
          }
          Object result;
          try {
            result = method.invoke(real, values);
          } catch (InvocationTargetException e) {
            throw e.getCause();
          }
          if (isStart) {
            load("demo.target.Early$Late");
            load(UNLISTED);
            // The writer looks four times a second. It must not look at all now, so this ends by
            // the time limit unless the recorder is broken.
            if (writerLooked.await(2, TimeUnit.SECONDS)) {
              System.setProperty("gap.writer", "looked too early");
            }
          } else if (method.getName().equals("getAllLoadedClasses")) {
            if (isWriter) {
              writerLooked.countDown();
            } else {
              return Arrays.stream((Class<?>[]) result)
                  .filter(type -> !type.getName().equals(UNLISTED))
                  .toArray(Class<?>[]::new);
            }
          } else if (method.getName().equals("retransformClasses")
              && isWriter
              && ((Class<?>[]) values[0])[0].getName().equals(UNLISTED)) {
            System.setProperty("gap.caught", "true");
          }
          return result;
        };
    Object slowed =
        Proxy.newProxyInstance(
            Gap.class.getClassLoader(), new Class<?>[] {Instrumentation.class}, handler);
    Class.forName("cz.cuni.mff.d3s.autodebugger.agent.boot.Launcher")
        .getMethod("premain", String.class, Instrumentation.class)
        .invoke(null, arguments.substring(split + 1), slowed);
  }

  private static void load(String name) throws ClassNotFoundException {
    Class.forName(name, true, ClassLoader.getSystemClassLoader());
  }
}
