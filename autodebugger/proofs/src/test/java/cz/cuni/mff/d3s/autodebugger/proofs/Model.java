package cz.cuni.mff.d3s.autodebugger.proofs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** Runs the proven model, compiled to JavaScript. */
public final class Model {
  private Model() {}

  public static void require() {
    assumeTrue(
        System.getProperty("models") != null,
        "Bend is not installed: Java was NOT compared with the model");
  }

  /** One line of output for each line of input. */
  public static List<String> run(String model, String runner, List<String> lines, Path directory)
      throws IOException, InterruptedException {
    Path input = directory.resolve("input.txt");
    Path output = directory.resolve("output.txt");
    Path log = directory.resolve("log.txt");
    Files.write(input, lines);
    Process process =
        new ProcessBuilder(
                javaScript(),
                Path.of(System.getProperty("runners"), runner + ".mjs").toString(),
                Path.of(System.getProperty("models"), model + ".mjs").toString(),
                input.toString(),
                output.toString())
            .redirectErrorStream(true)
            .redirectOutput(log.toFile())
            .start();
    if (!process.waitFor(2, TimeUnit.MINUTES)) {
      process.destroyForcibly();
      throw new AssertionError("the model did not finish");
    }
    assertEquals(0, process.exitValue(), Files.readString(log));
    return Files.readAllLines(output);
  }

  /** Bend is present, so a missing JavaScript runtime is an error, not a reason to skip. */
  private static String javaScript() {
    return Stream.of("node", "bun")
        .flatMap(
            name ->
                Stream.concat(
                        Stream.of(System.getenv("PATH").split(File.pathSeparator, -1)),
                        Stream.of(
                            "/opt/homebrew/bin", System.getProperty("user.home") + "/.bun/bin"))
                    .map(folder -> Path.of(folder, name)))
        .filter(Files::isExecutable)
        .findFirst()
        .orElseThrow(() -> new AssertionError("neither node nor bun is installed"))
        .toString();
  }
}
