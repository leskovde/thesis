# Contrast

`ContrastSearch.find(source, recording, target, replay, limits)` searches one session.
The recording can contain unrelated methods and failures. Supply a pure target predicate,
for example `Outcome.Returned.class::isInstance` for recovery from a throw,
`OutcomeClass.exact().like(failure.outcome())` to recreate a particular exception type,
or a check on the returned value. Exact returns use canonical graph equality.
`OutcomeClass.expected(condition)` partitions complete outcomes by a user-defined condition.

## What a result supports

1. Require a complete source, outside the target class. Re-observe the original result or
   exception type. This costs one replay. A missing or mismatched baseline stops the experiment.
2. Keep the nearest complete calls to the same method in the target class within the distance
   cutoff, skipping equivalent inputs. Distance counts unequal roots, node headers and slots in
   padded canonical breadth-first order. It costs linear work in the input graphs per comparison.
   A bounded heap keeps the top k, breaking ties by call ID. Renumbering after an edge change can
   inflate distance. This is a ranking heuristic.
3. For each donor, replay the full difference, then partitions and complements at increasing
   granularity, restarting on a hit. Try smaller subsets even after a mismatched crossing.
   Cache trials by subset per donor. The replay budget spans the baseline and all donors.
   Keep the shortest hit, preferring a certificate on ties. A singleton ends the search.
4. If there are no eligible donors, try single edits from complete recordings of this method,
   including non-passing calls, then invented mutations. The seed shuffles ties within priority
   groups. Observed values do not guarantee that the combined state is reachable. The fallback
   indexes edits from the recording in memory and constructs candidate snapshots on demand.

Every actual replay appears in order with the changed snapshot, edits, provenance and response.
`ONE_MINIMAL` certifies that deleting any single selected edit from that donor plan misses the
target, assuming deterministic replay. A singleton uses the reproduced baseline as its deletion.
`BEST_FOUND` means a hit lacks that certificate due to the budget or an incomparable deletion.
`NO_HIT` covers only the candidates tried. Search can miss smaller or disjoint causes.
An input contrast identifies a trigger. It cannot establish a source-level defect by itself.

## Graph and replay contract

`Difference.between(a,b).apply(indices)` uses stable zero-based edit indices. Matching pairs
compatible objects by first corresponding path. Containers align positionally with a common
suffix heuristic for size changes. Map entries are indivisible. Insertions use donor positions,
other edits use source positions. Imported references share one allocation table, including
cycles and back-links to matched source objects. Applying a subset retains the source contents
of matched objects unless independently edited and drops unreachable objects. Applying all
edits reconstructs the donor up to canonical equivalence. There may be shorter alignments.

A snapshot can be structurally valid but violate JVM types, container constraints or program
invariants. The replay adapter must reject failed reconstruction. Only the source's `before`
changes. Its recorded outcome and after-state are historical. The adapter runs each experiment
in isolation and supplies the source's recorded crossing responses and effects in order, only
for identical methods and canonically equal arguments. Changed, extra, missing or incomplete
crossings yield `Replay.NotComparable` with a reason. No real external effects are allowed.
The module supplies the port. The in-process checkout adapter is test-only.

## Reproduction

From the Auto-Debugger root run `./gradlew spotlessApply check --console=plain` with JDK 21.
`ExperimentsTest` prints counts in its Gradle test XML. Each case uses seed 71, 500 passing
records, one failure, the nearest donor and a 100-replay limit. Both strategies count the
baseline. Singleton search takes edits in plan order and stops at the first hit.

| Checkout case | Search replays | Singleton replays | Observed trigger |
|---|---:|---:|---|
| Shipping cache | 7 | 4 | `arg[0].sku` selects a cache entry from the wrong zone |
| Tax truncation | 5 | 5 | `arg[0].cents` crosses a dollar boundary |
| Empty cart | 7 | 7 | `arg[1][0]` inserted |
| Aliased buffers | 4 | 2 | `arg[2]` separated from the source array |
| Stale eligibility | 8 | 7 | `arg[0].policy.eligible` |
| Handling fees | 13 | 8, no hit | Both `arg[0].zone` and `arg[0].packSize` |
| Expired promotion | 20, no hit | 7, no hit | Only the fixed clock crossing affects the result |

These small examples test behaviour. They show no replay-count advantage on singleton causes.
The independent handling faults need two changes. The promotion case checks that a donor's
clock cannot leak into a trial. No production JVM isolation or field performance was measured.
