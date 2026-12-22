package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import java.io.*;

/** Lengths are checked on both sides. A partial response must never yield a verdict. */
final class Protocol {
  private Protocol() {}

  static void write(DataOutputStream out, byte[] payload) throws IOException {
    out.writeInt(payload.length);
    out.write(payload);
  }

  static byte[] read(DataInputStream in) throws IOException {
    int length = in.readInt();
    if (length <= 0 || length > EventCodec.LIMIT)
      throw new IOException("Invalid worker payload length " + length);
    byte[] bytes = in.readNBytes(length);
    if (bytes.length != length) throw new EOFException("Incomplete worker payload");
    return bytes;
  }

  static void reply(DataOutputStream out, Observation observation) throws IOException {
    out.writeUTF(observation.policy().name());
    if (observation instanceof Observation.Observed actual) {
      byte[] outcome;
      byte[] after;
      try {
        outcome = EventCodec.encodeOutcome(actual.outcome());
        after = EventCodec.encodeSnapshot(actual.after());
      } catch (IOException tooLarge) {
        failure(out, tooLarge.toString());
        return;
      }
      out.writeByte(0);
      write(out, outcome);
      write(out, after);
    } else failure(out, ((Observation.NotComparable) observation).reason());
  }

  private static void failure(DataOutputStream out, String reason) throws IOException {
    out.writeByte(1);
    out.writeUTF(reason.length() > 16000 ? reason.substring(0, 16000) : reason);
  }

  static Observation receive(DataInputStream in, CrossingPolicy policy) throws IOException {
    if (!policy.name().equals(in.readUTF())) throw new IOException("Crossing policy mismatch");
    return switch (in.readUnsignedByte()) {
      case 0 ->
          new Observation.Observed(
              EventCodec.decodeOutcome(read(in)), EventCodec.decodeSnapshot(read(in)), policy);
      case 1 -> new Observation.NotComparable(in.readUTF(), policy);
      default -> throw new IOException("Unexpected worker response");
    };
  }
}
