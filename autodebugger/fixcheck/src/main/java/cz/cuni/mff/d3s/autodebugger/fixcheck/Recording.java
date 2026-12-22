package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Predicate;

public record Recording(
    List<CallRecord> calls,
    Set<MethodRef> crossings,
    long dropped,
    List<String> problems,
    Optional<TraceEvent.ImmutableOrder> immutableOrder) {
  public Recording(
      List<CallRecord> calls, Set<MethodRef> crossings, long dropped, List<String> problems) {
    this(calls, crossings, dropped, problems, Optional.empty());
  }

  public Recording {
    calls = List.copyOf(calls);
    var all = new HashSet<>(crossings);
    for (CallRecord call : calls) call.interactions().forEach(i -> all.add(i.method()));
    crossings = Set.copyOf(all);
    problems = List.copyOf(problems);
    if (dropped < 0) throw new IllegalArgumentException("Negative drop count");
    if (calls.stream().map(CallRecord::id).distinct().count() != calls.size())
      throw new IllegalArgumentException("Duplicate call ID");
  }

  public static Recording read(Path file, Predicate<MethodRef> selected) {
    List<CallRecord> calls = new ArrayList<>();
    Set<MethodRef> crossings = new HashSet<>();
    List<String> problems = new ArrayList<>();
    long allCalls = 0, allDropped = 0, dropped = 0;
    boolean started = false, ended = false;
    Optional<TraceEvent.ImmutableOrder> order = Optional.empty();
    try (var events = TraceFile.open(file).events()) {
      var cursor = events.iterator();
      while (cursor.hasNext()) {
        var event = cursor.next();
        if (ended) throw new IllegalArgumentException("Events after end of session");
        if (event instanceof TraceEvent.SessionStarted session) {
          order = session.immutableOrder();
          if (started || allCalls > 0)
            throw new IllegalArgumentException("Unexpected session start");
          started = true;
        } else if (event instanceof TraceEvent.CallRecorded recorded) {
          allCalls++;
          var call = recorded.call();
          // A new call site might reach a boundary that only another record encountered.
          call.interactions().forEach(interaction -> crossings.add(interaction.method()));
          if (!selected.test(call.method())) continue;
          calls.add(call);
        } else if (event instanceof TraceEvent.CallsDropped loss) {
          if (loss.count() < 0) throw new IllegalArgumentException("Negative drop count");
          allDropped = Math.addExact(allDropped, loss.count());
          if (selected.test(loss.method())) dropped = Math.addExact(dropped, loss.count());
        } else if (event instanceof TraceEvent.ProbeFailed failure
            && selected.test(failure.method())) {
          problems.add("Failed probe " + failure.method() + " " + failure.reason());
        } else if (event instanceof TraceEvent.SessionEnded end) {
          ended = true;
          if (end.droppedCalls() > allDropped)
            dropped = Math.addExact(dropped, end.droppedCalls() - allDropped);
          if (end.recordedCalls() != allCalls || end.droppedCalls() != allDropped)
            problems.add("Session totals disagree with the event stream");
        }
      }
    }
    if (!started || !ended) problems.add("Incomplete recording session");
    if (calls.isEmpty()) problems.add("No matching recorded calls");
    return new Recording(calls, crossings, dropped, problems, order);
  }
}
