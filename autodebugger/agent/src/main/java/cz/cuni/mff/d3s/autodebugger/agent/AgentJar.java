package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.agent.boot.Launcher;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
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
          ownFolder(
              Path.of(
                  System.getProperty("java.io.tmpdir"),
                  "auto-debugger-" + System.getProperty("user.name")));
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

  /**
   * Creates the folder, or accepts it only if nobody else could have put a file there. The
   * temporary directory may be shared, the name is easy to guess, and the jar runs inside another
   * program.
   */
  static Path ownFolder(Path folder) throws IOException {
    if (!folder.getFileSystem().supportedFileAttributeViews().contains("posix"))
      return Files.createDirectories(folder);
    var ours = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwxr-xr-x"));
    try {
      Files.createDirectory(folder, ours);
    } catch (FileAlreadyExistsException e) {
      // Checked below, like a folder made just now.
    }
    var found = Files.readAttributes(folder, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    if (!found.isDirectory()
        || found.permissions().contains(PosixFilePermission.GROUP_WRITE)
        || found.permissions().contains(PosixFilePermission.OTHERS_WRITE))
      throw new IOException("Not a private folder, so the agent will not run from it: " + folder);
    // A new file belongs to the user this process really runs as.
    Path probe = Files.createTempFile("auto-debugger-", ".owner");
    try {
      if (!Files.getOwner(probe).equals(found.owner()))
        throw new IOException("The folder for the agent belongs to someone else: " + folder);
    } finally {
      Files.delete(probe);
    }
    return folder;
  }

  private static byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
