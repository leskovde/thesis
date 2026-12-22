package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.evidence.Verdict;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The recorded calls that conditions may be tried on, with the judgement of each. It does not
 * depend on a condition, so that many can be tried on it.
 */
public final class Cohort {
  record Judged(CallRecord call, Verdict verdict) {}

  private final MethodRef method;
  private final List<Judged> calls;
  private final int notComparable;

  private Cohort(MethodRef method, List<Judged> calls, int notComparable) {
    this.method = method;
    this.calls = List.copyOf(calls);
    this.notComparable = notComparable;
  }

  /** Replays every call. One that does not reproduce, or cannot be judged, is only counted. */
  public static Cohort of(Program program, List<CallRecord> recorded) {
    if (recorded.isEmpty()) throw new IllegalArgumentException("No recorded calls");
    MethodRef method = recorded.get(0).method();
    List<Judged> judged = new ArrayList<>();
    Set<Long> ids = new HashSet<>();
    for (CallRecord call : recorded) {
      if (!call.method().equals(method) || !ids.add(call.id()))
        throw new IllegalArgumentException("Expected different calls of one method");
      if (!(program.worker().replay(call)
          instanceof cz.cuni.mff.d3s.autodebugger.replay.Verdict.Reproduced)) continue;
      Verdict verdict = program.recorded(call);
      if (verdict != Verdict.NOT_COMPARABLE) judged.add(new Judged(call, verdict));
    }
    return new Cohort(method, judged, recorded.size() - judged.size());
  }

  public MethodRef method() {
    return method;
  }

  public int size() {
    return calls.size();
  }

  public int notComparable() {
    return notComparable;
  }

  List<Judged> calls() {
    return calls;
  }

  List<CallRecord> with(Verdict verdict) {
    return calls.stream().filter(c -> c.verdict() == verdict).map(Judged::call).toList();
  }
}
