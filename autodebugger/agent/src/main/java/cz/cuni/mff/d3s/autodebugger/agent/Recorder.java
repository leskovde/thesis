package cz.cuni.mff.d3s.autodebugger.agent;

import com.sun.tools.attach.AgentInitializationException;
import com.sun.tools.attach.AgentLoadException;
import com.sun.tools.attach.AttachNotSupportedException;
import com.sun.tools.attach.VirtualMachine;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.security.SecureRandom;

/** Attaches the recorder to JVMs that are already running, on this machine, as this user. */
public final class Recorder {
  private static final int OLDEST_JAVA = 17;
  private static final int CONNECT_MILLIS = 30_000;

  private Recorder() {}

  /**
   * Starts recording in the JVM with the given process id. On failure the target is left as it was.
   * If this process ends or drops the session, the target detaches by itself.
   */
  public static RecordingSession attach(long pid, RecorderConfig config) throws IOException {
    Path jar = AgentJar.locate();
    String token = new BigInteger(128, new SecureRandom()).toString(16);
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      server.setSoTimeout(CONNECT_MILLIS);
      load(pid, jar, server.getLocalPort() + ":" + token);
      Socket socket = server.accept();
      try {
        return new RecordingSession(socket, token, config);
      } catch (IOException | RuntimeException e) {
        socket.close();
        throw e;
      }
    }
  }

  private static void load(long pid, Path jar, String arguments) throws IOException {
    VirtualMachine target;
    try {
      target = VirtualMachine.attach(Long.toString(pid));
    } catch (AttachNotSupportedException e) {
      throw new IOException("process " + pid + " does not accept attaching", e);
    }
    try {
      String version = target.getSystemProperties().getProperty("java.specification.version");
      if (major(version) < OLDEST_JAVA) {
        throw new IOException(
            "process " + pid + " runs Java " + version + ", the recorder needs " + OLDEST_JAVA);
      }
      target.loadAgent(jar.toString(), arguments);
    } catch (AgentLoadException | AgentInitializationException e) {
      throw new IOException("the target refused the recorder: " + e.getMessage(), e);
    } finally {
      target.detach();
    }
  }

  private static int major(String version) {
    return Integer.parseInt(version.startsWith("1.") ? version.substring(2) : version);
  }
}
