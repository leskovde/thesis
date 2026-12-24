# A gate for Java changes

Run from `autodebugger/` on JDK 21. Keep the recording, report and evidence private.

```sh
./gradlew :cli:installDist --max-workers=2
A=cli/build/install/autodebugger/bin/autodebugger
"$A" gate orders.adbg --old app.jar --new fixed:app.jar --predicates rules.jar \
  --method 'shop.Calculator#totals' \
  --before 'shop.Calculator#totals=rules.Checks#balanced' \
  --after 'shop.Calculator#totals=rules.Checks#balanced' \
  --after 'shop.Calculator#totals=rules.Checks#correct' \
  --permission 'shop.Calculator#totals=rules.Checks#repair' --allow outcome/return \
  --output orders.adce --save-known accepted.txt --json
"$A" check orders.adce --old app.jar --new fixed:app.jar
```

Exit 0 means ACCEPT, 4 means STOP. Invalid arguments and execution failures also return nonzero.
JSON contains the report and evidence path. Longs are decimal strings. The default evidence path
is `<trace>.gate.adce`. Give new output paths. The gate never merges code or grants approvals.

Put overlays first. Use explicit directories and JARs, separated by the platform class path
separator. Indirect paths in JAR manifests are refused. Keep inputs fixed while checking.
Replay assumes trusted files and cooperative programs.

Repeat `--method` to select methods. By default all recorded methods are selected.
A short name selects all overloads. For a contract or permission it must identify one recorded
method. A JVM descriptor, as in `shop.Discount#band(I)I`, always identifies one overload,
even for a method with no calls. Repeat `--before` and `--after` to give the complete old and
new sets of contracts. A refactoring omits `--permission` and `--allow`.

## One JSON request

`autodebugger gate --input request.json` reads one object and emits JSON. This replaces all
other options except `--json`. Paths are relative to the request file. Class paths are arrays
in search order. Only `recording`, `old` and `new` are required. Unknown and duplicate keys fail.
The string forms of methods, contracts and pins match the command line.

```json
{
  "recording": "orders.adbg",
  "old": ["app.jar"],
  "new": ["fixed", "app.jar"],
  "predicates": ["rules.jar"],
  "methods": ["shop.Calculator#totals"],
  "before": ["shop.Calculator#totals=rules.Checks#balanced"],
  "after": ["shop.Calculator#totals=rules.Checks#balanced", "shop.Calculator#totals=rules.Checks#correct"],
  "permissions": [
    {"method": "shop.Calculator#totals", "relation": "rules.Checks#repair", "allow": ["outcome/return"]}
  ],
  "output": "orders.adce",
  "saveKnown": "accepted.txt"
}
```

Add `"known": "accepted.txt"` to a later request. Give each run new output files.

## Calls that the old version does not repeat

Another thread can change a shared object, such as a cache, while a call is being recorded. A replay of the
call alone cannot give the recorded state. The gate then replays the call on the old version once more, in
another JVM. If both replays agree in outcome and state after, they become the baseline, and the call is
*re-based*. The new version, the permission and the contracts are compared with this baseline. A replay that
reads a gap, misses or adds a crossing, times out or differs from the other one still stops the change.
The second replay runs only for calls that diverge. `fixcheck` never re-bases.

A call also counts as disturbed if the old version replays it as recorded except for values that a lambda
captured, where the call never used that lambda. The replayer alone would accept such a call, the checker
does not. No other refusal of the checker leads to re-basing.

`baseline.rebased` in the JSON report gives for each method the number of compared calls and the re-based
ones, with their IDs and the first difference: its path, the recorded value (`before`) and the replayed one
(`after`). `baseline.warnings` names each method where more than half of the compared calls are re-based.
A warning stops nothing. `baseline.underStrictRule` is the decision if the same calls had stopped the
change, as `INCOMPARABLE` with the detail `UNFAITHFUL`, or `UNKNOWN` for values behind an unread lambda.
Trials of predicates may have used re-based calls, so under the strict rule other objections could differ,
but any re-based call means STOP. The text output shows both decisions. `--strict-recording`, or `"strictRecording": true`, switches re-basing off.
Generated calls are always strict: no other thread took part in them.

What a re-based row says is less than it seems:

- It compares both versions on an input that occurred. It says nothing about the recorded run, nor about what
  either version does while other threads interfere.
- **The gate does not know why a call diverged.** A wrong `--old`, a recording made with another
  version, or state that the recorder missed look the same if the replays agree. If most calls of a
  method are re-based, or `outcome` differs where only a cache should, look at the class path first.
- An old recording therefore passes after an accepted change of behaviour, where the strict rule asks
  for a new one.
- The evidence holds both replays of the old version. The checker compares them more strictly than the
  replayer, for example with the order of `Set.of`. If they differ there, the row is UNKNOWN and the change
  stops, though the call is still listed as re-based.

## Calls that write to a file or socket

The old and new version are compared in what they
[write](../replayer/README.md#outputs-that-the-state-before-holds). The recording does not say what was written.
So the old version is replayed twice for each call that writes, and a call whose two replays differ stops the
change. `baseline.written` in the JSON report lists each output and the calls that wrote to it. A call that
changed only in this is in no claim of the evidence, and the notes say so.

A call during which the recorded JVM had to empty a full buffer still stops: its record has a write to an
unsaved file, and the checker of the evidence takes such a record for incomplete.

## Generated calls for arm C

Add `"generate": 5, "seed": 1` to the request, or `--generate 5 --seed 1` on the command line.
The limit is 1–5, and the default generator seed is 1. Without `generate` the gate uses
recorded calls. For the second variant, add `"includeThrows": true` or `--include-throws`
(alias `--includeThrows`). It defaults to false. The default generated evidence paths are
`<trace>.generated.gate.adce` and `<trace>.generated-throws.gate.adce` respectively.

For each method, use exactly the number of selected recorded calls as the budget. Use only its
first few calls as templates. Other calls contribute no values, outcomes or examples. The boundary
catalogue and losses inside the templates still apply. Dropped calls, failed probes and other
source recording problems apply to arm D only. Try the examples first, then edit one to three
argument slots per draw. Keep the receiver, ambient settings, recorded answers to crossings, types
and graph structure. An object shared with an argument changes through all its aliases. Vary
primitives around their current values, zero, multiples of ten and wider ranges up to 4095. Bound
integral fields ending in `Percent` to 0–100. Also try enum constants from the old classes, days
1–28, instants within a week and digit changes in structured strings. This gives nested arguments,
collections and service objects a working starting point and reaches values outside the examples.

Run candidates in the old worker, without consulting the proposal or any predicate. By default
replace throws before admitting calls to the gate. With `includeThrows`, a throw becomes the
recorded outcome and the gate tests the call exactly as it would a normal return. Both variants
replace unavailable observations during generation. A normal return does not prove that the
argument is realistic. Try up to 12 draws to find an input not seen yet. After 12 consecutive
failures retry a previously successful input when available. Retire a template after a worker
crash or timeout. The draw limit is the larger of 64 and ten times the budget, including retries.
Record the actual old result and state after, then run the ordinary gate, including its
independent strict baseline replay. A failure at that point always counts. A shortfall after the
bounded search stops the gate with the distinct reason `GENERATION_SHORTFALL`.

The JSON `generation` summary gives example IDs, requested and generated counts, distinct input
snapshots, distinct snapshots outside the examples (`novel`), the missing count (`shortfall`), old
throws (`threw`, split into `keptThrows` and `discardedThrows`), unavailable observations
(`unavailable`) and generation time. Repeats equal `generated - distinct`. The report binds the
generated batch. `sourceDigest` identifies the original file. The generated inputs and their
observed old behaviours are included in evidence. The checker cannot certify sampling fairness.

## Contracts and permission

A contract is a static boolean method. A permission relates two behaviours on the same input.

```java
static boolean balanced(Object[] before, Object result, Throwable thrown, Object[] after) {
  return result instanceof Totals t && t.net() + t.vat() + t.rounding() == t.payable();
}

static boolean repair(Object[] before, Object oldResult, Throwable oldThrown, Object[] oldAfter,
                      Object result, Throwable thrown, Object[] after) {
  return ((Order) before[1]).cash() && oldThrown == null && oldResult instanceof Totals
      && correct(before, result, thrown, after);
}
```

Slot 0 is the receiver, followed by arguments and recorded static values in snapshot order.
Input, each outcome and each exit state are separate graphs. Test aliases within one graph only.
A void return gives null for both result and thrown. Reading a gap, timing out or throwing
gives no answer. Untouched gaps may be harmless. A change to the sequence of crossings is
incomparable under strict replay.

Every comparable new execution must satisfy its method's active contracts. An equal behaviour
needs no permission. To insist on repairing a bug even on an unchanged call, add the desired
postcondition to `--after`. The permission alone cannot require a change.

Give at most one permission **per method**. Group each `--permission` with its own following
`--allow` paths. If a change affects both `unitCents` and the `quote` that calls it, both need
permission. A changed call without one stops. Each relation faces its own mutation trials, on
the first three changed calls of its method or, if none changed, up to three equal calls.
The report lists each permitted method, how many calls stayed equal, the first such ID
and whether an active contract covers that method. The CLI warns about missing contracts.
A method is the only input boundary declared by a permission. An unchanged call on it
may be intentional or a missed repair.

For each changed call the gate requires
both a true relation and equality everywhere else. `Scope.sameElsewhere` masks the named slots
and compares the remaining canonical graphs. For example, `outcome/return.payable` allows only
that field, `outcome/return` the whole normal return, and `outcome` even a return becoming a
throw. Other roots are `outcome/throw`, `after/receiver`, `after/arg[0]` and
`after/static[package.Type::name]`. Select fields with dots and array elements with brackets.
`writes/receiver.log` allows another text in the file or socket behind that field, always all of it. The
relation does **not** see the text, so the scope alone decides. A permission for nothing but an output is
TOOTHLESS, as no trial can show that it refuses anything. Name `outcome` as well, and let the relation demand
that the outcome is as before.
A named reference allows its subtree to change. Aliases still reachable elsewhere remain visible.
The helper refuses to mask a nested field through a shared owner or ambiguous field names.

Predicates run in separate workers. Old contracts and permissions see old program classes,
new contracts see new ones. `--predicates` is appended to both paths. Use distinct names for
replacements on the same path. Each predicate names a unique static boolean method. The child
checks its declaring class bytes against the SHA-256 pin. Append `@<sha256>` to a name to
require a previously saved digest. Keep the old contract list, predicates and dependencies under
separate control. Nothing can detect a dishonest initial list.

`timingsNanos` reports elapsed wall time within the gate. Replays include both versions,
comparison, call keys and evidence assembly. Predicates include permission checks and the trials
on original behaviours. Mutations count generation and testing of edits. Ratchet includes the
dependency scan and any search for a witness. These intervals are disjoint. They exclude input
loading, digest and method comparison, final decision and output. Startup of a worker is charged
to its first request.

## Decision and history

The report binds the old and new class paths, predicate path, contract sets, permissions including
allowed paths, and recording with SHA-256. Paths are hashed in order, directories by relative
names and content, JARs as whole files. The CLI hashes the trace bytes. Generated batches use
the trace codec. These are content identities, not signatures.

`--save-known FILE` writes the accepted target version on line one and the compared call keys
on the remaining lines. Supply that trusted file with `--known FILE` on the next change.
Without it the current base is assumed to be the head and no previous calls are required.
A version binds the program and contracts, including the predicate class path when contracts
exist. A call key includes the ID, method, canonical input, ambient, recorded interactions and the session’s immutable collection order when known.
A reused ID for a different input cannot replace the original call. Under the strict rule a new
recording still needs to be faithful on its own baseline. A changed ID or a rebuilt JAR can cause a conservative stop.

The pure decision in `Decision.java` follows `proofs/bend/gate.bend`. The Java report keeps
all objections. Its first model objection has the same priority as in Bend. The CLI grants no
approvals. See [the laws and their assumptions](../proofs/README.md#the-gate).
The gate also checks for an empty batch, losses, failed probes, unexercised methods and predicates
with no applicable call **before** the model. The six laws do not cover those checks. A stop
on a call gives the input and both observations. Missing calls and unexecuted methods have
no offending execution to display.

* The ratchet recognises inclusion of the old pinned predicates only when it can establish
  that the code they reach is unchanged. For different paths it follows a conservative subset
  of bytecode through identical classes with statically resolved calls and scalar operations.
  Unresolved dispatch, callbacks, initializers or a changed helper need review. The search
  tries every recorded behaviour of that method, then mutations of the first three. A rejection
  by an old predicate and acceptance by the entire new set gives a witness. A synthetic witness
  may be unreachable. With no witness the answer is UNKNOWN. Both stop.
* New predicates face the old behaviour and small edits from the contrast module. A challenge
  gets up to 16 result edits or 8 exception edits, a different failure where available and
  up to 8 edits to the state after. Graphs over 4,096 nodes and slots combined skip edits.
  Rejections on original calls and on mutations are counted separately. Missing answers
  never count as rejections. An added contract needs a rejection. A permission must reject
  a mutation inside its declared paths. Changes elsewhere must all be rejected.
* Method comparison rebuilds each method with its own constant pool, omitting debug records and
  stack frames. Entry probes run during invocation in the new worker. Restoration earns no
  coverage. An added constructor, bridge or helper also needs an entry. What `javac` writes for a record needs
  none: accessors that return their component, and `equals`, `hashCode` and `toString` over all components.
  They are recognised by their exact instructions and listed in `structure`. A hand-written accessor with identical bytecode is indistinguishable. A different implementation
  has to run, and so has the generated one that replaces it. This measures no branch
  coverage. Removed signatures, fields and hierarchy changes appear in the report. Replay stops
  on incompatible recorded layouts. Removed code with no recorded dependency, class metadata,
  resources and behaviour outside the replay boundary can escape detection.
* `Calls` supplies one batch and its losses. A generator can supply the same records with
  observed original results. The gate retains the batch and observations in memory.

## Added fields

A change may add instance fields to recorded classes. `addedFields` in the report lists them with the number of
compared calls in whose outcome or state after such objects occur. Their values are **not compared**. A call
that reads one on a recorded object before writing it stops the change as UNKNOWN. A contract or permission that does so has no answer. This
includes contracts that iterate a hash container whose keys got a field, because the objects given to a
contract come from snapshots, which do not have the new fields.

## Immutable collection order

The gate passes the order saved in a version 4 trace to both application workers, the
contract and permission workers, and the generator. See the [worker checks](../replayer/README.md#state-and-comparison).
A new recording with a different order can therefore fail a history check. The evidence carries the
order, and `check` starts its workers with it.

## Limits of the evidence

The existing `ChangesExactly` claim covers old reproduction and exactly which listed comparable
calls changed under strict replay. The checker can rerun both class paths. With no rerun the
observations are testimony. For untouched gaps the claim is wrapped in `WithGaps`. Incomparable
calls have no claim. Re-based calls have a claim of their own, `ChangesRebased`: the old version does **not**
do what the record says, but the same in two replays, and exactly these calls differ from that in the new
version. The evidence keeps the original records and names these calls in its notes. Calls with added fields have
their claims wrapped in `LeavingOut`, which names the fields that nobody compared. No proof covers either
rule, so `check` confirms such evidence only with both class paths. The checker can accept a change claim even when the gate stops the patch.

Independent checking of the whole decision would need trusted selection, recording totals, version
identities, method coverage, previous calls, both sets of predicates, the permission and replayable
predicate trials including mutations and ratchet witnesses. A checker would have to recompute
those facts and apply the decision.

A shared misunderstanding still passes. If the patch, permission and contract agree that
“fractions are never billed”, they can make a correct card order free. Rejecting a mutation
does not establish adequacy. The billing test demonstrates a predicate that rejects exceptions
and accepts an incorrect amount. There is no guarantee for unobserved inputs.

Run `./gradlew :gate:test :proofs:test --max-workers=2` for the live billing and shop examples
(seed 1), generated calls, and decision conformance against compiled Bend when installed.
