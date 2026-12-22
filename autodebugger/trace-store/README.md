# Trace file v2

Use `TraceFile.create(path)` (truncates) and close the sink. Read with
`try (var events = TraceFile.open(path).events()) { ... }`. The stream checks
the header on first demand. Failures are unchecked I/O exceptions.

All numbers are big endian. Header is ASCII ADBG and int32 version 4,
independent of the SessionStarted metadata. Each event is one frame

    int32 payloadLength | int32 ~payloadLength | payload | uint32 CRC32C(payload)

The complement protects the length against a damaged byte looking like
a longer, torn frame. EOF during header or frame stops iteration. A clean
session must end in SessionEnded, so a torn last event and a kill between
events both leave an incomplete session. A complete bad checksum, invalid
length, unsupported version or malformed payload fails the read. No resync.
CRC detects accidental corruption, it provides no authentication.
Each accept flushes to the OS under the sink lock. Close forces the file to
storage. The crash model is process death, excluding power or disk failure.

Payloads use the trace-model record component order. Tags are one byte,
zero-based in the following frozen order

* TraceEvent — SessionStarted, ProbeInstalled, ProbeFailed, CallRecorded,
  CallsDropped, ProbeRemoved, SessionEnded
* Outcome — Returned, Threw, Unfinished
* HeapNode — Instance, Array, Text, Hashed, EnumConstant, ClassLiteral,
  StaticConstant, Opaque; Lambda has tag 9
* Value — Null, Ref, Primitive

Integers and longs occupy 4 and 8 bytes. Booleans are bytes 0/1. OptionalLong
is a presence boolean followed by the long when present. Lists, maps and
strings begin with an int32 count followed respectively by elements,
key/value pairs in key order, or raw UTF-16 code units (two bytes each,
including unpaired surrogates). Enums are name strings. Primitive bits are
always a long. Per event, payload size is limited to 16 MiB and the sum of
list and map counts to 500,000. Oversized events fail before any frame is
written. Graph depth does not affect decoder stack depth.

Version 2 added the static fields of a snapshot, a list written after its roots.

Version 3 shares heap nodes between snapshots and events of a file, since most state
stays the same from call to call. Each payload begins with a boolean: whether the table
of written nodes is emptied first (the writer does so after 4 MiB of nodes, and after an
event that could not be encoded). The nodes of a snapshot are a count, then alternating
runs until that many are read: a count of new nodes followed by these, which take the
next numbers of the table; and a count of old nodes followed by the number of the first,
the others having consecutive numbers. Tag 8 is an array of primitives of one type: array
type, primitive type, width in bytes (1, 2, 4 or 8), count, and big-endian sign-extended
bits. So a file can only be read from the start, and readers get the same HeapNode object
wherever the writer had one. Older versions are refused.

Version 4 added to SessionStarted how the recorded JVM iterates Set.of and Map.of: a presence
boolean, then the salt as a long and the direction as a boolean.

EventCodec itself is self-contained and has neither sharing nor tag 8. Its format, used
for replay workers and evidence, did not change.
