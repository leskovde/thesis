package demo.target;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ThreadLocalRandom;

/** Passes objects around that the JDK shares between all programs of a JVM. */
public final class Shared {
  private Shared() {}

  static void hold(String name, Object object) {}

  public static void main(String[] args) throws Exception {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    System.out.println("ready");
    while (input.readLine() != null) {
      hold("common pool", ForkJoinPool.commonPool());
      hold("in", System.in);
      hold("out", System.out);
      hold("err", System.err);
      hold("runtime", Runtime.getRuntime());
      hold("files", FileSystems.getDefault());
      hold("random", ThreadLocalRandom.current());
      PrintStream out = System.out;
      PrintStream err = System.err;
      System.setOut(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
      System.setErr(new PrintStream(new Tee(err), true, StandardCharsets.UTF_8));
      hold("replaced out", System.out);
      hold("wrapped err", System.err);
      System.setOut(out);
      System.setErr(err);
      System.out.println("done");
    }
  }

  /** An application class on the way to the console, which could keep or change the text. */
  private static final class Tee extends FilterOutputStream {
    Tee(PrintStream to) {
      super(to);
    }
  }
}
