package cz.cuni.mff.d3s.autodebugger.store;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Event payloads. The public methods are self-contained and used for communication with replay
 * workers and in evidence. Trace files go through {@link EventStream}, which shares nodes.
 */
public final class EventCodec {
  public static final int LIMIT = 16 * 1024 * 1024;
  private static final int ITEMS = 500_000;

  /** A node tag used only in files. */
  private static final int PACKED = 8;

  private static final int LAMBDA = 9;

  private static final VarHandle INT =
      MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.BIG_ENDIAN);
  private static final VarHandle LONG =
      MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.BIG_ENDIAN);

  private EventCodec() {}

  public static byte[] encode(TraceEvent event) throws IOException {
    return write(null, out -> out.event(event));
  }

  static byte[] encode(TraceEvent event, boolean isNewTable, EventStream shared)
      throws IOException {
    return write(
        shared,
        out -> {
          out.writeBoolean(isNewTable);
          out.event(event);
        });
  }

  static TraceEvent decode(byte[] payload, EventStream shared) throws IOException {
    return read(
        payload,
        shared,
        in -> {
          if (in.flag()) shared.clear();
          return in.event();
        });
  }

  public static byte[] encodeSnapshot(Snapshot snapshot) throws IOException {
    return write(null, out -> out.snapshot(snapshot));
  }

  public static byte[] encodeOutcome(Outcome outcome) throws IOException {
    return write(null, out -> out.outcome(outcome));
  }

  private interface WritePayload {
    void write(Encoder out) throws IOException;
  }

  private static byte[] write(@Nullable EventStream shared, WritePayload payload)
      throws IOException {
    Encoder out = new Encoder(shared);
    payload.write(out);
    return Arrays.copyOf(out.bytes, out.size);
  }

  public static TraceEvent decode(byte[] payload) throws IOException {
    return read(payload, null, Decoder::event);
  }

  public static Snapshot decodeSnapshot(byte[] payload) throws IOException {
    return read(payload, null, Decoder::snapshot);
  }

  public static Outcome decodeOutcome(byte[] payload) throws IOException {
    return read(payload, null, Decoder::outcome);
  }

  private interface ReadPayload<T> {
    T read(Decoder in) throws IOException;
  }

  private static <T> T read(byte[] payload, @Nullable EventStream shared, ReadPayload<T> decode)
      throws IOException {
    if (payload.length > LIMIT) throw new IOException("Event exceeds byte limit");
    Decoder in = new Decoder(payload, shared);
    try {
      T result = decode.read(in);
      if (in.available() != 0) throw new IOException("Trailing bytes in event");
      return result;
    } catch (IllegalArgumentException ex) {
      throw new IOException("Invalid event", ex);
    }
  }

  /** Writes into its own array: the recorder encodes on one thread for a whole application. */
  private static final class Encoder {
    private final @Nullable EventStream shared;
    byte[] bytes = new byte[1024];
    int size;
    int remaining = ITEMS;

    Encoder(@Nullable EventStream shared) {
      this.shared = shared;
    }

    /** Makes room and returns where to write. */
    private int advance(int n) throws IOException {
      if (n > LIMIT - size) throw new IOException("Event exceeds byte limit");
      if (n > bytes.length - size)
        bytes = Arrays.copyOf(bytes, Math.min(LIMIT, Math.max(bytes.length * 2, size + n)));
      size += n;
      return size - n;
    }

    void writeByte(int b) throws IOException {
      int at = advance(1);
      bytes[at] = (byte) b;
    }

    void writeBoolean(boolean b) throws IOException {
      writeByte(b ? 1 : 0);
    }

    void writeInt(int n) throws IOException {
      int at = advance(4);
      INT.set(bytes, at, n);
    }

    void writeLong(long n) throws IOException {
      int at = advance(8);
      LONG.set(bytes, at, n);
    }

    void count(int n) throws IOException {
      if (n > remaining) throw new IOException("Event exceeds item limit");
      remaining -= n;
      writeInt(n);
    }

    void text(String s) throws IOException {
      int length = s.length();
      writeInt(length);
      if (length > LIMIT / 2) throw new IOException("Event exceeds byte limit");
      int at = advance(2 * length);
      for (int i = 0; i < length; i++) {
        char c = s.charAt(i);
        bytes[at + 2 * i] = (byte) (c >>> 8);
        bytes[at + 2 * i + 1] = (byte) c;
      }
    }

    void method(MethodRef m) throws IOException {
      text(m.className());
      text(m.name());
      text(m.descriptor());
    }

    void event(TraceEvent e) throws IOException {
      if (e instanceof TraceEvent.SessionStarted a) {
        writeByte(0);
        writeInt(a.formatVersion());
        text(a.jvm());
        writeLong(a.pid());
        writeBoolean(a.attached());
        writeBoolean(a.immutableOrder().isPresent());
        if (a.immutableOrder().isPresent()) {
          writeLong(a.immutableOrder().get().salt());
          writeBoolean(a.immutableOrder().get().isReversed());
        }
      } else if (e instanceof TraceEvent.ProbeInstalled a) {
        writeByte(1);
        method(a.method());
      } else if (e instanceof TraceEvent.ProbeFailed a) {
        writeByte(2);
        method(a.method());
        text(a.reason());
      } else if (e instanceof TraceEvent.CallRecorded a) {
        writeByte(3);
        call(a.call());
      } else if (e instanceof TraceEvent.CallsDropped a) {
        writeByte(4);
        method(a.method());
        writeLong(a.count());
        text(a.reason());
      } else if (e instanceof TraceEvent.ProbeRemoved a) {
        writeByte(5);
        method(a.method());
      } else {
        TraceEvent.SessionEnded a = (TraceEvent.SessionEnded) e;
        writeByte(6);
        writeLong(a.recordedCalls());
        writeLong(a.droppedCalls());
      }
    }

    void call(CallRecord c) throws IOException {
      writeLong(c.id());
      writeBoolean(c.parent().isPresent());
      if (c.parent().isPresent()) writeLong(c.parent().getAsLong());
      method(c.method());
      writeLong(c.threadId());
      text(c.threadName());
      writeLong(c.startNanos());
      writeLong(c.durationNanos());
      CallSite site = c.caller();
      text(site.className());
      text(site.methodName());
      text(site.file());
      writeInt(site.line());
      Ambient ambient = c.ambient();
      text(ambient.locale());
      text(ambient.timeZone());
      count(ambient.properties().size());
      for (var prop : ambient.properties().entrySet()) {
        text(prop.getKey());
        text(prop.getValue());
      }
      snapshot(c.before());
      count(c.interactions().size());
      for (Interaction i : c.interactions()) {
        method(i.method());
        snapshot(i.arguments());
        outcome(i.outcome());
        snapshot(i.after());
        losses(i.losses());
      }
      outcome(c.outcome());
      snapshot(c.after());
      losses(c.losses());
    }

    void losses(List<Loss> list) throws IOException {
      count(list.size());
      for (Loss l : list) {
        text(l.kind().name());
        text(l.where());
        text(l.detail());
      }
    }

    void outcome(Outcome o) throws IOException {
      if (o instanceof Outcome.Returned a) {
        writeByte(0);
        snapshot(a.result());
      } else if (o instanceof Outcome.Threw a) {
        writeByte(1);
        text(a.type());
        snapshot(a.throwable());
      } else writeByte(2);
    }

    void snapshot(Snapshot s) throws IOException {
      count(s.nodes().size());
      if (shared == null) for (HeapNode n : s.nodes()) node(n);
      else sharedNodes(s.nodes(), shared);
      values(s.roots());
      count(s.statics().size());
      for (Snapshot.StaticField f : s.statics()) {
        text(f.declaringClass());
        text(f.name());
        value(f.value());
      }
    }

    /** Alternating runs: a count of new nodes and these, then a count and the first old number. */
    private void sharedNodes(List<HeapNode> nodes, EventStream table) throws IOException {
      int i = 0;
      while (i < nodes.size()) {
        int start = i;
        while (i < nodes.size() && table.find(nodes.get(i)) < 0) i++;
        writeInt(i - start);
        for (HeapNode n : nodes.subList(start, i)) {
          int before = size;
          if (!packed(n)) node(n);
          table.wrote(n, size - before);
        }
        if (i == nodes.size()) return;
        start = i;
        int first = table.find(nodes.get(i));
        while (i < nodes.size() && table.find(nodes.get(i)) == first + i - start) i++;
        writeInt(i - start);
        writeInt(first);
      }
    }

    /** Writes an array whose elements are primitives of one type without repeating the type. */
    private boolean packed(HeapNode node) throws IOException {
      if (!(node instanceof HeapNode.Array array)
          || array.elements().isEmpty()
          || !(array.elements().get(0) instanceof Value.Primitive first)) return false;
      long used = 0;
      for (Value v : array.elements()) {
        if (!(v instanceof Value.Primitive p) || p.type() != first.type()) return false;
        // A set bit wherever a bit differs from the sign, so narrow negative numbers count too.
        used |= p.bits() ^ (p.bits() >> 63);
      }
      int width = used < 1L << 7 ? 1 : used < 1L << 15 ? 2 : used < 1L << 31 ? 4 : 8;
      writeByte(PACKED);
      text(array.type());
      text(first.type().name());
      writeByte(width);
      count(array.elements().size());
      int at = advance(width * array.elements().size());
      for (Value v : array.elements()) {
        long bits = ((Value.Primitive) v).bits();
        for (int shift = 8 * width - 8; shift >= 0; shift -= 8)
          bytes[at++] = (byte) (bits >> shift);
      }
      return true;
    }

    void values(List<Value> list) throws IOException {
      count(list.size());
      for (Value v : list) value(v);
    }

    void value(Value v) throws IOException {
      if (v instanceof Value.Null) writeByte(0);
      else if (v instanceof Value.Ref ref) {
        writeByte(1);
        writeInt(ref.node());
      } else {
        Value.Primitive p = (Value.Primitive) v;
        writeByte(2);
        text(p.type().name());
        writeLong(p.bits());
      }
    }

    void node(HeapNode n) throws IOException {
      if (n instanceof HeapNode.Instance a) {
        writeByte(0);
        text(a.type());
        count(a.fields().size());
        for (var f : a.fields()) {
          text(f.declaringClass());
          text(f.name());
          value(f.value());
        }
      } else if (n instanceof HeapNode.Array a) {
        writeByte(1);
        text(a.type());
        values(a.elements());
      } else if (n instanceof HeapNode.Text a) {
        writeByte(2);
        text(a.value());
      } else if (n instanceof HeapNode.Hashed a) {
        writeByte(3);
        text(a.type());
        count(a.entries().size());
        for (var entry : a.entries()) {
          value(entry.key());
          value(entry.value());
        }
      } else if (n instanceof HeapNode.EnumConstant a) {
        writeByte(4);
        text(a.type());
        text(a.constant());
      } else if (n instanceof HeapNode.ClassLiteral a) {
        writeByte(5);
        text(a.named());
      } else if (n instanceof HeapNode.StaticConstant a) {
        writeByte(6);
        text(a.type());
        text(a.declaringClass());
        text(a.field());
      } else if (n instanceof HeapNode.Lambda a) {
        writeByte(LAMBDA);
        text(a.createdIn());
        count(a.interfaces().size());
        for (String each : a.interfaces()) text(each);
        method(a.implementation());
        values(a.captured());
      } else {
        HeapNode.Opaque a = (HeapNode.Opaque) n;
        writeByte(7);
        text(a.type());
        text(a.reason());
      }
    }
  }

  private interface Read<T> {
    T read() throws IOException;
  }

  private static final class Decoder extends DataInputStream {
    private final @Nullable EventStream shared;
    int remaining = ITEMS;

    Decoder(byte[] payload, @Nullable EventStream shared) {
      super(new ByteArrayInputStream(payload));
      this.shared = shared;
    }

    int count() throws IOException {
      int n = readInt();
      if (n < 0 || n > remaining || n > available())
        throw new IOException("Invalid item count " + n);
      remaining -= n;
      return n;
    }

    <T> List<T> list(Read<T> item) throws IOException {
      List<T> result = new ArrayList<>();
      for (int i = count(); i > 0; i--) result.add(item.read());
      return result;
    }

    String text() throws IOException {
      int n = readInt();
      if (n < 0 || n > available() / 2) throw new IOException("Invalid string length " + n);
      char[] chars = new char[n];
      for (int i = 0; i < n; i++) chars[i] = readChar();
      return new String(chars);
    }

    boolean flag() throws IOException {
      return switch (readUnsignedByte()) {
        case 0 -> false;
        case 1 -> true;
        default -> throw new IOException("Invalid flag");
      };
    }

    MethodRef method() throws IOException {
      return new MethodRef(text(), text(), text());
    }

    TraceEvent event() throws IOException {
      return switch (readUnsignedByte()) {
        case 0 ->
            new TraceEvent.SessionStarted(
                readInt(),
                text(),
                readLong(),
                flag(),
                flag()
                    ? Optional.of(new TraceEvent.ImmutableOrder(readLong(), flag()))
                    : Optional.empty());
        case 1 -> new TraceEvent.ProbeInstalled(method());
        case 2 -> new TraceEvent.ProbeFailed(method(), text());
        case 3 -> new TraceEvent.CallRecorded(call());
        case 4 -> new TraceEvent.CallsDropped(method(), readLong(), text());
        case 5 -> new TraceEvent.ProbeRemoved(method());
        case 6 -> new TraceEvent.SessionEnded(readLong(), readLong());
        default -> throw new IOException("Unknown event");
      };
    }

    CallRecord call() throws IOException {
      long id = readLong();
      OptionalLong parent = flag() ? OptionalLong.of(readLong()) : OptionalLong.empty();
      MethodRef target = method();
      long thread = readLong();
      String name = text();
      long start = readLong();
      long duration = readLong();
      CallSite site = new CallSite(text(), text(), text(), readInt());
      String locale = text();
      String zone = text();
      Map<String, String> props = new TreeMap<>();
      for (int i = count(); i > 0; i--)
        if (props.put(text(), text()) != null) throw new IOException("Duplicate property");
      return new CallRecord(
          id,
          parent,
          target,
          thread,
          name,
          start,
          duration,
          site,
          new Ambient(locale, zone, props),
          snapshot(),
          list(() -> new Interaction(method(), snapshot(), outcome(), snapshot(), losses())),
          outcome(),
          snapshot(),
          losses());
    }

    List<Loss> losses() throws IOException {
      return list(() -> new Loss(Loss.Kind.valueOf(text()), text(), text()));
    }

    Outcome outcome() throws IOException {
      return switch (readUnsignedByte()) {
        case 0 -> new Outcome.Returned(snapshot());
        case 1 -> new Outcome.Threw(text(), snapshot());
        case 2 -> new Outcome.Unfinished();
        default -> throw new IOException("Unknown outcome");
      };
    }

    Snapshot snapshot() throws IOException {
      return new Snapshot(
          shared == null ? list(this::node) : sharedNodes(shared),
          list(this::value),
          list(() -> new Snapshot.StaticField(text(), text(), value())));
    }

    private List<HeapNode> sharedNodes(EventStream table) throws IOException {
      int all = readInt();
      if (all < 0 || all > remaining) throw new IOException("Invalid item count " + all);
      remaining -= all;
      List<HeapNode> nodes = new ArrayList<>();
      while (nodes.size() < all) {
        int fresh = run(all - nodes.size());
        for (int i = 0; i < fresh; i++) {
          HeapNode node = node();
          table.read(node);
          nodes.add(node);
        }
        if (nodes.size() == all) break;
        int old = run(all - nodes.size());
        int first = readInt();
        if (fresh + old == 0) throw new IOException("Empty run of nodes");
        for (int i = 0; i < old; i++) nodes.add(table.get(first + i));
      }
      return nodes;
    }

    private int run(int limit) throws IOException {
      int n = readInt();
      if (n < 0 || n > limit) throw new IOException("Invalid run of nodes " + n);
      return n;
    }

    private HeapNode packed(String type) throws IOException {
      PrimitiveType kind = PrimitiveType.valueOf(text());
      int width = readUnsignedByte();
      if (width != 1 && width != 2 && width != 4 && width != 8)
        throw new IOException("Invalid width " + width);
      List<Value> elements = new ArrayList<>();
      for (int i = count(); i > 0; i--) {
        long bits = readByte();
        for (int b = 1; b < width; b++) bits = bits << 8 | readUnsignedByte();
        elements.add(new Value.Primitive(kind, bits));
      }
      return new HeapNode.Array(type, elements);
    }

    Value value() throws IOException {
      return switch (readUnsignedByte()) {
        case 0 -> new Value.Null();
        case 1 -> new Value.Ref(readInt());
        case 2 -> new Value.Primitive(PrimitiveType.valueOf(text()), readLong());
        default -> throw new IOException("Unknown value");
      };
    }

    HeapNode node() throws IOException {
      int tag = readUnsignedByte();
      String first = text();
      return switch (tag) {
        case 0 ->
            new HeapNode.Instance(first, list(() -> new HeapNode.Field(text(), text(), value())));
        case 1 -> new HeapNode.Array(first, list(this::value));
        case 2 -> new HeapNode.Text(first);
        case 3 -> new HeapNode.Hashed(first, list(() -> new HeapNode.Entry(value(), value())));
        case 4 -> new HeapNode.EnumConstant(first, text());
        case 5 -> new HeapNode.ClassLiteral(first);
        case 6 -> new HeapNode.StaticConstant(first, text(), text());
        case 7 -> new HeapNode.Opaque(first, text());
        case PACKED -> {
          if (shared == null) throw new IOException("Unknown heap node");
          yield packed(first);
        }
        case LAMBDA -> new HeapNode.Lambda(first, list(this::text), method(), list(this::value));
        default -> throw new IOException("Unknown heap node");
      };
    }
  }
}
