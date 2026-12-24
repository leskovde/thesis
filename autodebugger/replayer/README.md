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

A fourth argument is the class path that the **recorded** program ran with. It is needed for calls
that use a recorded lambda, see [Lambdas](#lambdas). Pass it for other versions of the program, too.

## Observations and experiments

```java
Observation baseline = worker.observe(call);
Neighbour neighbour = new Neighbour(call, changedBefore);
Observation strict = worker.observe(neighbour);
Observation experiment = worker.observe(neighbour, CrossingPolicy.MATCH_RECORDED);
```

An Observation is either Observed(outcome, after, policy, gaps) or NotComparable(reason,
policy, gap). The worker returns actual values, including thrown exceptions. Only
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

`property` and `relation` run a trusted judgement, `condition` an untrusted
[condition](../condition/README.md). All three go through `Predicate.ask`, which gives no
answer after a gap was read, a crossing was met, or if the restored state is in doubt. New
protections belong there.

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
aliases and cycles, and requires equal array lengths. Final objects of another type, missing,
duplicate, non-static or platform fields, and inconsistent field lists across the recording and
neighbour yield NOT_COMPARABLE. A final primitive must already have the recorded value. Other
application statics have their fresh initial values, which the next section keeps the replay from
mistaking for recorded ones.

## Gaps

A gap is a place whose content the record does not have: an unsaved (opaque) object, or an
application static that is not listed. A replay starts with gaps and ends as NOT_COMPARABLE when
application code reads one. The verdict has the place as a typed `Gap`, with the path the recorder
uses in its losses, e.g. `before/this.stock.journal`. The error is an `Error` and the first read is
remembered, so no catch block hides it. A replay that reads no gap reports in `Untouched` how many
objects were missing and names the first 20. Unread statics are not counted, because nobody knows
them.

Losses that lead to an opaque object do not refuse a record. All others do: recorder errors, missing
crossings, unreadable settings, and objects saved incompletely, such as an enum with mutable fields.

**An unsaved object** gets a stand-in: an unconstructed instance of its class or, for a lambda that
the recorder could not describe, a proxy for the interfaces of the places that hold it.
Identity and aliasing work, and the JIT compiler sees no value of an impossible type. These count as
reads:

* loading its reference with getfield, getstatic or aaload, or getting it from a JDK method
* the first use of an argument of the replayed method, which includes capturing it in a lambda
* entering one of its methods, which JDK code may do
* giving JDK code an array that holds it, or running the equals, hashCode or toString that the
  compiler generates for a record that holds it
* giving anything that leads to it, even through application fields or new objects, to JDK code that
  follows references by itself: `ObjectOutputStream` and its relatives, `Arrays.deepToString`,
  functions of an `AtomicReferenceFieldUpdater`
* making a function of a JDK method that reads arrays, such as `Arrays::stream`, while application
  code could reach an array that holds one: nobody sees what the JDK calls it with
* a crossing whose record has a gap in the arguments, the answer or the state after

Loading is already a read because afterwards nothing distinguishes a harmless use from a harmful one
without checking every instruction. So these end a replay that could have continued, never the other
way round: passing a gap along, comparing it with `==`, `instanceof`. `instanceof` would be safe for
a stand-in of the recorded class, but not for a proxy, and almost always a use follows. A null check
directly after the load reads nothing: the record says that there is an object. A
missing static may be null, so any read of it ends the replay, even for a null check.

No check runs inside JDK code. A JDK object that leads to an unsaved object through JDK objects,
arrays or fields that a JDK superclass declares is therefore a gap itself, and so is a JDK object
that this JVM does not let us rebuild. The place names the unsaved object behind it. An array in an
application field is not a gap: its other elements can be read.

**An application static** outside the record may be read if

* the replayed call wrote it before,
* it is being read by the initialiser of its own class, or
* it is final and everything reachable from it is immutable: primitives, strings, enums and records
  with only such fields, `java.time` values, `List.of`, lambdas with such captures. A non-empty array
  is mutable, even if nobody changes it.

A final value is safe only if a fresh JVM computes the same one. An initialiser that reads something
that is not constant (even a recorded field: who knows what it held back then) taints its class, and
reading a tainted class's constants counts like reading a mutable field. A crossing in an
initialiser, such as reading the clock, ends the replay. `Field.get`, `findStaticVarHandle` and
`unreflectVarHandle` count as reads of the static they name.

In the state after, an unread gap equals the gap at the same place in the recording. If only one side
has a gap there and the other an object of the same type, nobody can say whether they differ:
NOT_COMPARABLE with the place. If the types differ, or one is null, it is a difference. The parts of
an unread JDK object that the recorder did save must still equal those in the recording.

### Resources that a crossing returned

A connection, statement or result set cannot be saved, but all that a program learns from one is
what its methods answer, and those are crossings in the record. So the replay gets a stand-in with
all interfaces of the recorded class. Each call on it takes the next answer, if name, parameters,
arguments and **the object that is asked** are those of the record.

This needs the recorder to number resources, with the same number wherever the object occurs in one
call record. Two open statements often get the same question (`setString(1, key)`), and nothing else
tells which was asked. The number is read from the reason of the opaque object, `resource 3 outside
the heap`. Without it the replay ends at the crossing, as for any other gap.

Null checks, `==`, tests and casts to interfaces, and keeping the object in application fields or
arrays work as recorded. Everything else ends the replay: `getClass`, tests and casts to classes,
`hashCode`, `equals`, `toString`, methods without a recorded answer, and giving the object to JDK
code, even to a list. So does another order than the recorded one: what a resource answers depends
on what was done to it before, so `MATCH_RECORDED` does not apply to it. A resource that the state
before holds stays a gap, also when a crossing returns it. Outputs are the exception, see below. A resource whose class is not on the class
path, or that the program sees as a class (`Socket`, `FileChannel`), has no stand-in.

### Outputs that the state before holds

A program that only writes to a file or socket learns nothing from it. So a writer or stream of the JDK
that the record shows as a numbered resource gets a stand-in. It never touches the real file. It keeps
what the call writes, and `Observation.Observed.writes` has it afterwards. The classes with a stand-in
are listed in one place, `Sinks.KINDS`: `BufferedWriter`, `OutputStreamWriter`, `FileWriter`,
`PrintWriter`, `PrintStream`, `BufferedOutputStream`, `FileOutputStream` and the streams of sockets and
channels. An application's own subclass or wrapper is an ordinary object around one of them.

**The recording does not hold what was written.** Comparing a replay with it says nothing about that.
Only two replays are compared in it, and a difference is DIVERGED at `writes/<path of the output>`:

* The content of each output counts, not the calls. One text in two pieces is the same text.
* A flush is part of the content at its place, because from then on others can see the text. Two in a
  row count as one. A `FileOutputStream` has nothing to flush.
* Text and bytes differ even if they would give the same file, since the character set is unknown.
* If each output got the same but in another order among outputs, or before instead of after another
  crossing, there is no answer. Two outputs may end in one file, and the crossing may read it. Clocks
  and random numbers do not count as such crossings.

A time in a log line repeats if the program read the clock, because that is a crossing in the record. A
clock that the JDK reads for itself, as in `java.util.logging`, does not. Whoever compares versions has to
replay the old one twice to see this, as `fixcheck` does. The replay thread has the recorded name and ID,
since programs log them.

All else ends the replay as a gap: `close`, `checkError`, the encoding, `hashCode`, `equals`, `toString`,
`getClass`, casts to a class that the stand-in is not, giving the output to JDK code as a plain object or
interface, a write by another thread and more than a million characters. So do outputs in a place that no
stand-in fits (a field of type `FileOutputStream`), in a hash container as a key, or without a unique path.
A condition may not write.

What the buffer held before the call is unknown, but only the outside can tell. When a buffer was full in
the recorded JVM, the record has the write of the stream below it. The replay skips such a crossing if it
succeeded, an output was already used and there are no more such streams than used outputs. Otherwise
something else wrote, such as a logger, and the replay ends.

`synchronized (out)` and the lock of a writer work on the stand-in. No other thread ever holds them.

What it does not see: a write that fails in one version only, whether a `PrintWriter` flushes at each line,
and `System.out`. The file write of a logger can pass for that of an output whose own buffer did not fill.

### Lambdas

A `Lambda` node names the method behind a lambda or method reference, and holds what it captured. The
worker replays a call twice if it must. The first time, every recorded lambda is a gap, and nothing
that only lambdas lead to is restored. A call that reads none is finished then, whatever the version
of the program and whatever is inside. Only if it reads one, it starts again with lambdas that are
made by `LambdaMetafactory`.

**Captured values** are restored like fields, so cycles and shared objects work. A gap among them
goes to the method behind the lambda as an argument, whose first use ends the replay. If that method
belongs to the JDK, or an overriding one might, nobody would notice, so the lambda itself is a gap. So
is a lambda whose method is a crossing, such as `System::nanoTime`.

**Identity.** A place in the code that captures nothing yields the same object every time. If exactly
one place in the class can have made the recorded lambda, it yields the restored one during the
replay, and `==` works. If there are several (`Shop::half` written twice), or the class belongs to the
JDK (`Function.identity()`), nobody knows which made it. Then reaching one of these places, or getting
a lambda of the same JDK class from the JDK, ends the replay.

**Another version of the program.** Compilers number what has no name: `lambda$total$2` can be other
code after someone added a lambda above it. The worker compares the bytecode of the method in the
recorded program with that in the replayed one, and takes a method of the same class with the same
code, whatever its number. "The same" leaves out debug information and

* **includes** other numbered methods and classes that the code mentions, such as a lambda inside
  it or `Shop$1`, by their code, and so on
* **excludes** methods with a name in the source. They are what a new version is about, so they run as
  they are now, also behind a reference such as `Shop::half`.

If there is none, the lambda is a gap, with that reason. So it is if nobody passed the recorded class
path. A lambda that the replayed code itself leaves in the result or the state after is compared by
the number that the recorded program gave the same code; if that is not exactly one, there is no
verdict. Numbered methods of the JDK need the same `java.version`.

**What an unread lambda leads to** cannot be changed by the call. If the recording shows another
content there afterwards, another thread changed it. Such a call is REPRODUCED, and lists the lambda
among the places that were not compared, as if it had not been saved. A lambda with other code in its
place is a difference.

### Boxed numbers and strings

Java boxes small numbers to shared objects, so a number that a call boxes is often an object that
the state already holds. The replayer restores the boxes that Java shares as those objects. A
recording does not say that a box came from a constructor (or from Java serialisation), nor that a
string is a literal, which is shared too. Therefore

* a difference in nothing but the identity of boxes and strings is NOT_COMPARABLE, never DIVERGED,
* with two boxes of one small number at most one is the shared one, so that only a result equal to
  the recorded one counts, and
* a program that compares boxes with `==` may take another branch if a box came from a constructor.

### Interference by other threads

DIVERGED says that the call alone does not lead from the recorded state before to the recorded state
after. It does not say why. Another thread may have changed the state meanwhile, as in the shop
scenario, where the shared cache grows during calls that found their price in it. The record cannot
tell this from a wrong replay: that other calls overlap in time is a hint, not a proof, and that none
do proves nothing, because calls can be dropped or not probed.

### What can still fool it

* Initialisers that read what neither the catalogue nor the ambient settings cover: identity hash
  codes, JVM properties such as `java.vendor` and unrecorded set order. Whether
  assertions are on is such a value, too.
* The level of a logger. Loggers are known by name only.
* Mutable fields of an enum constant reached by `valueOf` or `values` of the JDK, without a static
  read or a snapshot that shows it.
* JDK code that gets a resource from application code through a function (`map(x -> connection)`)
  and then asks for its class.
* Anonymous classes of another version. An object of `Shop$1` is restored as an instance of whatever
  has that name and the same fields now. Only what lambdas mention is compared.
* JDK code that compares a lambda of its own with a restored one, without the program seeing either.
* A compiler other than `javac` that numbers methods without a `$` in the name.
* `sun.misc.Unsafe`, and JDK code not listed above that reads private fields by itself.
* An array with a gap given to a method that an application class inherits from the JDK, such as
  `writeObject` of its own `ObjectOutputStream`. Calls are recognised by the class they name.
* Two unsaved objects of one type that swap places, when a replay is compared with the recording.
  Snapshots do not say which is which, unless the recorder numbered them. Two replays of one record
  do know, see below.
* An application static that the call writes and the record does not list. Nothing compares it.
* An initialiser that first runs during the replay may change recorded state that it changed long
  before the call in the recorded JVM.
* The table size of a hash container is guessed from its order of iteration. A key added during the
  replay can iterate elsewhere than in the recorded JVM. A `ConcurrentHashMap` that was recorded while
  another thread was about to enlarge it is rebuilt in that state and grows with the next key.

### Fields that another version added

The new version may have more instance fields than the recorded class. That holds only if the recorded ones
are all still there, with their types and in their order: a removed, renamed, retyped or moved field ends the
replay as before. The object is rebuilt, and nobody knows what the added field held. Reading it before the
program wrote it touches a gap, and the reason names the class and the field. Objects that the new code
makes itself have proper values. These count as reads:

* getfield, also in a subclass, and `Object.clone`
* the `hashCode`, `toString` and `equals` that the compiler generates for a record. Two records whose known
  components differ are different whatever the others hold, so only an `equals` that needs the new one reads it
* `Field.get`, and making a `VarHandle`, a getter or a field updater for it: nobody sees what these read later
* giving the object to JDK code that follows references by itself, such as `ObjectOutputStream`

**Hash containers.** If the hash of the keys needs an added field, a `HashMap`, `HashSet`, their linked
versions or a `ConcurrentHashMap` is rebuilt without asking the keys. The program may then ask for its size,
clear it, and look up, add or remove keys that certainly differ from every rebuilt one. Everything else ends
the replay: a key that may be there, iteration, and giving the container to JDK code. `Set.of`, `Map.of`,
a container only some of whose keys have such a hash, and JDK objects that hold one of these containers
end it on the first use.

`Observed.added` lists the added fields of the objects in the outcome and in the state after. Snapshots do not
contain them, nor what is reached only through them.

**Added static fields** need no mark. The initialiser of the new version sets them, and the rule for
statics that the record does not list applies: constants may be read, all others only after the call wrote
them. For objects made by the initialiser, including enum constants, only final added fields have known values.

Not seen: `sun.misc.Unsafe`, native code, and reflection inside the JDK. Reflective writes do not clear a mark. Handle lookups by name can stop a call even for an unrelated field with that name. An `equals` that somebody wrote may
run more often than in the program, because keys are compared with every key of a rebuilt container.

### Two versions

`Replayer.compare(old, next)` compares two replays of one record with each other. The recording
cannot tell what the call did from what another thread did, so a comparison with it leaves out what
unread lambdas captured. Between two versions no other thread exists. They must agree on that too,
and on which recorded object is in the place of each unsaved one. If either replay may have iterated
a collection in an order of its own, a difference gives no answer.

What two versions still do differently without anyone seeing it:

* They swap two objects that look the same: same class, same contents. This includes lambdas of one
  piece of code that captured equal values, and JDK objects that were left closed.
* The result is, or is not, the same object as one in the state after. Outcome and state are two
  snapshots.
* What is inside an unsaved object, or reached only through one. The replay ends if the program reads
  it, but not if a crossing or JDK code that nobody watches does.
* They write an application static that the record does not list.
* They call something that is neither a crossing nor in the snapshots, such as a logger.
* The order of keys in `Map.of` and `Set.of`, and anything else under "What can still fool it".

Capture looks for constants on the target, encountered types, their supertypes and enclosing
classes. It checks which application classes have already loaded and skips uninitialized
holders, so looking up a name cannot run an enclosing class initializer.
An object held by a static final field is reduced to its name only if the holder belongs to the
platform, or it is stateless, a logger or an empty array. Otherwise its contents are captured, as
in the recorder, so a replay cannot miss a change to it. JDK constants with state of their own are
gaps, also as in the recorder: every ForkJoinPool, `System.in`, a replaced `System.out` or
`System.err`, and a file system of the application.

`List.of(x)` and `Set.of(x)` mark their empty second slot with one particular object. Some
recordings show it as a plain `Object`, so a plain `Object` that is used nowhere else is taken for that mark. A
`List.of(x, new Object())` would be restored with one element.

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

    jdk.internal.misc java.lang java.lang.invoke java.util java.util.concurrent java.util.concurrent.atomic java.math
    java.time java.time.zone java.text java.io java.net java.nio java.nio.file

and `java.sql` of the module with the same name, because a program passes `Timestamp` to a crossing.

Memory uses jdk.internal.misc.Unsafe reflectively for constructor-free allocation
and writes to validated record components. Capture uses sun.misc.Unsafe.shouldBeInitialized
and ClassLoader.findLoadedClass to check holders before reading their fields. Standalone
capture also needs java.lang opened for this lookup. Other fields use reflection. Only the
target constructor itself is invoked when replaying a constructor. Array slots and
fields are wired after allocation, then JDK hash maps and sets take their contents from new
ones, whose table size is chosen so that they iterate in the recorded order. The rebuilt before-state must compare equal before execution. Differences
in hash iteration order can prevent comparison. The model omits container options
such as access order, declared reference field types and identity across separate
snapshots. Lambdas created within the replay by JDK code, such as `Comparator.comparing(f)`, can
execute, but a state after or an outcome that holds one yields NOT_COMPARABLE.

`Map.of` and `Set.of` iterate in an order that every JVM draws at random. The five-argument
`Replayer` constructor takes `SessionStarted.immutableOrder()` as its last argument. Fixcheck
and the gate pass that value to each worker. The worker sets `ImmutableCollections.SALT32L`
and `REVERSE` once at startup, before any application code runs. It checks both static final
fields and their exact types first. Offsets always come from the child's JDK. On HotSpot
the child excludes the JDK's SetN and MapN iterators and Set12 classes from compilation.
Otherwise the VM can compile their reads of the two constants before the worker starts,
making the set and map observe different orders in the same JVM. An unknown
layout leaves the JVM's own order alone. A missing order or a salt outside the unsigned
32-bit range selects the previous repeatable fallback (zero and false) on a known layout.

This also affects collections created during a call. A walk can start in the middle of a run of
colliding keys and can go backwards, so inserting the keys in the recorded order does not always
give the recorded table. The worker therefore puts the keys into the slots itself: which slots are
taken does not depend on the order of insertion, and the recorded order says which key is in
which of them. It asks each key once for its hash. It cannot do this for keys that have
another hash code than in the recorded JVM, or after a change to the JDK's implementation.
Contents are still compared without iteration order. If a restored collection iterates in a
different order, or the order cannot be checked, only a replay equal to the recorded one
counts. Changed behaviour or changed input in that case gives NOT_COMPARABLE.

REPRODUCED requires both equivalent outcomes and equivalent after graphs using
CanonicalForm. Differences use breadth-first paths, including alias and cycle changes.
Losses that are not gaps, gaps that were read, incomplete interactions, layout errors and timeouts yield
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
