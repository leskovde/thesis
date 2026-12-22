package cz.cuni.mff.d3s.autodebugger.store;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.util.*;
import net.jqwik.api.*;

class CodecProperties {
  @Property
  void allEventsRoundTrip(
      @ForAll String text,
      @ForAll long bits,
      @ForAll boolean parent,
      @ForAll PrimitiveType type,
      @ForAll Loss.Kind kind)
      throws IOException {
    String raw = text + "\ud800x\udfff";
    MethodRef method = new MethodRef("Test", "example", "()V");
    Value ref = new Value.Ref(0);
    Snapshot graph =
        new Snapshot(
            List.of(
                new HeapNode.Instance("Test", List.of(new HeapNode.Field("Test", raw, ref))),
                new HeapNode.Array("[I", List.of(new Value.Primitive(type, bits))),
                new HeapNode.Text(raw),
                new HeapNode.Hashed("M", List.of(new HeapNode.Entry(ref, new Value.Null()))),
                new HeapNode.EnumConstant("E", raw),
                new HeapNode.ClassLiteral(raw),
                new HeapNode.StaticConstant("T", "D", raw),
                new HeapNode.Lambda(
                    "L", List.of("F", raw), new MethodRef("L", "m", "()V"), List.of(ref)),
                new HeapNode.Opaque("O", raw)),
            List.of(
                ref,
                new Value.Primitive(PrimitiveType.DOUBLE, bits | 0x7ff0000000000001L),
                new Value.Primitive(PrimitiveType.FLOAT, (bits & 0xffffffffL) | 0x7f800001L)),
            List.of(new Snapshot.StaticField("D", raw, ref)));
    var losses = List.of(new Loss(kind, raw, text));
    Snapshot one = new Snapshot(graph.nodes(), List.of(ref));
    var call =
        new CallRecord(
            1,
            parent ? OptionalLong.of(0) : OptionalLong.empty(),
            method,
            bits,
            raw,
            bits,
            42,
            new CallSite("A", "b", text, -1),
            new Ambient("en", "UTC", Map.of(text, raw)),
            graph,
            List.of(
                new Interaction(method, graph, new Outcome.Returned(one), one, losses),
                new Interaction(method, one, new Outcome.Unfinished(), graph, List.of())),
            new Outcome.Threw(text, one),
            graph,
            losses);
    assertEquals(graph, EventCodec.decodeSnapshot(EventCodec.encodeSnapshot(graph)));
    assertEquals(
        call.outcome(), EventCodec.decodeOutcome(EventCodec.encodeOutcome(call.outcome())));
    for (TraceEvent event :
        List.of(
            new TraceEvent.SessionStarted(1, raw, bits, parent),
            new TraceEvent.SessionStarted(
                1, raw, bits, true, Optional.of(new TraceEvent.ImmutableOrder(bits, parent))),
            new TraceEvent.ProbeInstalled(method),
            new TraceEvent.ProbeFailed(method, raw),
            new TraceEvent.CallRecorded(call),
            new TraceEvent.CallsDropped(method, bits, text),
            new TraceEvent.ProbeRemoved(method),
            new TraceEvent.SessionEnded(bits, 42))) {
      assertEquals(event, EventCodec.decode(EventCodec.encode(event)));
    }
  }
}
