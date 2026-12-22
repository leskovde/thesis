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
exist. A call key includes the ID, method, canonical input, ambient and recorded interactions.
A reused ID for a different input cannot replace the original call. A new recording still needs
to be faithful on its own baseline. A changed ID or a rebuilt JAR can cause a conservative stop.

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
  coverage. An added constructor, bridge or helper also needs an entry. This measures no branch
  coverage. Removed signatures, fields and hierarchy changes appear in the report. Replay stops
  on incompatible recorded layouts. Removed code with no recorded dependency, class metadata,
  resources and behaviour outside the replay boundary can escape detection.
* `Calls` supplies one batch and its losses. A generator can supply the same records with
  observed original results. The gate retains the batch and observations in memory.

## Limits of the evidence

The existing `ChangesExactly` claim covers old reproduction and exactly which listed comparable
calls changed under strict replay. The checker can rerun both class paths. With no rerun the
observations are testimony. For untouched gaps the claim is wrapped in `WithGaps`. Incomparable
calls have no claim. The checker can accept a change claim even when the gate stops the patch.

Independent checking of the whole decision would need trusted selection, recording totals, version
identities, method coverage, previous calls, both sets of predicates, the permission and replayable
predicate trials including mutations and ratchet witnesses. A checker would have to recompute
those facts and apply the decision. The evidence format is unchanged.

A shared misunderstanding still passes. If the patch, permission and contract agree that
“fractions are never billed”, they can make a correct card order free. Rejecting a mutation
does not establish adequacy. The billing test demonstrates a predicate that rejects exceptions
and accepts an incorrect amount. There is no guarantee for unobserved inputs.

Run `./gradlew :gate:test :proofs:test --max-workers=2` for the live billing and shop examples
(seed 1), generated calls, and decision conformance against compiled Bend when installed.
