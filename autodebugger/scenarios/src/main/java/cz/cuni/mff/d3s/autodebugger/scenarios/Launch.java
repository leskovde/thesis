package cz.cuni.mff.d3s.autodebugger.scenarios;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * How to start a target: {@code try (var target = Launch.of(SHOP, BUGGY).start()) {..}}.
 *
 * @param jvmOptions extra options, e.g. to load an agent at startup
 */
public record Launch(
    Scenario scenario, Variant variant, Jdk jdk, long seed, List<String> jvmOptions) {
  public Launch {
    jvmOptions = List.copyOf(jvmOptions);
  }

  public static Launch of(Scenario scenario, Variant variant) {
    return new Launch(scenario, variant, Jdk.of(21), 1, List.of());
  }

  public Launch on(Jdk other) {
    return new Launch(scenario, variant, other, seed, jvmOptions);
  }

  public Launch seeded(long other) {
    return new Launch(scenario, variant, jdk, other, jvmOptions);
  }

  public Launch withJvmOptions(String... options) {
    return new Launch(scenario, variant, jdk, seed, List.of(options));
  }

  /** The class path of this version of the application. */
  public List<Path> classPath() {
    Properties paths = new Properties();
    try (InputStream resource =
        Launch.class.getResourceAsStream("/scenario-classpaths.properties")) {
      if (resource == null) {
        throw new IllegalStateException("the scenarios module was not built by Gradle");
      }
      paths.load(resource);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return RunningTarget.split(paths.getProperty(variant.key()));
  }

  /** Starts the JVM and returns when the application is serving. */
  public RunningTarget start() {
    List<Path> classPath = classPath();
    try {
      Path directory = Files.createTempDirectory("scenario-" + scenario.id() + "-");
      List<String> command = new ArrayList<>();
      command.add(jdk.java().toString());
      // The server's surroundings are part of the scenarios, not of the developer's machine.
      command.add("-Duser.timezone=UTC");
      command.add("-Duser.language=en");
      command.add("-Duser.country=US");
      command.add("-Xmx192m");
      command.add("-XX:TieredStopAtLevel=1");
      command.addAll(jvmOptions);
      command.add("-cp");
      command.add(
          String.join(java.io.File.pathSeparator, classPath.stream().map(Path::toString).toList()));
      command.add("org.example.support.Launcher");
      command.add(scenario.id());
      command.add(Long.toString(seed));
      command.add(directory.toString());
      Process process =
          new ProcessBuilder(command)
              .redirectError(directory.resolve("target.log").toFile())
              .start();
      RunningTarget target = new RunningTarget(process, directory, classPath);
      try {
        target.awaitReady();
      } catch (RuntimeException e) {
        target.close();
        throw e;
      }
      return target;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
