# Scenarios

Four target applications with one seeded bug each, and a harness that runs them. Stories and ground
truth are in [`stories/`](stories).

| Scenario | Shape | Bug |
|---|---|---|
| [shop](stories/shop/SCENARIO.md) | HTTP server, class hierarchy, shared cache | cache key without the customer |
| [billing](stories/billing/SCENARIO.md) | files, thread pool | cash rounding before VAT |
| [library](stories/library/SCENARIO.md) | JDBC (H2), clock and time zones | return date in the server's zone |
| [warehouse](stories/warehouse/SCENARIO.md) | one thread per zone, mutable state | failed order leaves its draft behind |

The applications are in `src/targets`, in packages `org.example.*` so that an agent excluding
`cz.cuni.mff.d3s.autodebugger` still probes them. `src/fixed` and `src/wrongfix` hold only the one
class per scenario that differs; their class directories go in front of the buggy ones.

## Using the harness

```java
try (RunningTarget target = Launch.of(Scenario.SHOP, Variant.BUGGY).on(Jdk.of(17)).start()) {
  target.startWorkload();          // attach to target.pid() now
  target.pause();
  target.run(4000);                // or a fixed, repeatable number of operations
  target.classPath();              // for replay and fix checking
  target.groundTruth();            // calls of the chosen methods
  target.complaints();             // symptoms the simulated users noticed
}
```

Another module depends on `project(":scenarios")`; the class paths come with it.
`Launch.withJvmOptions` adds options, e.g. for loading an agent at startup.

## Ground truth

Written by the callers of the chosen methods (decorators in the `sim` packages), not by any
recorder. `RecordingText.of(callRecord, sequence)` renders a recording in the same text, so the two
compare with `equals`. Limits: values must be acyclic; lists must be `ArrayList`s; the receiver and
exception stack traces are not included; messages of library exceptions are not included.

With the same seed and the same `run(n)`, two runs give the same multiset of
`GroundTruthCall.withoutScheduling()` (method, arguments at entry and exit, outcome) and the same
complaints by kind. Sequence numbers and threads are not compared: operations of one batch run
concurrently. A continuous workload (`startWorkload`) is the same stream of batches, but how far it
gets depends on timing. Its log grows with the run, roughly megabytes per second.
