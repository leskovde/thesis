# Replay on JDK 17 and 21

```java
try (var worker = new Replayer(applicationClassPath, Duration.ofSeconds(5))) {
  Verdict verdict = worker.replay(call);
}
```

The class path is an ordered list of directories or JAR paths, including dependencies.
The worker uses the boundary module’s JDK catalogue by default. To extend it, pass
a set of application-specific bytecode call-site MethodRefs as the middle argument
of the three-argument constructor. The worker also adds methods mentioned in each
record. Use one worker for a batch. Requests are serial.

## Observations and experiments

```java
Observation baseline = worker.observe(call);
Neighbour neighbour = new Neighbour(call, changedBefore);
Observation strict = worker.observe(neighbour);
Observation experiment = worker.observe(neighbour, CrossingPolicy.MATCH_RECORDED);
```

An Observation is either Observed(outcome, after, policy) or NotComparable(reason,
policy). The worker returns actual values, including thrown exceptions. Only
`replay(CallRecord)` compares a strict observation with its recording and returns
a Verdict. Neighbour keeps the original recording and the changed input separate.
Pass changed inputs through that type. A fabricated CallRecord has no provenance
in the trace model, so replay cannot detect a caller manually rewriting the record.

* STRICT is the default. Every crossing must match the next interaction, and
  every interaction must be used.
* MATCH_RECORDED is available only for neighbours. It consumes the earliest
  unused match for the method and canonical arguments (including receiver).
  Other interactions may be skipped. An unmatched crossing still fails closed.
  Repeated matches are consumed in recording order. Parameterless methods
  (descriptor starts with `()`) conservatively get one FIFO per method, including
  clock reads and unbounded random draws. Receiver state must still match the
  head, so a call cannot skip ahead to a later draw. Parameterized methods,
  including bounded random draws, use distinct queues by canonical arguments.

This second policy weakens the evidence. It does not assert that reordering
interactions preserves their real-world semantics.

## Isolation and effects

Only JDK 17 and 21 are supported. Before launch the parent checks its runtime
feature version because the child uses the same java.home. Other versions yield
a reason without launching. The first request starts a child. Requests carry a
length-prefixed trace-store CallRecorded payload and optionally a replacement
before snapshot. Successful replies carry a separately bounded outcome and after
snapshot encoded by the same codec. Policy tags must match in both directions.
Comparison runs in the parent. Application standard
input and output are disconnected from that protocol. Each call gets a new thread
without inherited thread locals and a disposable loader with the platform loader as
parent. Even the target's dependencies reload. Application static initializers run
again, so a preceding replay's counter cannot leak. The worker installs the ambient
properties on a clone and restores the original properties, locale and zone in finally.
Timeout or failure of the pipe kills the worker. The next request starts a new JVM.

For format 2, the worker initializes the target and declaring classes before writing
any named static fields. It restores them from the same object table as the receiver
and arguments, and recaptures those fields in the same graph walk before and after
the call. Paths use binary class names, e.g. `after/static shop.Shop.cache[3].value`.
Final application fields are bound to the object that class initialization created, and that
object is refilled in place. The reference itself is never rewritten, so a value the JIT has
already folded stays correct. Refilling follows final members of application objects, keeps
aliases and cycles, and requires equal array lengths. Final primitives, final objects of another
type, missing, duplicate, non-static or platform fields, and inconsistent field lists across the
recording and neighbour yield NOT_COMPARABLE. Only named fields are restored. Other application
statics retain their fresh initial values.

Capture looks for constants on the target, encountered types, their supertypes and enclosing
classes. It checks which application classes have already loaded and skips uninitialized
holders, so looking up a name cannot run an enclosing class initializer.
An object held by a static final field is reduced to its name only if the holder belongs to the
platform, or it is stateless, a logger or an empty array. Otherwise its contents are captured, as
in the recorder, so a replay cannot miss a change to it. The common ForkJoinPool is refused,
because its name would hide its mutable parallelism.

## Crossing coverage

The worker expands overloaded methods against the running JDK and checks virtual
receivers for matching implementations. This lets a call through InputStream
distinguish a file stream from a byte array stream. A catalogue match is never
retried against the live implementation. For a few public JDK entry points the
recorder sees lower-level interactions. The following rewrites model JDK 17 and 21.

| Application call | Replay |
| --- | --- |
| `new Date()` | Pass the recorded `System.currentTimeMillis()` to `Date(long)`. |
| `new Random()` | XOR the recorded `Random.seedUniquifier()` and `System.nanoTime()` and use `Random(long)`. |
| `Instant.now()` | Return the recorded `Clock.currentInstant()`. |
| Other java.time `now` factories | Resolve the explicit or ambient zone and use the recorded system clock instant in a fixed clock. Already fixed clocks can run directly. |
| FileInputStream, FileOutputStream and RandomAccessFile constructors | Refuse all overloads before invoking the constructor. A recorded graph cannot safely recreate the operating system resource. |

Unsupported constructor calls, including direct construction of catalogue handle
classes, fail at the call site even if the application catches the exception.
The worker conservatively refuses unsupported clock implementations and potentially
crossing method references. A rejected method reference can prevent the entire
class from loading. Arbitrary transitive calls inside unmodified JDK code are
outside these rewrites.

During class definition, Byte Buddy's packaged ASM rewrites matching application
invoke instructions to invokedynamic with the same stack effect. The bootstrap binds
only to the loader's interaction queue. The original implementation is never a
fallback. Receiver and arguments must match canonically. Apply primitive buffer
and mutable primitive field changes in place, then verify the entire crossing
after-state. Other mutations, mismatches, missing or unused interactions and
unsupported constructor or method-handle crossings prevent reproduction. Failures
survive application catch blocks. Direct reflection, MethodHandle invocation and
Thread.start calls are intercepted conservatively.

The child also installs a JDK 17/21 SecurityManager to deny file writes, deletes,
process execution, sockets and selected VM operations even through library code.
JDK 24 disabled this API permanently. A child that cannot install it fails closed.
The supported scope is trusted, single-threaded Java code with a complete catalogue.
There is no general sandbox. Native code, JDK-internal calls, custom loaders,
background tasks, arbitrary JDK global caches, and uncatalogued reads of files or
clocks are outside this isolation model. Use OS isolation for untrusted programs.

## State and comparison

ReflectiveCapture traverses by identity in breadth-first order. Declarations distinguish
primitives from boxed objects. Fields follow declaration order, as in the recorder.
Recordings that sort them by declaring binary name then field name are also
accepted, one order per type and replay.
Throwable omits stackTrace, backtrace and depth, retaining message, cause, suppressed
exceptions and subclass state. For a common recorder implementation, extract
ReflectiveCapture and Scalars into a JDK-only module depending on trace-model, and
give the recorder a budget and loss adapter for inaccessible or unsupported objects.
Recordings in the tests is only an invocation harness.

The child opens these java.base packages to unnamed modules via --add-opens

    jdk.internal.misc java.lang java.util java.util.concurrent java.util.concurrent.atomic java.math
    java.time java.time.zone java.text java.io java.net java.nio java.nio.file

Memory uses jdk.internal.misc.Unsafe reflectively for constructor-free allocation
and writes to validated record components. Capture uses sun.misc.Unsafe.shouldBeInitialized
and ClassLoader.findLoadedClass to check holders before reading their fields. Standalone
capture also needs java.lang opened for this lookup. Other fields use reflection. Only the
target constructor itself is invoked when replaying a constructor. Array slots and
fields are wired after allocation, then JDK hash maps and sets are filled by
insertion. The rebuilt before-state must compare equal before execution. Differences
in hash iteration order can prevent comparison. The model omits container options
such as access order, declared reference field types and identity across separate
snapshots. A hidden lambda in a field has no portable class name or factory in the
model and yields NOT_COMPARABLE. Lambdas created within the replay can execute.

REPRODUCED requires both equivalent outcomes and equivalent after graphs using
CanonicalForm. Differences use breadth-first paths, including alias and cycle changes.
Losses, opaque objects, incomplete interactions, layout errors and timeouts yield
NOT_COMPARABLE.

## Measurement

From autodebugger, run `./gradlew :replayer:benchmark`. Throughput checks every
verdict. It runs 100 warm-ups then times 1,000 repetitions of a single invoice call
with an ArrayList, BigDecimal, LocalDate, LinkedHashSet and stream reduction.
Elapsed time includes IPC, loader and thread creation, reconstruction, execution,
capture and comparison. It excludes JVM startup and recording. This is a local
smoke benchmark on a shared machine, with no claim about other workloads.

To repeat tests and the benchmark on Java 17 with the build JVM still on 21,
pass `-I build/test17.gradle -Porg.gradle.java.installations.paths=$HOME/.jenv/versions/17.0.6`
to `./gradlew :trace-store:test :replayer:test :replayer:benchmark --rerun-tasks`
using this Gradle init script in build/test17.gradle

```groovy
allprojects {
  afterEvaluate {
    [Test, JavaExec].each { kind ->
      tasks.withType(kind).configureEach {
        javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(17) }
      }
    }
  }
}
```
