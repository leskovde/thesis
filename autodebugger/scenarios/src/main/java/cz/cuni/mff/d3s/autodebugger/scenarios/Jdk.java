package cz.cuni.mff.d3s.autodebugger.scenarios;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * A JDK to run targets on. Taken from the environment variable {@code SCENARIOS_JDK<version>_HOME},
 * otherwise from the newest matching version under {@code ~/.jenv/versions}.
 */
public record Jdk(int version, Path home) {
  public static Jdk of(int version) {
    String configured = System.getenv("SCENARIOS_JDK" + version + "_HOME");
    if (configured != null) {
      return new Jdk(version, Path.of(configured));
    }
    Path versions = Path.of(System.getProperty("user.home"), ".jenv", "versions");
    try (Stream<Path> homes = Files.list(versions)) {
      return new Jdk(
          version,
          homes
              .filter(home -> home.toString().matches(".*/" + version + "\\.\\d+\\.\\d+"))
              .max(Path::compareTo)
              .orElseThrow(() -> new IllegalStateException("no JDK " + version + " found")));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  Path java() {
    return home.resolve("bin").resolve("java");
  }
}
