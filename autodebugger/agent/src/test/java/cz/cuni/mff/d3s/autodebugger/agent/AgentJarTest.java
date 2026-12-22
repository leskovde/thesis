package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AgentJarTest {
  @Test
  void refusesFoldersThatOthersCouldHavePrepared(@TempDir Path dir) throws IOException {
    Path own = dir.resolve("own");
    assertEquals(own, AgentJar.ownFolder(own));
    assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(own));
    assertEquals(own, AgentJar.ownFolder(own), "a folder made earlier is used again");

    Path link = Files.createSymbolicLink(dir.resolve("link"), own);
    assertThrows(IOException.class, () -> AgentJar.ownFolder(link));

    Path file = Files.createFile(dir.resolve("file"));
    assertThrows(IOException.class, () -> AgentJar.ownFolder(file));

    // Belongs to root on every Unix, and only root can write there.
    var foreign = assertThrows(IOException.class, () -> AgentJar.ownFolder(Path.of("/usr")));
    assertTrue(foreign.toString().contains("someone else"), foreign.toString());

    for (String open : new String[] {"rwxrwxr-x", "rwxr-xrwx"}) {
      Files.setPosixFilePermissions(own, PosixFilePermissions.fromString(open));
      assertThrows(IOException.class, () -> AgentJar.ownFolder(own), open);
    }
  }
}
