package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.List;

/** A recording in progress in another JVM. Requests return once they have taken effect. */
public final class RecordingSession implements AutoCloseable {
  private final Socket socket;
  private final DataInputStream in;
  private final DataOutputStream out;
  private final ProbeReport started;

  RecordingSession(Socket socket, String token, RecorderConfig config) throws IOException {
    this.socket = socket;
    this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
    this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    if (!in.readUTF().equals(token)) {
      throw new IOException("unexpected process on the control connection");
    }
    out.writeUTF(Wire.START);
    Wire.writeConfig(out, config);
    awaitOk();
    this.started = Wire.readReport(in);
  }

  /** What became of the probes in the configuration. */
  public ProbeReport started() {
    return started;
  }

  /** Every call that begins after this returns is recorded or counted. */
  public synchronized ProbeReport install(List<MethodPattern> patterns) throws IOException {
    out.writeUTF(Wire.INSTALL);
    Wire.writePatterns(out, patterns);
    awaitOk();
    return Wire.readReport(in);
  }

  /**
   * Adds static fields to the state before and after every matching call that begins after this
   * returns, until the session ends. They apply to probes installed later as well. A field that
   * does not exist or belongs to the JDK is refused, and then none of the list is added.
   *
   * @return those whose class is not initialised yet, so that there is nothing to record; the trace
   *     names each one that a call had to do without
   */
  public synchronized List<ExtraStatic> captureStatics(List<ExtraStatic> statics)
      throws IOException {
    out.writeUTF(Wire.STATICS);
    Wire.writeStatics(out, statics);
    awaitOk();
    return Wire.readStatics(in);
  }

  /** Removes every probe that matches; returns the methods that were being recorded. */
  public synchronized List<MethodRef> remove(List<MethodPattern> patterns) throws IOException {
    out.writeUTF(Wire.REMOVE);
    Wire.writePatterns(out, patterns);
    awaitOk();
    return Wire.readMethods(in);
  }

  /** Restores the target's bytecode and completes the trace. */
  public synchronized SessionSummary detach() throws IOException {
    try (socket) {
      out.writeUTF(Wire.DETACH);
      awaitOk();
      return Wire.readSummary(in);
    }
  }

  /** Drops the connection, upon which the target detaches on its own. Prefer {@link #detach}. */
  @Override
  public void close() throws IOException {
    socket.close();
  }

  private void awaitOk() throws IOException {
    out.flush();
    if (!in.readUTF().equals(Wire.OK)) {
      throw new IOException("the recorder reported: " + in.readUTF());
    }
  }
}
