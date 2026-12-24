package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;

/** Reads ADCE version 5, described in {@code README.md}. Any malformed input is an IOException. */
public final class EvidenceReader {
  public static final int MAGIC = 0x41444345;
  public static final int VERSION = 6;
  public static final int MAX_ITEMS = 500_000;
  public static final int MAX_DEPTH = 64;

  private interface Item<T> {
    T read() throws IOException;
  }

  private final DataInputStream in;

  private EvidenceReader(DataInputStream in) {
    this.in = in;
  }

  public static Evidence read(Path path) throws IOException {
    CRC32C crc = new CRC32C();
    try (DataInputStream in =
        new DataInputStream(
            new CheckedInputStream(new BufferedInputStream(Files.newInputStream(path)), crc))) {
      if (in.readInt() != MAGIC || in.readInt() != VERSION || in.readInt() != TraceFile.VERSION)
        throw new IOException("not evidence of version " + VERSION);
      Evidence evidence = new EvidenceReader(in).evidence();
      int expected = (int) crc.getValue();
      if (in.readInt() != expected || in.read() != -1) throw new IOException("damaged evidence");
      return evidence;
    } catch (IllegalArgumentException e) {
      throw new IOException("malformed evidence", e);
    }
  }

  private Evidence evidence() throws IOException {
    return new Evidence(
        list(this::text),
        order(),
        list(this::call),
        rule(),
        list(this::trial),
        list(this::claim),
        text());
  }

  private Optional<TraceEvent.ImmutableOrder> order() throws IOException {
    return switch (in.readUnsignedByte()) {
      case 0 -> Optional.empty();
      case 1 -> Optional.of(new TraceEvent.ImmutableOrder(in.readLong(), in.readBoolean()));
      default -> throw unknown();
    };
  }

  private CallRecord call() throws IOException {
    if (EventCodec.decode(blob()) instanceof TraceEvent.CallRecorded event) return event.call();
    throw new IOException("expected a call");
  }

  private Trial trial() throws IOException {
    int version = in.readInt();
    long call = in.readLong();
    var state = EventCodec.decodeSnapshot(blob());
    Trial.Policy policy = Trial.Policy.valueOf(text());
    Trial.Result result =
        switch (in.readUnsignedByte()) {
          case 0 ->
              new Trial.Observed(
                  EventCodec.decodeOutcome(blob()), EventCodec.decodeSnapshot(blob()));
          case 1 -> new Trial.NotComparable(text());
          default -> throw unknown();
        };
    return new Trial(version, call, state, policy, result, Verdict.valueOf(text()), text());
  }

  private Claim claim() throws IOException {
    int kind = in.readUnsignedByte();
    return kind == 5 ? new Claim.WithGaps(in.readInt(), claim(in.readUnsignedByte())) : claim(kind);
  }

  private Claim claim(int kind) throws IOException {
    return switch (kind) {
      case 0 -> new Claim.Reproduces(in.readInt(), in.readLong());
      case 1 -> new Claim.Flips(in.readInt(), change());
      case 2 -> new Claim.FlipsMinimally(in.readInt(), change());
      case 3 -> new Claim.Reverses(in.readInt(), change(), in.readLong());
      case 4 ->
          new Claim.ChangesExactly(
              in.readInt(), in.readInt(), list(in::readLong), list(in::readLong));
      case 6 ->
          new Claim.Refutes(
              in.readInt(),
              change(),
              new Claim.Condition(text(), new MethodRef(text(), text(), text()), text()),
              in.readBoolean());
      case 7 ->
          new Claim.ChangesRebased(
              in.readInt(), in.readInt(), list(in::readLong), list(in::readLong));
      case 8 -> new Claim.LeavingOut(list(() -> new Claim.NewField(text(), text())), claim());
      default -> throw unknown();
    };
  }

  private Change change() throws IOException {
    return new Change(in.readLong(), EventCodec.decodeSnapshot(blob()), list(this::edit));
  }

  private Edit edit() throws IOException {
    return switch (in.readUnsignedByte()) {
      case 0 ->
          new Edit.Splice(list(in::readInt), in.readInt(), list(this::value), list(this::value));
      case 1 -> new Edit.Text(list(in::readInt), text(), text());
      default -> throw unknown();
    };
  }

  private Value value() throws IOException {
    return switch (in.readUnsignedByte()) {
      case 0 -> new Value.Null();
      case 1 -> new Value.Primitive(PrimitiveType.valueOf(text()), in.readLong());
      case 2 -> new Value.Ref(in.readInt());
      default -> throw unknown();
    };
  }

  private Rule rule() throws IOException {
    return switch (in.readUnsignedByte()) {
      case 0 -> new Rule.Returns();
      case 1 -> new Rule.Same(EventCodec.decodeOutcome(blob()));
      case 2 -> new Rule.Computes(expression(1));
      case 3 -> new Rule.Agrees(text());
      case 4 -> new Rule.Property(new MethodRef(text(), text(), text()), text());
      default -> throw unknown();
    };
  }

  private Rule.Expression expression(int depth) throws IOException {
    if (depth > MAX_DEPTH) throw new IOException("an expression is nested too deeply");
    int next = depth + 1;
    return switch (in.readUnsignedByte()) {
      case 0 -> new Rule.Literal(in.readInt());
      case 1 -> new Rule.Field(in.readInt(), text(), text());
      case 2 -> new Rule.Sum(expression(next), expression(next));
      case 3 -> new Rule.Quotient(expression(next), expression(next));
      case 4 -> new Rule.IfZero(expression(next), expression(next), expression(next));
      default -> throw unknown();
    };
  }

  private <T> List<T> list(Item<T> item) throws IOException {
    int size = in.readInt();
    if (size < 0 || size > MAX_ITEMS) throw new IOException("impossible length");
    List<T> items = new ArrayList<>();
    for (int i = 0; i < size; i++) items.add(item.read());
    return items;
  }

  private String text() throws IOException {
    int size = in.readInt();
    if (size < 0 || size > EventCodec.LIMIT / 2) throw new IOException("impossible length");
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < size; i++) text.append(in.readChar());
    return text.toString();
  }

  private byte[] blob() throws IOException {
    int size = in.readInt();
    if (size <= 0 || size > EventCodec.LIMIT) throw new IOException("impossible length");
    byte[] bytes = in.readNBytes(size);
    if (bytes.length != size) throw new EOFException("evidence ends early");
    return bytes;
  }

  private static IOException unknown() {
    return new IOException("unknown kind of entry");
  }
}
