# Boundary catalogue

`JdkBoundary` lists, as data, the JDK methods whose result or effect depends on the world outside
the program. The recorder saves calls to them as interactions; the replayer answers them from the
record. Checked against JDK 17 and 21.

- A `BoundaryMethod` with an empty descriptor means every non-abstract overload.
- `Reach.IMPLEMENTATIONS` means the owner is an interface: the crossing happens in every class that
  implements it (JDBC drivers), and the name `*` means every method the interface has.
- When one boundary method calls another, only the outermost call is the crossing.
- `isNative` methods have no body to instrument. Redirect the calls to them instead, in application
  classes and in the JDK classes listed by `callersOfNatives()`.
- `handles()` are types whose objects stand for something outside the heap. Their state cannot be
  saved, only the fact that they were there.

## Not covered

- Console output: `FileOutputStream` writes to the standard output and error descriptors. Repeating
  them is harmless, and treating every log line as a crossing would drown a recording.
- System properties, default locale and time zone. They belong to `Ambient`.
- Crossings by native code, by reflection or a method reference to a *native* method
  (`System::nanoTime` stored in a field), and
  `RandomAccessFile.getFilePointer`, `length` and `setLength` (native on some JDKs).
- Asynchronous I/O: `HttpClient.sendAsync`, asynchronous channels, selectors, memory-mapped files.
- Values that depend on the scheduler or the heap: thread interleaving, identity hash codes,
  `Runtime.freeMemory`-like values read by JDK code, garbage collection and reference queues.
- Hidden JDK state such as the iteration salt of `Set.of` or the seeds of `SplittableRandom`.
- Iterating a `DirectoryStream`, and walking a tree with `Files.walk` or `Files.walkFileTree`; the
  `Files` calls these make internally are listed.
- Libraries that reach the outside world through their own native code.
