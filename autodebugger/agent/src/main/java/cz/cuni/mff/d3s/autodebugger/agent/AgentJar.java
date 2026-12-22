package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Launcher;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;

/** Finds the jar that is loaded into the target JVM. */
public final class AgentJar {
  private static final String RESOURCE = "/auto-debugger-agent.jar";

  private AgentJar() {}

  /**
   * The agent jar as a file. The target keeps it open for as long as it runs, so the copy is shared
   * between attaches and named after its contents instead of being deleted afterwards.
   */
  public static Path locate() throws IOException {
    try (InputStream resource = AgentJar.class.getResourceAsStream(RESOURCE)) {
      if (resource == null) {
        // Running from the agent jar itself.
        return Path.of(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      }
      byte[] bytes = resource.readAllBytes();
      String name = HexFormat.of().formatHex(sha256(bytes), 0, 8);
      Path folder =
          Path.of(
              System.getProperty("java.io.tmpdir"),
              "auto-debugger-" + System.getProperty("user.name"));
      Files.createDirectories(folder);
      Path jar = folder.resolve("agent-" + name + ".jar");
      if (!Files.exists(jar) || !Arrays.equals(Files.readAllBytes(jar), bytes)) {
        // Written aside and moved, so that no JVM ever sees half a jar.
        Path fresh = Files.createTempFile(folder, "agent-", ".tmp");
        Files.write(fresh, bytes);
        Files.move(fresh, jar, StandardCopyOption.ATOMIC_MOVE);
      }
      return jar;
    } catch (URISyntaxException e) {
      throw new IOException(e);
    }
  }

  private static byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
