# Spikes (throwaway evidence, not product code)

## attach
A Java agent (Byte Buddy) attaches to a JVM started without any agent, records calls, then detaches.
JDK 21, macOS arm64: 14,075 recorded calls matched the application's own log exactly (3 threads, exceptions,
nulls, arrays, receiver field, caller line). After detach, with the recorder left open, 0 further calls were recorded.
Not covered: object graphs, constructors, overhead under load, state from before attaching, other JDKs.

## proof
`BEND_NO_TELEMETRY=1 ~/.bend/bin/bend PROOF.bend` (Bend 2.0.41) prints ALL PROOFS CHECK.
Laws: recording does not change behaviour; every recorded call replays to the same outcome; every call made while
attached is recorded once and in order.
This proves the DESIGN MODEL only: one thread, one numeric field, no I/O or clock. It says nothing directly about
the Java code. `--verdict` (independent kernel, needs Lean 4.34.0) has not been run.
