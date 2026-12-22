package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.evidence.Report.Ruling;
import cz.cuni.mff.d3s.autodebugger.evidence.Report.Status;
import cz.cuni.mff.d3s.autodebugger.evidence.Rules.Seen;
import cz.cuni.mff.d3s.autodebugger.evidence.Rules.Unsupported;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Decides which claims follow. It judges every trial itself, and runs it again if it can. */
public final class Checker {
  private record Question(int version, long call, Object state, boolean strict) {}

  private final Evidence evidence;
  private final Optional<Rerun> rerun;
  private final Map<Long, CallRecord> calls = new HashMap<>();
  private final List<String> problems = new ArrayList<>();

  private Checker(Evidence evidence, Optional<Rerun> rerun) {
    this.evidence = evidence;
    this.rerun = rerun;
  }

  /** Takes the trials as testimony. */
  public static Report check(Evidence evidence) {
    return new Checker(evidence, Optional.empty()).report();
  }

  /** Runs every trial again. */
  public static Report check(Evidence evidence, Rerun rerun) {
    return new Checker(evidence, Optional.of(rerun)).report();
  }

  /** Without a program at hand this can only take the trials as testimony. */
  public static void main(String[] args) throws IOException {
    Report report = check(EvidenceReader.read(Path.of(args[0])));
    System.out.println(report);
    boolean accepted = report.rulings().stream().allMatch(r -> r.status() == Status.ACCEPTED);
    System.exit(accepted ? 0 : 1);
  }

  private Report report() {
    for (CallRecord call : evidence.calls())
      if (calls.put(call.id(), call) != null) problems.add("two records of call " + call.id());
    List<Seen> trials = new ArrayList<>();
    for (int i = 0; i < evidence.trials().size(); i++) {
      Optional<Seen> seen = believe("trial " + i, evidence.trials().get(i));
      seen.ifPresent(trials::add);
    }
    findContradictions(trials);
    return new Report(
        rerun.isPresent(),
        problems,
        evidence.claims().stream().map(claim -> rule(claim, trials)).toList());
  }

  private Ruling rule(Claim claim, List<Seen> trials) {
    if (!problems.isEmpty())
      return new Ruling(claim, Status.REJECTED, "; the trials are not credible");
    try {
      new Rules(evidence.calls(), trials.stream().filter(Seen::strict).toList()).check(claim);
      return new Ruling(claim, Status.ACCEPTED, "");
    } catch (Unsupported strict) {
      try {
        new Rules(evidence.calls(), trials).check(claim);
        return new Ruling(claim, Status.RELAXED_ONLY, "");
      } catch (Unsupported relaxed) {
        return new Ruling(claim, Status.REJECTED, "; " + relaxed.getMessage());
      }
    }
  }

  /** Judges a trial and runs it again. One that shows nothing complete supports nothing. */
  private Optional<Seen> believe(String name, Trial trial) {
    CallRecord call = calls.get(trial.call());
    if (call == null || trial.version() < 0 || trial.version() >= evidence.versions().size()) {
      problems.add(name + " is about an unknown call or version");
      return Optional.empty();
    }
    boolean usable =
        trial.result() instanceof Trial.Observed seen
            && trial.state().isComplete()
            && seen.after().isComplete()
            && Behaviour.isComplete(seen.outcome());
    Verdict verdict =
        usable
            ? evidence.rule().judge(trial.state(), ((Trial.Observed) trial.result()).outcome())
            : Verdict.NOT_COMPARABLE;
    if (verdict != trial.stated())
      problems.add(name + " is said to be " + trial.stated() + " but is " + verdict);
    if (!usable) return Optional.empty();
    Trial.Observed seen = (Trial.Observed) trial.result();
    Behaviour behaviour = Behaviour.of(seen.outcome(), seen.after());
    if (rerun.isPresent()) {
      Trial.Result again =
          rerun
              .get()
              .run(evidence.versions().get(trial.version()), call, trial.state(), trial.policy());
      if (!(again instanceof Trial.Observed shown)
          || !Behaviour.of(shown.outcome(), shown.after()).equals(behaviour))
        problems.add(name + " did not show the same when it was run again");
    }
    return Optional.of(
        new Seen(
            trial.version(),
            trial.call(),
            CanonicalForm.of(trial.state()),
            behaviour,
            verdict,
            trial.policy() == Trial.Policy.STRICT));
  }

  /** Replays of a call from one state never disagree, so two different answers are false. */
  private void findContradictions(List<Seen> trials) {
    Map<Question, Behaviour> answers = new HashMap<>();
    for (Seen t : trials) {
      Question question = new Question(t.version(), t.call(), t.state(), t.strict());
      Behaviour other = answers.putIfAbsent(question, t.behaviour());
      if (other != null && !other.equals(t.behaviour()))
        problems.add("two trials of call " + t.call() + " from one state disagree");
    }
  }
}
