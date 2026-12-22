package demo.witness;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.List;

/** An independent agent that saves the bytecode which the JVM currently uses for some classes. */
public final class Witness {
  private Witness() {}

  /** Arguments: output folder, then class names, separated by commas. */
  public static void agentmain(String arguments, Instrumentation instrumentation) throws Exception {
    List<String> parts = Arrays.asList(arguments.split(",", -1));
    Path folder = Path.of(parts.get(0));
    ClassFileTransformer look =
        new ClassFileTransformer() {
          @Override
          public byte[] transform(
              ClassLoader loader,
              String name,
              Class<?> type,
              ProtectionDomain domain,
              byte[] bytes) {
            String wanted = name.replace('/', '.');
            if (parts.contains(wanted)) {
              try {
                Files.write(folder.resolve(wanted), bytes);
              } catch (IOException e) {
                throw new UncheckedIOException(e);
              }
            }
            return null;
          }
        };
    instrumentation.addTransformer(look, true);
    for (Class<?> type : instrumentation.getAllLoadedClasses()) {
      if (parts.contains(type.getName())) {
        instrumentation.retransformClasses(type);
      }
    }
    instrumentation.removeTransformer(look);
  }
}
