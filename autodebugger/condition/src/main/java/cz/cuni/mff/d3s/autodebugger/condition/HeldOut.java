package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A recording that only scores conditions. It is a file of its own, and this class hands out counts
 * and never a call, so neither the refuter nor an author can use one by accident.
 */
public final class HeldOut {
  /**
   * How a condition did on the calls of this file.
   *
   * @param alreadySeen calls left out because the refuter had one with an equal state before
   */
  public record Score(Tally tally, int alreadySeen) {}

  private final Path file;

  private HeldOut(Path file) {
    this.file = file;
  }

  public static HeldOut open(Path heldOut, Path development) throws IOException {
    if (Files.isSameFile(heldOut, development))
      throw new IllegalArgumentException("The held-out calls need a recording of their own");
    return new HeldOut(heldOut);
  }

  /**
   * One pass over the file for all conditions. The recorded outcome is judged, nothing replayed.
   */
  public List<Score> score(Program program, Cohort development, List<ConditionWorker> conditions) {
    Set<Snapshot> seen = new HashSet<>();
    development.calls().forEach(c -> seen.add(CanonicalForm.of(c.call().before())));
    List<Tally> tallies = new ArrayList<>(Collections.nCopies(conditions.size(), Tally.EMPTY));
    int alreadySeen = 0;
    try (var events = TraceFile.open(file).events()) {
      Iterator<CallRecord> calls =
          events
              .filter(TraceEvent.CallRecorded.class::isInstance)
              .map(event -> ((TraceEvent.CallRecorded) event).call())
              .filter(call -> call.method().equals(development.method()))
              .iterator();
      while (calls.hasNext()) {
        CallRecord call = calls.next();
        if (seen.contains(CanonicalForm.of(call.before()))) {
          alreadySeen++;
          continue;
        }
        Verdict verdict = call.isComplete() ? program.recorded(call) : Verdict.NOT_COMPARABLE;
        for (int i = 0; i < conditions.size(); i++) {
          Optional<Boolean> holds =
              verdict == Verdict.NOT_COMPARABLE
                  ? Optional.empty()
                  : conditions.get(i).ask(call, call.before()).holds();
          tallies.set(i, tallies.get(i).with(verdict, holds));
        }
      }
    }
    int left = alreadySeen;
    return tallies.stream().map(tally -> new Score(tally, left)).toList();
  }
}
