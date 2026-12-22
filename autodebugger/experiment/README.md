# Isolated contrast experiments

Pass `new IsolatedReplay(worker, CrossingPolicy.STRICT)` to `ContrastSearch.find`.
The caller supplies the application class path, boundary catalogue and timeout when
constructing `Replayer`, and closes it with try-with-resources. The adapter sends the
original record separately from the changed input. Baselines and unchanged controls
always run strictly. Each trial retains the actual crossing policy, observed outcome
and state after execution, or its reason for incomparability. See [replayer](../replayer/README.md)
for isolation limits and [contrast](../contrast/README.md) for the scientific claims.

## Checkout comparison

Run `./gradlew :experiment:test --tests '*IsolatedCheckoutTest' --rerun --console=plain`
on JDK 21. The Gradle test XML contains timings. Both ports use the same seven methods,
500 generated donors per case and seed 71. Each row is the median of three measured
searches after an untimed search on each port. Times include ranking, minimisation,
baseline and any inverse checks, excluding recording and startup. One child JVM was
reused with a fresh loader and thread per trial. Local smoke measurements on a shared
Mac are sensitive to load, JIT compilation and case order.

| Case | Local trials | Child trials | Local ms | Child ms | Strength |
|---|---:|---:|---:|---:|---|
| Shipping | 7 | 7 | 2.350 | 28.165 | FORWARD_ONLY |
| Tax | 6 | 6 | 2.177 | 19.558 | REVERSED |
| Empty cart | 7 | 7 | 1.964 | 15.586 | FORWARD_ONLY |
| Aliased buffers | 4 | 4 | 2.404 | 10.509 | FORWARD_ONLY |
| Discount | 10 | 10 | 1.753 | 17.573 | REVERSED |
| Handling | 14 | 14 | 1.465 | 24.531 | FORWARD_ONLY |
| Promotion | 20 | 20 | 2.035 | 35.485 | NONE |

The test compares every trial's origin, donor, edits, input, outcome class and verdict.
Both ports returned ONE_MINIMAL on six cases and NO_HIT on the clock-only case.
Only the child captures the full state after execution. These examples do not test
restoring application static fields.

## Portable evidence

```java
var replay = new IsolatedReplay(worker, CrossingPolicy.STRICT);
var evidence = Evidence.search(source, recording, new Rule.Returns(), replay, limits);
EvidenceFile.write(path, evidence);
Evidence loaded = EvidenceFile.read(path);
```

The caller closes the worker. Writing requires a new destination. Run
`./gradlew :experiment:checkoutEvidence` to print the path to a fresh tax example
under `experiment/build/evidence`. Files contain unredacted recorded state and crossing
responses, including all supplied same-method candidates. Treat them like the original trace.

`Evidence.search` binds a data-only judgement to the search that actually ran. Arbitrary
Java predicates or reference implementations remain available through `ContrastSearch`.
Their semantics cannot be recovered from a lambda name or a table of claimed verdicts,
so portable searches require a `Rule`. The reader decodes data and checks framing only.
A checker must distrust the producer's selected edits, verdicts, best index, status and
strength. It takes the recorded calls and observations as testimony. This format neither
authenticates them nor contains application bytecode for rerunning the program.

### ADCE version 1

All integers are big-endian. `i` and `l` denote signed 32- and 64-bit integers.
`b` is one unsigned byte. `text` is an i count of raw UTF-16 code units followed by
that many big-endian units, up to 8,388,608 units. Names are case-sensitive.
`list(T)` is an i count (0 through 500,000) then that many T values.
`blob(T)` is an i byte length (1 through 16,777,216) followed by exactly one
[trace-store v2 payload](../trace-store/README.md) with no trace header or frame.
Call uses the CallRecorded event including tag 3. Snapshot and Outcome are standalone
payloads in the same encoding. Node IDs are local to each snapshot. Snapshot order is
nodes, roots, static fields. Policies, origins, verdicts, statuses and strengths are text.

```text
file   = ASCII "ADCE" i(1) i(2)
         blob(Call source) list(blob(Call candidate)) rule
         i(replay limit) i(donor limit) l(max distance) l(seed)
         list(trial) i(best index) text(status) text(strength) uint32(crc) EOF
trial  = text(origin) optionalId list(selection) blob(Snapshot before)
         text(policy) observation text(verdict)
optionalId = b(0) | b(1) l(donor id)
selection  = i(plan index) text(path)
observation = b(0) blob(Outcome) blob(Snapshot after) | b(1) text(reason)
rule   = b(0) | b(1) blob(Outcome expected) | b(2) expr
expr   = b(0) i(literal)
       | b(1) i(root index) text(declaring class) text(field)
       | b(2) expr expr
       | b(3) expr expr
       | b(4) expr expr expr
```

CRC32C covers all bytes from magic through strength, excluding the checksum itself.
Reject other versions, unknown tags, invalid lengths, truncated or trailing bytes.
All indices are zero-based. The best index addresses the chronological trial list,
or is −1 when no hit was accepted. The candidate list preserves recording order,
including failures for observed-value generation. IDs are unique in this session.
The source is stored separately. Control and donor IDs resolve within this file.

Rule 0 matches any normal return. Rule 1 matches the expected outcome class, meaning
canonical equality for returns or the same binary exception type for throws. Rule 2
matches a single returned INT with the evaluated signed value. The expression tags
in order are literal, int instance field, addition, division, and if-zero. Field lookup
follows the indexed root (0 is receiver) and uses the first matching qualified INT field.
Addition wraps as a Java int, division truncates toward zero with MIN_VALUE / −1 wrapping
to MIN_VALUE. If-zero evaluates its first expression then only the second if zero or
the third otherwise. Missing inputs and division by zero abstain. Maximum depth is
64 expression nodes along any path. The tax example checks customer zero for exemption,
otherwise computing (cents + 5) / 10 on each trial's own input.

### Recomputing a claim

Use the [contrast rules](../contrast/README.md) for graph matching, donor ranking and
minimality. Rebuild the selected subset of each plan in original plan order, regardless
of list shifts. Check paths against that plan and compare the resulting input canonically
with the stored before-state. The replay context fixes the original ambient state and tape.

| Origin | Context | Plan from → to | ID |
|---|---|---|---|
| BASELINE | Source | Unchanged, no edits | Absent |
| DONOR | Source | Source → candidate | Candidate |
| OBSERVED_VALUE | Source | Source → candidate, one edit | Candidate |
| INVENTED | Source | Source → stored input, one edit | Absent |
| CONTROL | Control | Unchanged, no edits | Control |
| INVERSE | Control | Control → source, one edit | Control |

All observations contain the actual policy, including failures. BASELINE and CONTROL
must use STRICT. Interventions use one common policy. MATCH_RECORDED results support
only conditional experimental claims under that relaxed tape policy. They cannot
establish strict reproduction. A baseline here checks the recorded outcome class.
A full replay verdict would additionally compare the after-state and throwable graph.

Require a complete source, a recorded MISS, and a first BASELINE trial reproducing that
outcome class with a MISS for any positive claim. Re-evaluate the rule on each actual
before and outcome. Missing comparisons, abstentions, unfinished or opaque outcomes
are NOT_COMPARABLE. Otherwise a matching outcome is HIT and every other outcome MISS.
Control selection and eligibility are specified in the contrast README. Neither control
trial competes for the best index.

- NONE means no accepted forward hit, with status BASELINE_FAILED or NO_HIT.
  The latter says nothing about untried states.
- FORWARD_ONLY requires a baseline and a changed source HIT at the best index,
  with no qualifying inverse pair. A contradictory, missing or inconclusive control
  remains visible in the transcript.
- REVERSED additionally requires a DONOR singleton and final CONTROL and INVERSE
  on a different candidate ID. CONTROL reproduces its own recorded outcome class
  and is HIT. INVERSE is MISS. Both within-pair differences are exactly one primitive
  edit at the same path and type, with endpoints exchanged. The HIT inputs differ
  canonically from each other and the MISS inputs differ canonically from each other.
  The two misses both return or both throw the same exception type.

Status ONE_MINIMAL additionally requires an observed MISS for each single deletion
of the best subset in the same plan, using the baseline for the empty subset.
BEST_FOUND lacks this certificate. A hit does not establish a globally smallest change,
a reachable state, a correct oracle or a causal diagnosis.

For the version 1 tax example with seed 71 and 500 candidates, the trailing CRC32C
is `3eebb5e2`. This example contains six trials and claims ONE_MINIMAL and REVERSED.
No timing data or generated file paths enter the encoding.
