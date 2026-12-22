package cz.cuni.mff.d3s.autodebugger.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import picocli.CommandLine.Option;

/** The trusted judgement of what a call did. At most one can be given. */
final class Judging {
  @Option(
      names = "--fixed-classpath",
      description = "A call goes right if this version of the program does the same")
  String fixed = "";

  @Option(
      names = "--property",
      description = "A call goes right if this trusted 'Class#method(descriptor)Z' returns true")
  String property = "";

  @Option(names = "--property-classpath", description = "Where to find the property's class")
  String propertyPath = "";

  boolean isGiven() throws IOException {
    if (!fixed.isEmpty() && !property.isEmpty())
      throw new IllegalArgumentException("Choose --fixed-classpath or --property");
    if (property.isEmpty() != propertyPath.isEmpty())
      throw new IllegalArgumentException("--property and --property-classpath go together");
    return !fixed.isEmpty() || !property.isEmpty();
  }

  List<Path> propertyFiles() throws IOException {
    return Main.Execution.files(propertyPath);
  }
}
