package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.ByteBuffer;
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
      gaps(out, actual.gaps());
      numbers(out, actual.unread().outcome());
      numbers(out, actual.unread().after());
      gaps(out, actual.unread().lambdas());
      places(out, actual.unsaved().outcome());
      places(out, actual.unsaved().after());
      text(out, actual.unsaved().doubt().orElse(""));
      writes(out, actual.writes());
      out.writeInt(actual.added().size());
      for (AddedField field : actual.added()) {
        out.writeUTF(field.declaringClass());
        out.writeUTF(field.name());
      }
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

  private static void gaps(DataOutputStream out, Untouched gaps) throws IOException {
    out.writeInt(gaps.count());
    out.writeByte(gaps.places().size());
    for (String place : gaps.places()) text(out, place);
  }

  private static void numbers(DataOutputStream out, List<Integer> numbers) throws IOException {
    out.writeInt(numbers.size());
    for (int number : numbers) out.writeInt(number);
  }

  private static List<Integer> numbers(DataInputStream in, Snapshot graph) throws IOException {
    int count = in.readInt();
    if (count < 0 || count > graph.nodes().size()) throw new IOException("Unexpected count");
    List<Integer> numbers = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      int node = in.readInt();
      if (node < 0
          || node >= graph.nodes().size()
          || !(graph.nodes().get(node) instanceof HeapNode.Lambda))
        throw new IOException("Not a lambda");
      numbers.add(node);
    }
    return numbers;
  }

  private static void places(DataOutputStream out, Map<Integer, String> places) throws IOException {
    out.writeInt(places.size());
    for (var place : places.entrySet()) {
      out.writeInt(place.getKey());
      text(out, place.getValue());
    }
  }

  private static Map<Integer, String> places(DataInputStream in, Snapshot graph)
      throws IOException {
    Map<Integer, String> places = new HashMap<>();
    for (int i = in.readInt(); i > 0; i--) {
      int node = in.readInt();
      if (node < 0
          || node >= graph.nodes().size()
          || !(graph.nodes().get(node) instanceof HeapNode.Opaque)
          || places.put(node, in.readUTF()) != null) throw new IOException("Not an unsaved object");
    }
    return places;
  }

  private static void writes(DataOutputStream out, Writes writes) throws IOException {
    out.writeInt(writes.parts().size());
    for (var part : writes.parts()) {
      out.writeUTF(part.sink());
      out.writeUTF(part.kind().name());
      out.writeInt(part.content().length());
      // Not as UTF-8, which has no place for half a surrogate pair.
      out.writeChars(part.content());
    }
  }

  private static Writes writes(DataInputStream in) throws IOException {
    List<Writes.Part> parts = new ArrayList<>();
    for (int i = in.readInt(); i > 0; i--) {
      String sink = in.readUTF();
      Writes.Kind kind = Writes.Kind.valueOf(in.readUTF());
      int length = in.readInt();
      if (length < 0 || length > EventCodec.LIMIT) throw new IOException("Invalid output length");
      byte[] content = in.readNBytes(2 * length);
      if (content.length != 2 * length) throw new EOFException("Incomplete output");
      // writeChars sends big-endian code units, including unpaired surrogates.
      char[] units = new char[length];
      ByteBuffer.wrap(content).asCharBuffer().get(units);
      parts.add(new Writes.Part(sink, kind, new String(units)));
    }
    return new Writes(parts);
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
      case 0 -> {
        Outcome outcome = EventCodec.decodeOutcome(read(in));
        Snapshot after = EventCodec.decodeSnapshot(read(in));
        Untouched gaps = gaps(in);
        var unread =
            new UnreadLambdas(numbers(in, Compare.state(outcome)), numbers(in, after), gaps(in));
        var unsaved =
            new Unsaved(
                places(in, Compare.state(outcome)),
                places(in, after),
                Optional.of(in.readUTF()).filter(doubt -> !doubt.isEmpty()));
        Writes written = writes(in);
        List<AddedField> added = new ArrayList<>();
        for (int i = in.readInt(); i > 0; i--)
          added.add(new AddedField(in.readUTF(), in.readUTF()));
        yield new Observation.Observed(
            outcome, after, policy, gaps, unread, unsaved, written, added);
      }
      case 1 -> new Observation.NotComparable(in.readUTF(), policy, gap(in));
      default -> throw new IOException("Unexpected worker response");
    };
  }
}
