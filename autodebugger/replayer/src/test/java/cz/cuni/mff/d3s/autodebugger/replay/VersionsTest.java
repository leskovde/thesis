package cz.cuni.mff.d3s.autodebugger.replay;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Observations written by hand, for what two real replays show only by chance. */
class VersionsTest {
  private static final Gap LONG = new Gap.Unread("before/this" + ".next".repeat(1000));

  private static Snapshot thread() {
    var node = new HeapNode.Opaque("java.lang.Thread", "Unsupported object");
    return new Snapshot(List.of(node), List.of(new Value.Ref(0)));
  }

  private static Observation.Observed observed(
      Map<Integer, String> result, Map<Integer, String> after, String doubt) {
    return new Observation.Observed(
        new Outcome.Returned(thread()),
        thread(),
        CrossingPolicy.STRICT,
        Untouched.NONE,
        UnreadLambdas.NONE,
        new Unsaved(result, after, Optional.of(doubt).filter(d -> !d.isEmpty())),
        Writes.NONE);
  }

  private static Observation.Observed result(int node, String doubt) {
    return observed(Map.of(0, Unsaved.place(LONG, node)), Map.of(), doubt);
  }

  @Test
  void aChanceOrderIsNotBlamedOnTheChange() {
    var chance = new Verdict.NotComparable("chance");
    assertEquals(chance, Replayer.compare(result(1, "chance"), result(2, "")));
    assertEquals(chance, Replayer.compare(result(1, ""), result(2, "chance")));
    assertEquals(
        new Verdict.Reproduced(), Replayer.compare(result(1, "chance"), result(1, "chance")));
  }

  @Test
  void placesWithLongPathsDiffer() {
    assertEquals(
        new Verdict.Diverged("outcome/return"), Replayer.compare(result(1, ""), result(2, "")));
    var old = observed(Map.of(), Map.of(0, Unsaved.place(LONG, 1)), "");
    var next = observed(Map.of(), Map.of(0, Unsaved.place(LONG, 2)), "");
    assertEquals(new Verdict.Diverged("after/receiver"), Replayer.compare(old, next));
  }

  @Test
  void aThrownUnsavedObjectIsNamedToo() {
    var seen = result(1, "");
    var thrown =
        new Observation.Observed(
            new Outcome.Threw("java.lang.Thread", thread()),
            seen.after(),
            seen.policy(),
            seen.gaps(),
            seen.unread(),
            seen.unsaved(),
            seen.writes());
    var other =
        new Observation.Observed(
            thrown.outcome(),
            seen.after(),
            seen.policy(),
            seen.gaps(),
            seen.unread(),
            result(2, "").unsaved(),
            seen.writes());
    assertEquals(new Verdict.Diverged("outcome/throw"), Replayer.compare(thrown, other));
    assertEquals(new Verdict.Diverged("outcome"), Replayer.compare(thrown, seen));
  }

  @Test
  void onlyStrictReplaysAreCompared() {
    var seen = result(1, "");
    var loose =
        new Observation.Observed(seen.outcome(), seen.after(), CrossingPolicy.MATCH_RECORDED);
    assertThrows(IllegalArgumentException.class, () -> Replayer.compare(seen, loose));
    assertThrows(IllegalArgumentException.class, () -> Replayer.compare(loose, seen));
  }

  @Test
  void placesAndDoubtReachTheCaller() throws IOException {
    var seen =
        observed(
            Map.of(0, Unsaved.place(LONG, 1)), Map.of(0, Unsaved.place(LONG, 2)), "some doubt");
    var bytes = new ByteArrayOutputStream();
    Protocol.reply(new DataOutputStream(bytes), seen);
    var in = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
    assertEquals(seen, Protocol.receive(in, CrossingPolicy.STRICT));
  }
}
