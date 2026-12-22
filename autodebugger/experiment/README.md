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
