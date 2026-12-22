package cz.cuni.mff.d3s.autodebugger.agent.target;

import cz.cuni.mff.d3s.autodebugger.agent.Wire;
import cz.cuni.mff.d3s.autodebugger.agent.boot.Launcher;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.net.Socket;
import org.jspecify.annotations.Nullable;

/**
 * Serves the client's requests, one at a time. When the connection ends for any reason, so does the
 * session: a crashed client never leaves a target instrumented.
 */
final class ControlChannel implements Runnable {
  private final Socket socket;
  private final String token;
  private final Instrumentation instrumentation;
  private @Nullable Session session;

  ControlChannel(Socket socket, String token, Instrumentation instrumentation) {
    this.socket = socket;
    this.token = token;
    this.instrumentation = instrumentation;
  }

  /** Writes the payload of a successful answer. */
  private interface Answer {
    void writeTo(DataOutputStream out) throws IOException;
  }

  @Override
  public void run() {
    try (socket) {
      DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
      DataOutputStream out =
          new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
      out.writeUTF(token);
      out.flush();
      String request;
      do {
        request = in.readUTF();
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        try {
          serve(request, in).writeTo(new DataOutputStream(payload));
          out.writeUTF(Wire.OK);
          payload.writeTo(out);
        } catch (RuntimeException | Error e) {
          out.writeUTF(Wire.ERROR);
          out.writeUTF(Wire.shortened(Launcher.describe(e)));
        }
        out.flush();
      } while (!request.equals(Wire.DETACH) && session != null);
    } catch (IOException clientIsGone) {
      // Handled below, like every other way to end.
    } finally {
      if (session != null) {
        session.detach();
      }
    }
  }

  private Answer serve(String request, DataInputStream in) throws IOException {
    if (request.equals(Wire.START)) {
      Session.Started started =
          Session.start(instrumentation, Wire.readConfig(in), /* attached= */ true);
      session = started.session();
      return out -> Wire.writeReport(out, started.report());
    }
    Session active = session;
    if (active == null) {
      throw new IllegalStateException("no session");
    }
    switch (request) {
      case Wire.INSTALL -> {
        var report = active.install(Wire.readPatterns(in));
        return out -> Wire.writeReport(out, report);
      }
      case Wire.REMOVE -> {
        var removed = active.remove(Wire.readPatterns(in));
        return out -> Wire.writeMethods(out, removed);
      }
      case Wire.STATICS -> {
        var waiting = active.captureStatics(Wire.readStatics(in));
        return out -> Wire.writeStatics(out, waiting);
      }
      case Wire.DETACH -> {
        var summary = active.detach();
        return out -> Wire.writeSummary(out, summary);
      }
      default -> throw new IllegalArgumentException("unknown request " + request);
    }
  }
}
