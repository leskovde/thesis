# Check a change before merging

Run from `autodebugger/` on JDK 21. Keep the recording, report and evidence private.

```sh
./gradlew :cli:installDist --max-workers=2
A=cli/build/install/autodebugger/bin/autodebugger
"$A" gate orders.adbg --old app.jar --new fixed:app.jar --predicates rules.jar \
  --method 'shop.Calculator#totals' \
  --before 'shop.Calculator#totals=rules.Checks#balanced' \
  --after 'shop.Calculator#totals=rules.Checks#balanced' \
  --permission 'shop.Calculator#totals=rules.Checks#cash,rules.Checks#bill' \
  --output orders.adce --json
"$A" check orders.adce --old app.jar --new fixed:app.jar
```

The exit code is 0 for ACCEPT and 4 for STOP. Invalid arguments and execution failures also
return nonzero. The default evidence path is `<trace>.gate.adce`. Give a new path on each run.
The JSON document contains the report and the evidence path. Longs are decimal strings.

Use the platform class path separator. Put overlays first. Use explicit directories and JARs.
The gate refuses indirect paths in JAR manifests. Use fixed, trusted files throughout a check.
Replay is for cooperative programs and does not sandbox hostile code.

Repeat `--method` to select methods. By default all recorded methods are selected.
A short name selects all overloads. For a contract or permission it must identify one recorded
method. A JVM descriptor, as in `shop.Discount#band(I)I`, always identifies one overload.
Repeat `--before` and `--after` to give the complete old and new sets of contracts. A
refactoring omits `--permission`. At most one method can have permission to change.

## Predicates

The predicates run on the **old** path followed by `--predicates`, in a separate worker.
This keeps the patch from changing the meaning of the checks. Use distinct names for old and
replacement predicates so both can run. Give the name of a single static boolean method.
The gate pins its declaring class with SHA-256 and the child checks the bytes it loads.
Append `@<sha256>` to a predicate name to require a previously saved digest. Keep the old
contract list, classes and their dependencies under separate control. The gate cannot know
that someone omitted an old contract or changed an unpinned dependency.

A contract and the second predicate of the permission have the same signature.

```java
static boolean balanced(Object[] before, Object result, Throwable thrown, Object[] after) {
  return thrown == null && result instanceof Totals t
      && t.net() + t.vat() + t.rounding() == t.payable();
}
```

Slot 0 is the receiver, followed by the arguments and then the recorded static values in
snapshot order. Before, result or exception, and after are separate graphs. Test aliases
within a graph only. A void return gives null for both result and thrown. The first predicate
of the permission takes the original arguments, for example `static boolean cash(Order order)`.
It can instead use the full signature. It receives only the before graph, nulls and an empty
after array. Reading a gap, timing out or throwing gives no answer.

Every comparable new execution must satisfy its method's active contracts. Inside the permission
the required predicate must hold even if the result did not change. Outside it the entire
observed behaviour must stay the same. A changed crossing fails strict replay. A missing
answer, an unfaithful baseline or a failed comparison blocks acceptance. The CLI counts losses
and probe failures throughout the session, even when selecting a subset of calls.

## What the report means

* The gate returns all objections. For the first call-specific objection it gives the call ID,
  the input and both observations, including the first difference where available. A missing
  call or an unexecuted method has no honest offending example.
* The ratchet recognises inclusion of the old pinned predicates in the new set. For each removed
  predicate it tries every recorded behaviour of that method, then mutations of the first three.
  A rejection by the removed predicate and acceptance by the entire new set gives a witness.
  A synthetic witness may be unreachable. With no witness the answer is UNKNOWN. Both stop.
* Each predicate is tried against the original calls where it applies. On the first three it
  also faces small edits from the contrast module. A scope gets up to 12 input edits per call.
  A postcondition gets up to 16 result edits or 8 exception edits, a different failure where
  available, and up to 8 edits to the state after. Graphs over 4,096 nodes and slots combined skip the edit search.
  The report separates rejections on original calls and on mutations. A missing answer never
  counts as a rejection. A predicate must reject something, and required must reject at least
  one mutation of the new behaviour. This is a weak test. A check that only rejects exceptions
  can still miss a wrong amount. The billing test demonstrates this on a patch that adds one
  heller per cash line.
* Method comparison rebuilds each method with its own constant pool, omitting debug records and
  stack frames. Entry probes run during invocation in the new worker. Restoration does not earn
  coverage. An added constructor, bridge or helper also needs an entry. This measures no branch
  coverage. Removed signatures, fields and hierarchy changes appear in the report. Replay stops
  on incompatible recorded layouts. Removed code with no recorded dependency, class metadata,
  resources and behaviour outside the replay boundary can escape detection.
* `Calls` supplies one batch of calls and losses. A generator can supply the same records with
  the observed original results. The gate retains the batch and observations in memory.

## Evidence

The existing `ChangesExactly` claim covers old reproduction and exactly which listed comparable
calls changed under strict replay. The checker can rerun both class paths. With no rerun the
observations are testimony. For untouched gaps the claim is wrapped in `WithGaps`. Uncomparable
calls have no claim. The checker can accept a change claim even when the gate stops the patch.

To check the whole decision independently we still need the trusted selection and trace totals,
class path identities and method coverage, both sets of pinned contracts, the permission, and
replayable predicate trials including mutations and ratchet witnesses. A checker would have to
recompute these facts and apply the decision. The current evidence format is unchanged.

Run `./gradlew :gate:test --max-workers=2` for the live billing and shop examples. Both use seed 1.
