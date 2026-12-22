# Contrast

`ContrastSearch.find(source, recording, target, replay, limits)` searches one session.
The recording can contain unrelated methods and failures. The same deterministic `Judgement` sees each recorded donor's own input and outcome,
and each replay's actual input and observed outcome. It must ignore graph numbering.
It can abstain with `NOT_COMPARABLE` outside its domain. Abstentions cannot qualify
a donor, validate a baseline or certify that deleting an edit loses the target.

- With an invariant, use `Judgement.invariant((before, outcome) -> ...)`. A hit establishes
  satisfaction of that invariant on that input. A necessary condition can miss other errors.
- With a pure reference or proposed fix, use `Judgement.agreesWith(before -> ...)`. This tests
  agreement on that input, using canonical return equality or equal exception type.
  An incomplete reference abstains. Agreement alone cannot establish reference correctness.
  The caller supplies reference evaluation. Budget counts calls to the replay port only.
- Without an oracle, `Judgement.outcome(Outcome.Returned.class::isInstance)` tests for normal
  return and `OutcomeClass.exact().like(failure.outcome())` can test for a specific throw.
  These support behavioural distinctions only. There is no default notion of a correct return.

In the tax regression, the failure at 99 cents returns 0 instead of 10. A fixed target of 10
accepts the edit to 150 cents even though the correct tax there is 15. Both the invariant and
the reference exclude that donor and reject the same edit when replayed as a synthetic
neighbour. They accept 200 cents yielding 20. This demonstrates agreement at the new input,
without locating the faulty arithmetic.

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

## Specificity across two inputs

A passing input might simply avoid the failing branch. Test whether the same value
transition separates the classes against a second background. This costs at most two
replays from the unused budget and leaves search minimality unchanged.

For a donor hit with one primitive field or argument edit, look among the first 16 ranked
calls within the distance cutoff, independently of how many plans were searched. Choose
the first different donor ID with a different input from the forward hit that permits the
exact inverse at the same path and primitive type. Use a unique inverse in the control-to-source
difference and require that applying it alone yields a different input from the source.
This avoids counting the original pair twice. Skip synthetic, structural and multi-edit
hits because a portable inverse would require additional matching assumptions.

Replay the selected control unchanged using **its own** ambient state and crossing tape.
Only if it reproduces its recorded outcome class and is judged HIT, replay it again with
the inverse. Keep both trials including negative and incomparable observations. Never
try another control after seeing a response. If fewer than two replays remain, skip the pair.

Given the judgement, verify the following from the trials. The verdict of each observed
execution uses its own before-state. Incomparable trials cannot witness either class.

- `NONE` means no accepted forward pair.
- `FORWARD_ONLY` means a reproduced source MISS and an accepted HIT on an edited source,
  without a qualifying second pair. Inspect the final trials to distinguish missing evidence
  from an inverse that still passes. The chosen HIT is the first shortest hit in the selected
  plan. For a singleton the search stops at the first one.
- `REVERSED` requires the forward pair plus trailing CONTROL and INVERSE trials with the
  same control ID, different from the forward donor. Recompute both within-pair differences.
  They must each be exactly one primitive edit on the same path with swapped endpoints.
  The two HIT inputs must be canonically distinct, as must the two MISS inputs. CONTROL
  must be HIT and INVERSE must be MISS. The two misses must both return or both throw
  the same exception type. A new exception cannot corroborate a wrong return.

The finding concerns two observed backgrounds. It cannot distinguish a defect from a
reliable way to avoid one, identify the faulty line, or estimate a population frequency.
In particular, changing 99 to 100 cents avoids truncation. Reversing this edit on a
second taxable account exposes disagreement again. The same inverse on a tax-exempt
account preserves agreement and gives only forward evidence.

## Graph and replay contract

`Difference.between(a,b).apply(indices)` uses stable zero-based edit indices. Matching pairs
compatible objects by first corresponding path. Containers align positionally with a common
suffix heuristic for size changes. Map entries are indivisible. Insertions use donor positions,
other edits use source positions. Imported references share one allocation table, including
cycles and back-links to matched source objects. Applying a subset retains the source contents
of matched objects unless independently edited and drops unreachable objects. Applying all
edits reconstructs the donor up to canonical equivalence. There may be shorter alignments.

Edits of one JDK object belong together (`Difference.units`). A list has a size and an array, a tree map
has an order: changing a part gives a state that cannot exist. A trial that would do so is not run and
counts as NOT_COMPARABLE, so a contrast that needs several such edits is never called one-minimal.
Elements that a list merely holds stay separate, and so do entries of hash maps. `Neighbours` changes
such objects by whole units of a donor, or by removing the last element of an `ArrayList`. Not covered:
keys whose order an application class defines, and rules that an application class has for itself.

A snapshot can be structurally valid but violate JVM types, container constraints or program
invariants. The replay adapter must reject failed reconstruction. Only the replayed record's `before`
changes. Its recorded outcome and after-state are historical. The adapter runs each experiment
in isolation and supplies that record's crossing responses and effects in order, only
for identical methods and canonically equal arguments. Changed, extra, missing or incomplete
crossings yield `Replay.NotComparable` with a reason. No real external effects are allowed.
This is the STRICT policy, required for unchanged baselines and controls. The optional
MATCH_RECORDED policy for interventions allows unused crossings and reordering across
distinct argument keys, preserving FIFO within keys (per method for parameterless
calls). The policy travels with every success and failure. Relaxed findings are conditional
on that policy and cannot serve as evidence of strict reproduction.
The module supplies the port. The in-process checkout adapter is test-only.

## Reproduction

From the Auto-Debugger root run `./gradlew spotlessApply check --console=plain` with JDK 21.
`ExperimentsTest` prints counts in its Gradle test XML. Each case uses seed 71, 500 passing
records, one failure, the nearest donor and a 100-replay limit. All strategies count the
baseline. Singleton search takes edits in plan order and stops at the first hit.
Fields follow the alphabetical layout required by the replayer, which affects search order.
The hybrid tries singletons first for plans of at most eight edits, then partitions
with cached singleton observations. These counts exclude follow-up specificity trials.

| Checkout case | Edits | Search | Singleton | Hybrid | Observed trigger |
|---|---:|---:|---:|---:|---|
| Shipping cache | 6 | 7 | 6 | 6 | `arg[0].sku` selects a cache entry from the wrong zone |
| Tax truncation | 6 | 4 | 2 | 2 | `arg[0].cents` crosses a dollar boundary |
| Empty cart | 8 | 7 | 7 | 7 | `arg[1][0]` inserted |
| Aliased buffers | 7 | 4 | 2 | 2 | `arg[2]` separated from the source array |
| Stale eligibility | 6 | 8 | 7 | 7 | `arg[0].policy.eligible` |
| Handling fees | 7 | 14 | 8, no hit | 17 | Both `arg[0].zone` and `arg[0].packSize` |
| Expired promotion | 6 | 20, no hit | 7, no hit | 20, no hit | Only the fixed clock crossing affects the result |

Specificity added two replays each for tax and stale eligibility, both REVERSED.
Shipping had no eligible control among the first 16. The structural and two-edit
cases remained FORWARD_ONLY. The clock case had strength NONE.

The hybrid saved three replays overall (61 versus 64) but increased the two-fault
case from 14 to 17. It remains a test-only comparison. With a 14-replay budget,
those extra probes could cost a minimality certificate. These small examples test behaviour. They show no replay-count advantage on singleton causes.
The independent handling faults need two changes. The promotion case checks that a donor's
clock cannot leak into a trial. See [experiment](../experiment/README.md) for the child JVM comparison.

Static fields use `static[declaring.Class::name]` paths and share the argument graph.
Matching and distance merge the two sorted sets by qualified name. A missing field
costs one mismatch, as does a changed field value. Difference represents changes of
recording coverage explicitly. Only donors with the same captured field names can
supply a plan. Neighbours never insert or delete a static entry point.

## Portable transcripts

[Evidence](../evidence/README.md) states edits in full, as `Difference.place` gives them, so
checking a claim does not need this algorithm. It is described here for those who want to
repeat a search. Plan order is as follows.

1. Canonicalise both snapshots. Pair positional roots first, then static fields by
   qualified name. Expand compatible node pairs in breadth-first discovery order.
   Accept a pair of references only when both nodes are still unmatched, kinds and
   runtime types agree and instance field layouts agree in order and qualified name.
   For leaves other than text require identical contents. Walk instance fields in order,
   arrays by index and map entries in iteration order, key before value.
2. For unequal sequence lengths preserve the longest equal suffix using raw canonical
   values (whole entry pairs for maps), align the remaining prefix by position and
   insert or delete the excess just before the suffix. Equal lengths align by position.
   For static fields merge by sorted class and name. Only aligned slots can match nodes.
3. Translate matched donor references to source IDs. Append all unmatched donor nodes
   in canonical donor order with their edges translated through this same mapping.
   Walk pairs again in the same order. Emit one edit per changed slot, whole map entry
   or changed text node after translation. Emit inserted and deleted slots individually.
   No separate edits are emitted inside imports. For a selected subset, splice against
   original positions, retain all other source contents, then canonicalise.
4. Root paths are `receiver` or `arg[i]` with the receiver excluded from argument
   numbering. Static paths are `static[Class::field]`. Append `.field` for direct fields
   or `.DeclaringClass::field` for inherited fields. Append `[i]` for arrays and entries,
   then `.key` or `.value` when following an entry edge. Use the first matched path
   for shared nodes. Plan indices identify edits even if display paths coincide.

## Separate contrasts

Use the fifth Limits argument `Mode.SEPARATE` to search beyond the first
contrast. The four-argument constructor retains the original experiment.
For each measured hit, keep its donor, trial and deletion certificate if
available. The best field still names a shortest measured change. Only that
change is considered for reversal if two trials remain.

A place is a direct slot of a canonical source node (or a root or static
slot). Aliases of the same owner count once. Text is one site on the string
node. Distinguish multiple insertions at a boundary by ordinal. Blocking a
slot fixes its direct value in the source plan. The referenced object's
contents can still change, and a different edit can disconnect the owner.
With no passing donor the fallback blocks single human-readable paths,
trying observed neighbours before invented ones.

Each pending block must hit every already discovered set of places. Extend
it by each single place of the first set it misses. For a block satisfying
all constraints, try each donor's remaining full difference in rank order.
If none hits, enumerate the remaining subsets by increasing cardinality,
then donor rank and plan order. A miss or incomparable trial never prunes
its subsets. Minimise a hit and branch again. Reuse trials by donor and
subset. Nonmonotone outcomes are allowed. A one-minimal result can have a
smaller passing proper subset even though every one-edit deletion missed.

The stop reason is search testimony. DONOR_PLANS_FINISHED means every
unblocked subset of the selected plans has been tried or covered by a
previous search of that subset. No other flip was observed outside the
reported place sets and their supersets. This does not cover alternative
values at those same places, mixed donors, unselected donors, or outcomes
of incomparable replays. REPLAY_LIMIT and BLOCK_LIMIT (4,096 scheduled
blocks) leave work potentially untried. NEIGHBOURS_FINISHED covers only
the generated single edits at unblocked paths. Every flip gets its own
evidence claim. No claim asserts completeness or reachability.
