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
var search = PortableSearch.run("1.4.2", source, recording, new Rule.Returns(), replay, limits);
EvidenceWriter.write(path, search.evidence());
Report report = Checker.check(EvidenceReader.read(path), new IsolatedRerun(Map.of("1.4.2", worker)));
```

The caller closes the worker. Writing requires a new destination. Run
`./gradlew :experiment:checkoutEvidence` to write a fresh tax example under
`experiment/build/evidence` and print the checker's report on it.

`PortableSearch` writes down what the search says it found, with every edit spelled out:
that the source reproduces, that the best change flips it (minimally for ONE_MINIMAL), and
that the change is reversed in a second call (for REVERSED). It holds the calls that were
replayed, but not the other candidates. Whether the claims follow is for the independent
checker to decide. See [evidence](../evidence/README.md) for the format (ADCE version 3),
the rules and what must be trusted.

The checker is stricter than the search. The search accepts a baseline of the recorded
outcome class. The checker also compares the state after the call and the content of a
thrown exception, so it can reject a claim that the search makes. This did not happen in
the seven checkout cases, whose 15 claims it accepts, with every trial run again.

Portable searches need a `Rule`, which is data. Arbitrary Java predicates remain available
through `ContrastSearch`, but their meaning cannot be recovered from a file.
Results under MATCH_RECORDED are reported as such and never get the proven status.
