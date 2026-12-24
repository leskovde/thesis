package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.boundary.BoundaryMethod.Category;
import cz.cuni.mff.d3s.autodebugger.boundary.JdkBoundary;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/**
 * Stand-ins for the JDK's writers and output streams that end in a file or socket. A program that
 * only writes learns nothing from them, so the replay goes on, and keeps what was written.
 * Everything else that a program can ask of one ends the replay, like any gap.
 */
final class Sinks {
  /** A program that writes more than this has to be compared in another way. */
  private static final int LIMIT = 1 << 20;

  /**
   * The only classes with stand-ins, and what stands for them. Those of other streams that a
   * program knows only as OutputStream are listed by the names they have in JDK 17 and 21.
   */
  private static final Map<String, Class<?>> KINDS =
      Map.ofEntries(
          Map.entry("java.io.BufferedWriter", SinkTypes.Buffered.class),
          Map.entry("java.io.OutputStreamWriter", SinkTypes.Encoder.class),
          Map.entry("java.io.FileWriter", SinkTypes.Encoder.class),
          Map.entry("java.io.PrintWriter", SinkTypes.Printer.class),
          Map.entry("java.io.PrintStream", SinkTypes.PrintBytes.class),
          Map.entry("java.io.BufferedOutputStream", SinkTypes.BufferedBytes.class),
          Map.entry("java.io.FileOutputStream", SinkTypes.Bytes.class),
          Map.entry("java.net.Socket$SocketOutputStream", SinkTypes.Bytes.class),
          Map.entry("java.nio.channels.Channels$1", SinkTypes.Bytes.class),
          Map.entry("sun.nio.ch.ChannelOutputStream", SinkTypes.Bytes.class));

  /**
   * What these streams do in turn when a buffer is full. When that happens depends on earlier
   * calls, so nothing is lost if the replay does not do it: the sink above has the content.
   */
  private static final Set<String> OUTPUT =
      Set.of(
          "java.io.FileOutputStream.write",
          "java.net.Socket$SocketOutputStream.write",
          "sun.nio.ch.FileChannelImpl.write",
          "sun.nio.ch.SocketChannelImpl.write");

  /** Crossings whose answers nothing written can change. */
  private static final Set<String> INDEPENDENT = independent();

  private static Set<String> independent() {
    // System has only clocks and the environment, which does not change either.
    Set<String> names = new HashSet<>();
    for (var method : JdkBoundary.methods())
      if (method.category() == Category.CLOCK || method.category() == Category.RANDOM)
        names.add(method.owner());
    return Set.copyOf(names);
  }

  private final Gaps gaps;
  private final Thread owner = Thread.currentThread();
  private final List<Writes.Part> parts = new ArrayList<>();
  // Joined only when a part ends. A long text in small pieces would be copied again and again.
  private final StringBuilder open = new StringBuilder();
  private Writes.@Nullable Part last;
  private int size;
  private final Set<String> streamsBelow = new HashSet<>();

  Sinks(Gaps gaps) {
    this.gaps = gaps;
  }

  /** One recorded sink. */
  record Sink(Sinks all, String path, Gap gap) {
    void text(String text) {
      all.add(this, Writes.Kind.TEXT, text);
    }

    void bytes(byte[] bytes, int from, int length) {
      Objects.checkFromIndexSize(from, length, bytes.length);
      all.add(
          this,
          Writes.Kind.BYTES,
          new String(bytes, from, length, java.nio.charset.StandardCharsets.ISO_8859_1));
    }

    void flush() {
      all.add(this, Writes.Kind.FLUSH, "");
    }

    /** What nobody recorded. */
    Error refuse(String question) {
      return all.gaps.touch(gap, "Asked an output for " + question + ":");
    }
  }

  /** What stands for this unsaved object, or null if it is no known sink. */
  static @Nullable Class<?> kind(HeapNode node) {
    // Without the number the recorder only gave up on it, and it may end in memory.
    return Resources.identity(node).isEmpty() ? null : KINDS.get(node.type());
  }

  Object make(HeapNode node, String path, Gap gap) {
    return SinkTypes.make(node.type(), new Sink(this, path, gap));
  }

  /** The place in the words of a permission, or null if none can name it. */
  static @Nullable String path(String place, Snapshot graph) {
    String path = place.substring(place.indexOf('/') + 1);
    if (path.startsWith("this")) path = "receiver" + path.substring(4);
    for (var field : graph.statics()) {
      String name = "static " + field.declaringClass() + "." + field.name();
      if (path.equals(name) || path.startsWith(name + ".") || path.startsWith(name + "["))
        path =
            "static["
                + field.declaringClass()
                + "::"
                + field.name()
                + "]"
                + path.substring(name.length());
    }
    return path.length() > 400 ? null : "writes/" + path;
  }

  private void add(Sink sink, Writes.Kind kind, String content) {
    if (Thread.currentThread() != owner) throw sink.refuse("writes by another thread");
    // An empty write is no output, and a second flush shows nothing new.
    if (kind != Writes.Kind.FLUSH && content.isEmpty()) return;
    size += content.length();
    if (size > LIMIT) throw sink.refuse("more output than is kept");
    Writes.Part part = last;
    if (part == null || part.kind() != kind || !part.sink().equals(sink.path())) {
      finish();
      last = new Writes.Part(sink.path(), kind, "");
    }
    open.append(content);
  }

  private void finish() {
    Writes.Part part = last;
    // Joined again: the replay may have asked in between what was written so far.
    if (part != null)
      Writes.join(parts, new Writes.Part(part.sink(), part.kind(), open.toString()));
    open.setLength(0);
    last = null;
  }

  /** The program is about to get the next recorded answer. */
  void crossed(MethodRef method) {
    if (INDEPENDENT.contains(method.className())) return;
    finish();
    Writes.join(parts, new Writes.Part("", Writes.Kind.CROSSING, method.toString()));
  }

  /**
   * Whether this crossing only passed on what a sink got, so that the replay has nothing to do for
   * it. There can be no more such streams than sinks: another one belongs to something that the
   * replay does not see, such as a logger.
   */
  boolean passedOn(Interaction crossing) {
    MethodRef method = crossing.method();
    if (!OUTPUT.contains(method.className() + "." + method.name())
        || !(crossing.outcome() instanceof Outcome.Returned)) return false;
    Value receiver = crossing.arguments().roots().get(0);
    if (!(receiver instanceof Value.Ref ref)) return false;
    String identity = Resources.identity(crossing.arguments().nodes().get(ref.node())).orElse(null);
    if (identity == null) return false;
    long used = writes().sinks().size();
    if (used == 0) return false;
    streamsBelow.add(identity);
    return streamsBelow.size() <= used;
  }

  Writes writes() {
    finish();
    Writes all = new Writes(parts);
    // Crossings only matter for their order among writes.
    return all.sinks().isEmpty() ? Writes.NONE : all;
  }
}
