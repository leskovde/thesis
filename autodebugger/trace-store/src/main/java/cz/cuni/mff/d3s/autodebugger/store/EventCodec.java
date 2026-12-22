package cz.cuni.mff.d3s.autodebugger.store;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.util.*;

/** Version 2 event payloads, also used for communication with replay workers. */
public final class EventCodec {
  public static final int LIMIT = 16 * 1024 * 1024;
  private static final int ITEMS = 500_000;

  private EventCodec() {}

  public static byte[] encode(TraceEvent event) throws IOException {
    return write(out -> out.event(event));
  }

  public static byte[] encodeSnapshot(Snapshot snapshot) throws IOException {
    return write(out -> out.snapshot(snapshot));
  }

  public static byte[] encodeOutcome(Outcome outcome) throws IOException {
    return write(out -> out.outcome(outcome));
  }

  private interface WritePayload {
    void write(Encoder out) throws IOException;
  }

  private static byte[] write(WritePayload payload) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    OutputStream limited =
        new OutputStream() {
          @Override
          public void write(int b) throws IOException {
            check(1);
            bytes.write(b);
          }

          @Override
          public void write(byte[] b, int off, int len) throws IOException {
            check(len);
            bytes.write(b, off, len);
          }

          private void check(int n) throws IOException {
            if (n > LIMIT - bytes.size()) throw new IOException("Event exceeds byte limit");
          }
        };
    payload.write(new Encoder(limited));
    return bytes.toByteArray();
  }

  public static TraceEvent decode(byte[] payload) throws IOException {
    return read(payload, Decoder::event);
  }

  public static Snapshot decodeSnapshot(byte[] payload) throws IOException {
    return read(payload, Decoder::snapshot);
  }

  public static Outcome decodeOutcome(byte[] payload) throws IOException {
    return read(payload, Decoder::outcome);
  }

  private interface ReadPayload<T> {
    T read(Decoder in) throws IOException;
  }

  private static <T> T read(byte[] payload, ReadPayload<T> decode) throws IOException {
    if (payload.length > LIMIT) throw new IOException("Event exceeds byte limit");
    Decoder in = new Decoder(payload);
    try {
      T result = decode.read(in);
      if (in.available() != 0) throw new IOException("Trailing bytes in event");
      return result;
    } catch (IllegalArgumentException ex) {
      throw new IOException("Invalid event", ex);
    }
  }

  private static final class Encoder extends DataOutputStream {
    int remaining = ITEMS;

    Encoder(OutputStream stream) {
      super(stream);
    }

    void count(int n) throws IOException {
      if (n > remaining) throw new IOException("Event exceeds item limit");
      remaining -= n;
      writeInt(n);
    }

    void text(String s) throws IOException {
      writeInt(s.length());
      writeChars(s);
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
      for (HeapNode n : s.nodes()) node(n);
      values(s.roots());
      count(s.statics().size());
      for (Snapshot.StaticField f : s.statics()) {
        text(f.declaringClass());
        text(f.name());
        value(f.value());
      }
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
    int remaining = ITEMS;

    Decoder(byte[] payload) {
      super(new ByteArrayInputStream(payload));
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
        case 0 -> new TraceEvent.SessionStarted(readInt(), text(), readLong(), flag());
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
          list(this::node),
          list(this::value),
          list(() -> new Snapshot.StaticField(text(), text(), value())));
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
        default -> throw new IOException("Unknown heap node");
      };
    }
  }
}
