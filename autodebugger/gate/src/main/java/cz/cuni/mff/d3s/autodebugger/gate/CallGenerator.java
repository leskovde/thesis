package cz.cuni.mff.d3s.autodebugger.gate;

import cz.cuni.mff.d3s.autodebugger.fixcheck.Recording;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.net.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

/** The generator sees a budget and a small prefix of each method's calls. It never sees a patch. */
public final class CallGenerator {
  private CallGenerator() {}

  public record MethodStats(
      MethodRef method,
      List<Long> examples,
      int requested,
      int generated,
      int distinct,
      int novel,
      int threw,
      int keptThrows,
      int discardedThrows,
      int shortfall,
      int unavailable,
      Optional<String> firstFailure) {}

  public record Summary(
      long seed,
      int exampleLimit,
      boolean includeThrows,
      List<MethodStats> methods,
      long elapsedNanos) {}

  public record Batch(Recording read, Summary summary) implements Calls {
    @Override
    public List<Policy.Shortfall> shortfalls() {
      return summary.methods().stream()
          .filter(m -> m.shortfall() > 0)
          .map(m -> new Policy.Shortfall(m.method(), m.requested(), m.generated()))
          .toList();
    }
  }

  private static final class Budget {
    private int count;
    private final List<CallRecord> examples = new ArrayList<>();
  }

  private record Template(CallRecord call, Variations inputs) {}

  public static Batch generate(
      Recording source, List<Path> oldPath, Duration timeout, int exampleLimit, long seed)
      throws IOException {
    return generate(source, oldPath, timeout, exampleLimit, seed, false);
  }

  public static Batch generate(
      Recording source,
      List<Path> oldPath,
      Duration timeout,
      int exampleLimit,
      long seed,
      boolean includeThrows)
      throws IOException {
    if (exampleLimit < 1 || exampleLimit > 5)
      throw new IllegalArgumentException("Expected 1 to 5 examples per method");
    long start = System.nanoTime();
    String original = Binding.path(oldPath);
    Map<MethodRef, Budget> budgets = new LinkedHashMap<>();
    for (var call : source.calls()) {
      var budget = budgets.computeIfAbsent(call.method(), m -> new Budget());
      budget.count++;
      if (budget.examples.size() < exampleLimit) budget.examples.add(call);
    }
    List<CallRecord> generated = new ArrayList<>();
    List<MethodStats> stats = new ArrayList<>();
    List<String> problems = new ArrayList<>();
    List<URL> urls = new ArrayList<>();
    for (var p : oldPath) urls.add(p.toUri().toURL());
    try (var path =
            new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
        var old =
            new Replayer(
                oldPath, source.crossings(), timeout, oldPath, Set.of(), source.immutableOrder())) {
      for (var entry : budgets.entrySet()) {
        var method = entry.getKey();
        var summary =
            draw(
                method,
                entry.getValue(),
                generated,
                old,
                path,
                new Random(seed ^ method.toString().hashCode()),
                includeThrows);
        stats.add(summary);
      }
    }
    if (!original.equals(Binding.path(oldPath)))
      problems.add("Old classes changed during generation");
    return new Batch(
        new Recording(generated, source.crossings(), 0, problems, source.immutableOrder()),
        new Summary(
            seed, exampleLimit, includeThrows, List.copyOf(stats), System.nanoTime() - start));
  }

  private static MethodStats draw(
      MethodRef method,
      Budget budget,
      List<CallRecord> output,
      Replayer old,
      URLClassLoader path,
      Random random,
      boolean includeThrows)
      throws IOException {
    List<Template> pool = new ArrayList<>();
    Set<Snapshot> examples = new HashSet<>();
    for (var c : budget.examples) {
      examples.add(c.before());
      pool.add(new Template(c, new Variations(c.before(), path)));
    }
    int start = output.size(), threw = 0, unavailable = 0, novel = 0;
    int requested = budget.count;
    int keptThrows = 0;
    Set<Snapshot> seen = new HashSet<>();
    Optional<String> failure = Optional.empty();
    // Try fresh edits first. On a small finite domain, sample with replacement and report it.
    int misses = 0;
    for (long i = 0;
        i < Math.max(64L, 10L * requested) && output.size() - start < requested && !pool.isEmpty();
        i++) {
      boolean initial = i < pool.size();
      var t = pool.get((int) (i % pool.size()));
      var base = t.call();
      var before = base.before();
      if (misses >= 12 && !seen.isEmpty()) {
        base = output.get(start + random.nextInt(output.size() - start));
        before = base.before();
      } else if (!initial) {
        for (int j = 0; j < 12; j++) {
          before = t.inputs().sample(random);
          if (!seen.contains(before)) break;
        }
      }
      var result = old.observe(new Neighbour(base, before));
      if (result instanceof Observation.NotComparable refusal) {
        if (failure.isEmpty()) failure = Optional.of(refusal.reason());
        if (refusal.reason().startsWith("Replay timeout")
            || refusal.reason().startsWith("Worker failure")) pool.remove(t);
        unavailable++;
        misses++;
      } else {
        var observed = (Observation.Observed) result;
        if (observed.outcome() instanceof Outcome.Threw error) {
          threw++;
          if (!includeThrows) {
            if (failure.isEmpty()) failure = Optional.of(error.type());
            misses++;
            continue;
          }
          keptThrows++;
        }
        output.add(record(output.size() + 1L, base, before, observed));
        if (seen.add(before) && !examples.contains(before)) novel++;
        misses = 0;
      }
    }
    return new MethodStats(
        method,
        budget.examples.stream().map(CallRecord::id).toList(),
        requested,
        output.size() - start,
        seen.size(),
        novel,
        threw,
        keptThrows,
        threw - keptThrows,
        requested - (output.size() - start),
        unavailable,
        failure);
  }

  private static CallRecord record(
      long id, CallRecord source, Snapshot input, Observation.Observed seen) {
    return new CallRecord(
        id,
        OptionalLong.empty(),
        source.method(),
        0,
        "generated",
        0,
        0,
        new CallSite("Generated", "sample", "", 0),
        source.ambient(),
        input,
        source.interactions(),
        seen.outcome(),
        seen.after(),
        source.losses());
  }
}
