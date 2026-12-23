package cz.cuni.mff.d3s.autodebugger.server;

import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent.*;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.stream.Stream;

/** One named recording. Keep searchable rows, never all the object graphs. */
public final class Session {
  public record Coverage(
      String file, int recorded, long dropped, int failed, boolean ended, List<TraceEvent> gaps) {}

  public record Row(
      long id,
      String method,
      long threadId,
      String thread,
      String outcome,
      String detail,
      long nanos,
      boolean complete,
      String caller) {}

  public record Page(Coverage coverage, int total, List<Row> calls) {}

  public record Filter(String method, String outcome, String thread, String text) {
    boolean matches(Row row) {
      return contains(row.method, method)
          && (outcome.isEmpty() || row.outcome.equalsIgnoreCase(outcome))
          && (contains(row.thread, thread) || Long.toString(row.threadId).equals(thread))
          && (text.isEmpty()
              || contains(row.method, text)
              || contains(row.detail, text)
              || contains(row.thread, text)
              || contains(row.caller, text)
              || contains(row.outcome, text)
              || Long.toString(row.id).equals(text));
    }

    private static boolean contains(String haystack, String needle) {
      if (needle.isEmpty()) return true;
      for (int i = 0; i <= haystack.length() - needle.length(); i++)
        if (haystack.regionMatches(true, i, needle, 0, needle.length())) return true;
      return false;
    }
  }

  private final Path file;
  private final BasicFileAttributes indexedFile;
  private final List<Row> rows = new ArrayList<>();
  private final Coverage coverage;
  private final Optional<ImmutableOrder> immutableOrder;
  private final Set<MethodRef> crossings = new HashSet<>();

  public Session(Path path) throws IOException {
    file = path.toRealPath();
    indexedFile = attributes();
    if (!indexedFile.isRegularFile()) throw new IOException("Expected a trace file");
    long dropped = 0;
    int failed = 0;
    boolean ended = false;
    boolean started = false;
    Optional<ImmutableOrder> order = Optional.empty();
    List<TraceEvent> gaps = new ArrayList<>();
    Map<String, String> names = new HashMap<>();
    Set<Long> ids = new HashSet<>();
    try (var events = TraceFile.open(file).events()) {
      var iterator = events.iterator();
      while (iterator.hasNext()) {
        var event = iterator.next();
        if (event instanceof SessionStarted session) {
          if (started || !rows.isEmpty())
            throw new IllegalArgumentException("Expected one session");
          started = true;
          order = session.immutableOrder();
        } else if (event instanceof CallRecorded c) {
          CallRecord call = c.call();
          if (!ids.add(call.id()))
            throw new IllegalArgumentException("Duplicate call ID " + call.id());
          call.interactions().forEach(i -> crossings.add(i.method()));
          String method = call.method().toString();
          String caller = call.caller().className() + "." + call.caller().methodName();
          rows.add(
              new Row(
                  call.id(),
                  names.computeIfAbsent(method, k -> k),
                  call.threadId(),
                  names.computeIfAbsent(call.threadName(), k -> k),
                  call.outcome().getClass().getSimpleName(),
                  call.outcome() instanceof Outcome.Threw t ? t.type() : "",
                  call.durationNanos(),
                  call.isComplete(),
                  names.computeIfAbsent(caller, k -> k)));
        } else if (event instanceof CallsDropped d) {
          dropped = Math.addExact(dropped, d.count());
          gaps.add(d);
        } else if (event instanceof ProbeFailed) {
          failed++;
          gaps.add(event);
        } else if (event instanceof SessionEnded end) {
          ended = started && end.recordedCalls() == rows.size() && end.droppedCalls() >= dropped;
          dropped = Math.max(dropped, end.droppedCalls());
          if (iterator.hasNext()) throw new IllegalArgumentException("Data after session end");
        }
      }
    }
    checkFile();
    immutableOrder = order;
    coverage =
        new Coverage(
            file.getFileName().toString(), rows.size(), dropped, failed, ended, List.copyOf(gaps));
  }

  private BasicFileAttributes attributes() throws IOException {
    return Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
  }

  // A later detail read must still describe the file whose rows and gaps we indexed.
  private void checkFile() {
    try {
      var now = attributes();
      if (now.isRegularFile()
          && Objects.equals(indexedFile.fileKey(), now.fileKey())
          && indexedFile.size() == now.size()
          && indexedFile.lastModifiedTime().equals(now.lastModifiedTime())) return;
    } catch (IOException e) {
      throw new IllegalStateException("Recording unavailable. Reopen the trace.", e);
    }
    throw new IllegalStateException("Recording changed. Reopen the trace.");
  }

  public Coverage coverage() {
    checkFile();
    return coverage;
  }

  public Set<MethodRef> crossings() {
    return Set.copyOf(crossings);
  }

  /** How the recorded JVM iterated {@code Set.of} and {@code Map.of}, for every replay. */
  public Optional<ImmutableOrder> immutableOrder() {
    return immutableOrder;
  }

  public Page page(Filter filter, int offset, int limit) {
    checkFile();
    if (offset < 0 || limit < 1 || limit > 500)
      throw new IllegalArgumentException("Use offset >= 0 and limit 1–500");
    int total = 0;
    List<Row> items = new ArrayList<>();
    for (Row row : rows)
      if (filter.matches(row)) {
        if (total >= offset && items.size() < limit) items.add(row);
        total++;
      }
    return new Page(coverage, total, items);
  }

  /** Caller closes the stream, including on early return. */
  public Stream<CallRecord> calls() {
    checkFile();
    return TraceFile.open(file)
        .events()
        .filter(CallRecorded.class::isInstance)
        .map(CallRecorded.class::cast)
        .map(CallRecorded::call)
        .onClose(this::checkFile);
  }

  public CallRecord call(long id) {
    try (var records = calls()) {
      return records
          .filter(c -> c.id() == id)
          .findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Call " + id + " was not recorded"));
    }
  }
}
