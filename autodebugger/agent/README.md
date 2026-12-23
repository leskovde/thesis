# Recorder

Attaches to a running JVM (17 or newer, same machine and user) and records calls of chosen methods.

```java
try (RecordingSession session = Recorder.attach(pid, new RecorderConfig(
    Path.of("trace.adbg"), List.of(MethodPattern.parse("shop.Cart#total")), Budgets.DEFAULT))) {
  session.install(List.of(MethodPattern.parse("shop.Order#<init>(I)V")));
  session.remove(List.of(MethodPattern.parse("shop.Cart#*")));
  SessionSummary summary = session.detach();
}
```

When a replay ends at a `Gap.MissingStatic`, ask for that field and record again:

```java
session.captureStatics(List.of(ExtraStatic.parse("shop.Cart#total+shop.Prices.discount")));
```

The same from a shell: `java -jar agent/build/agent/auto-debugger-agent.jar PID TRACE CLASS#METHOD...`,
then `add PATTERN`, `remove PATTERN`, `static PATTERN+CLASS.FIELD` or `detach` on standard input. From the start of a program:
`-javaagent:auto-debugger-agent.jar=trace=FILE,probe=CLASS#METHOD` (also `static=`, `nodes=`, `rate=`,
`queue=`).

## How it works

- The agent jar has two parts. `Bridge`, on the boot class path, is all that instrumented code
  calls and mentions only JDK types. Everything else is under `isolated/` and is loaded by a class
  loader of its own, so it cannot clash with the application's libraries. Of Byte Buddy only the
  repackaged ASM is used: its `Advice` cannot wrap constructors, and one mechanism is enough.
- The client opens a loopback socket and the agent connects back with a one-time token. If the
  client dies, the target detaches by itself.
- State is copied on the calling thread by reading memory, without running application code, and
  converted and written on a background thread. `capture.GraphCapture` can be used on its own, after
  `MemoryAccess.open`.
- Most of a large state is the same before and after a call, and at the next call. A copy keeps the
  numbers that objects had in the previous copy for the same receiver, so unchanged nodes stay equal
  and are kept in memory and written to the file once. Objects are recognised by identity hash code,
  so nothing of the application is kept alive. This saves memory and writing, **not copying**: each
  call still walks its whole state twice.
- Finished calls wait for the writer in at most a sixteenth of the target's maximum heap; beyond that
  they are dropped and counted.
- A constructor cannot catch what `super(...)` throws, because the JVM rejects such bytecode. The
  constructors of application superclasses are therefore watched while a constructor is probed.
- At detach, recording stops first and bytecode is restored second. Each class is compared with
  the bytecode it had before it was changed.

## What a record means

- Calls in progress when the session ends are `Unfinished`, with an empty state after.
- A record is written when its call ends, so children precede parents. Ids follow entry. A parent
  that was dropped leaves a parent id without a record.
- Interactions are attached to every recorded call around them, outermost boundary method only.
- `Snapshot.statics` holds static fields read by the probed method or by methods of the same class
  that it can reach, and mutable static-final objects met in the graph. **Fields read only by
  methods of other classes are not listed** unless `captureStatics` asked for them. A field whose
  class is not initialised is absent: it has no state, and a replay initialises the class afresh.
- A requested field that a call had to do without is named once per method in a `ProbeFailed`,
  with the reason. The call is not marked as lossy. The class is looked up as the probed method would
  see it, so a class that only another loader knows is not found.
- A class that is first initialised during a call has fields in the state after but not before.
  No request can repair the replay of that one call.
- A static-final object of a JDK class, an empty array, an object without fields, or a logger is a
  `StaticConstant` without contents. Any other one is saved in full and named in `statics`.
- A JDK stream or writer that ends in a file or socket is one `Opaque` object. Its buffers are not
  copied: nothing can be done with them without the handle.
- An `Opaque` object that stands for something outside the heap, such as a connection, has the reason
  `resource <n> outside the heap`. The same object has the same `n` in the whole call record, nested
  interactions included; **between records the numbers mean nothing**. The replayer needs them to
  answer calls on such an object.
- Some JDK constants are live, so their name would hide changes. These are `Opaque` with a loss:
  every `ForkJoinPool`, `System.in`, `System.out` and `err` after `setOut`/`setErr`, threads and
  other JVM machinery, and application objects held by the JDK. `GraphCapture.liveConstant` gives
  the reasons why the name of any other constant is enough.
- `Throwable` lacks stack trace and depth. `Pattern` has only `pattern` and `flags`.
- `ProbeRemoved` after a move means that this probe is gone. Redirected calls to native clocks in
  the same class stay until detach.
- A pattern that never matched anything ends as `ProbeFailed`, with `(*)` as descriptor if none
  was given.

- After a constructor that threw, the receiver is null, also when a part of the object exists.
- A constructor that runs as the `super(...)` of another has the subclass object as its receiver.

## Replaying a recording

`ReplayTest` records with the agent and replays with `replayer`; `Reproduced` requires that both
copies of the state before and after agree on every node. Recordings that do not replay today:

- `Hashtable` and `IdentityHashMap` are saved as `Hashed`, because their layout depends on hash
  codes. The replayer does not fill them.
- `Map.of` and `Set.of` iterate in an order that each JVM draws at random. `SessionStarted` holds
  what the recorded JVM drew, but the replayer does not use it yet: a call that reads such a
  collection may be refused.
- `Date`, `Pattern` and `Path` need packages that the replay worker does not open.
- The capacity of a hash container is not in the model. A container that was not grown by
  insertion from empty (a copy, or one with a chosen size) can be refused because its order differs,
  or, when the call makes it grow, **diverge although the program behaves the same**.
- The contents of a `static final` JDK collection are recorded, but the replayer does not refill it.
- A constructor recorded as the `super(...)` of another diverges, since replay makes an object of
  its own class.
- Anything that reaches a handle such as a connection is incomplete. It replays if the call only
  calls methods of the handle that are crossings.
- Anything that reads an `Opaque` lambda; see below.

## Lambdas

The class of a lambda exists only in its JVM, but it calls the method behind the lambda, so its
constant pool names that method, also for lambdas made before attaching. `capture.LambdaClass` reads
it. The pool does not say which entry is the one, so the lambda is `Opaque` unless all others are
accounted for as boxing. On 17 and 21, `LambdaTest` records 27 kinds and makes 22 of them again in
another JVM, with the same answers. Opaque remain: `Integer::intValue` or `Integer::valueOf` between
boxed types, `Object::new`, an `Integer` passed to a method that takes `long`, and classes with a
method handle as class data, which `javac` did not make in any case we tried.

What it takes to make one again is in `RebuiltLambda`, a test helper:

- `LambdaMetafactory` wants all rights of the class in `createdIn`. For classes of the JDK, e.g.
  `Comparator.comparing(..)`, only `Lookup.IMPL_LOOKUP` has them, with `java.lang.invoke` opened.
- The record does not say whether the method is static; no class has both with one descriptor.
- Captured objects must be allocated, not filled, before the lambda that holds them.
- Names such as `lambda$identity$2` are private to one build of the JDK or program. With another
  build they can mean another method.
- A lambda without captured values is usually one object per place in the code. One made again is
  not `==` to what that place yields during the replay.

## Limits

- **Java 11**: attaching is refused before anything is loaded. Supporting it needs class files of
  version 55 for everything that runs in the target. The bridge and the capture code could be
  compiled that way, but the model uses records and sealed types, so the target would have to write
  a raw format that is converted elsewhere.
- Methods of `java.lang`, `jdk.internal` and the concurrent collections, atomics and locks the
  recorder itself uses cannot be probed. Native and abstract methods cannot either.
- A caller that was already running when its own class was probed has no file or line: the JVM
  forgets them for the old version of the method.
- Copies live in the heap of the target until they are written. A snapshot budget far above the
  default of 20,000 can exhaust a small heap.
- State that other threads change during the copy may be torn.
- An exception thrown by the constructor of a JDK superclass is not seen: `Unfinished` with a loss.
- Crossings by other threads that a call started are not attributed to it.
- A method reference to a native clock that was created before attaching is not redirected.
- The JVM announces a class before it lists it as loaded. A class caught in between by a request is
  found within about a second, unless loading it takes longer than that. One caught in between by
  `detach` keeps its instrumented code, which does nothing without a session.
- A class loader that hides the boot class path (some OSGi set-ups) yields `ProbeFailed`.
- Listing the fields of a class for the first time may load, never initialise, the field types.
- Capacity and load factor of hash containers are not saved; `HashMap` subclasses and
  access-ordered maps carry a loss.
- A JDBC driver class loaded during the session whose relation to `java.sql` was unknown at that
  moment is instrumented up to a quarter of a second late; the trace then has a `ProbeFailed`.
- Traces contain whatever the probed methods see, including application system properties.
- The JVM prints a warning about dynamically loaded agents (21 and newer).
