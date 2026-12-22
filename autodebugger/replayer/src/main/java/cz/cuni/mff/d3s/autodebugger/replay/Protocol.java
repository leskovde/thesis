package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import java.io.*;
import java.util.*;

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
        out.writeByte(0);
        return;
      }
      out.writeByte(0);
      write(out, outcome);
      write(out, after);
      out.writeInt(actual.gaps().count());
      out.writeByte(actual.gaps().places().size());
      for (String place : actual.gaps().places()) text(out, place);
    } else {
      var failure = (Observation.NotComparable) observation;
      failure(out, failure.reason());
      Gap gap = failure.gap().orElse(null);
      out.writeByte(gap == null ? 0 : gap instanceof Gap.Unread ? 1 : 2);
      if (gap instanceof Gap.Unread unread) text(out, unread.path());
      if (gap instanceof Gap.MissingStatic missing) {
        text(out, missing.declaringClass());
        text(out, missing.name());
      }
    }
  }

  private static void failure(DataOutputStream out, String reason) throws IOException {
    out.writeByte(1);
    text(out, reason);
  }

  // A path through a long linked list has no useful bound of its own.
  private static void text(DataOutputStream out, String text) throws IOException {
    out.writeUTF(text.length() > 16000 ? text.substring(0, 16000) : text);
  }

  private static Untouched gaps(DataInputStream in) throws IOException {
    int count = in.readInt();
    List<String> places = new ArrayList<>();
    for (int i = in.readUnsignedByte(); i > 0; i--) places.add(in.readUTF());
    return new Untouched(count, places);
  }

  private static Optional<Gap> gap(DataInputStream in) throws IOException {
    return switch (in.readUnsignedByte()) {
      case 0 -> Optional.empty();
      case 1 -> Optional.of(new Gap.Unread(in.readUTF()));
      case 2 -> Optional.of(new Gap.MissingStatic(in.readUTF(), in.readUTF()));
      default -> throw new IOException("Unexpected gap");
    };
  }

  static Observation receive(DataInputStream in, CrossingPolicy policy) throws IOException {
    if (!policy.name().equals(in.readUTF())) throw new IOException("Crossing policy mismatch");
    return switch (in.readUnsignedByte()) {
      case 0 ->
          new Observation.Observed(
              EventCodec.decodeOutcome(read(in)),
              EventCodec.decodeSnapshot(read(in)),
              policy,
              gaps(in));
      case 1 -> new Observation.NotComparable(in.readUTF(), policy, gap(in));
      default -> throw new IOException("Unexpected worker response");
    };
  }
}
