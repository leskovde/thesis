package cz.cuni.mff.d3s.autodebugger.store;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.StreamSupport;
import java.util.zip.CRC32C;

/** Versioned, streaming trace files. I/O failures surface as UncheckedIOException. */
public final class TraceFile {
  private static final int MAGIC = 0x41444247;
  public static final int VERSION = 4;

  private TraceFile() {}

  /** Creates or truncates the destination. */
  public static TraceSink create(Path path) {
    try {
      FileChannel channel =
          FileChannel.open(
              path,
              StandardOpenOption.WRITE,
              StandardOpenOption.CREATE,
              StandardOpenOption.TRUNCATE_EXISTING);
      try {
        return new Writer(channel);
      } catch (IOException e) {
        channel.close();
        throw e;
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Each call to events opens an independent reader. Close the stream even on short reads. */
  public static TraceSource open(Path path) {
    return () -> {
      try {
        DataInputStream in =
            new DataInputStream(new BufferedInputStream(Files.newInputStream(path)));
        Reader reader = new Reader(in);
        return StreamSupport.stream(reader, false).onClose(reader::close);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    };
  }

  private static int checksum(byte[] bytes) {
    CRC32C crc = new CRC32C();
    crc.update(bytes);
    return (int) crc.getValue();
  }

  private static final class Writer implements TraceSink {
    private final FileChannel channel;
    private final DataOutputStream out;
    private final EventStream events = new EventStream();
    private boolean failed;

    Writer(FileChannel channel) throws IOException {
      this.channel = channel;
      out = new DataOutputStream(new BufferedOutputStream(Channels.newOutputStream(channel)));
      out.writeInt(MAGIC);
      out.writeInt(VERSION);
      out.flush();
    }

    @Override
    public synchronized void accept(TraceEvent event) {
      if (failed || !channel.isOpen()) throw new IllegalStateException("Writer failed or closed");
      byte[] bytes;
      try {
        bytes = events.encode(event);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      try {
        out.writeInt(bytes.length);
        out.writeInt(~bytes.length);
        out.write(bytes);
        out.writeInt(checksum(bytes));
        out.flush();
      } catch (IOException e) {
        failed = true;
        throw new UncheckedIOException(e);
      }
    }

    @Override
    public synchronized void close() {
      if (!channel.isOpen()) return;
      try (FileChannel file = channel) {
        file.force(true);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  private static final class Reader extends Spliterators.AbstractSpliterator<TraceEvent> {
    private final DataInputStream in;
    private final EventStream events = new EventStream();
    private boolean header;
    private long frame;

    Reader(DataInputStream in) {
      super(Long.MAX_VALUE, ORDERED | NONNULL);
      this.in = in;
    }

    @Override
    public boolean tryAdvance(Consumer<? super TraceEvent> action) {
      try {
        byte[] bytes;
        try {
          if (!header) {
            if (in.readInt() != MAGIC) throw new IOException("Wrong trace magic");
            int version = in.readInt();
            if (version != VERSION) throw new IOException("Unsupported trace version " + version);
            header = true;
          }
          int size = in.readInt();
          if (size < 1 || size > EventCodec.LIMIT || in.readInt() != ~size)
            throw new IOException("Invalid frame length");
          bytes = in.readNBytes(size);
          if (bytes.length != size) return false;
          if (in.readInt() != checksum(bytes)) throw new IOException("Checksum mismatch");
        } catch (EOFException torn) {
          return false;
        }
        // EOF inside a complete, verified frame is corruption, never a torn write.
        action.accept(events.decode(bytes));
        frame++;
        return true;
      } catch (IOException e) {
        throw new UncheckedIOException("Trace frame " + frame + ": " + e.getMessage(), e);
      }
    }

    void close() {
      try {
        in.close();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }
}
