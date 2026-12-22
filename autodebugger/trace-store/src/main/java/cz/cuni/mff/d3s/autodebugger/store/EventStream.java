package cz.cuni.mff.d3s.autodebugger.store;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Payloads of consecutive events of one file. A heap node that was already written, recognised by
 * identity, becomes a reference, because most of the state stays the same from call to call. Each
 * direction needs an instance of its own, which sees every event in order.
 */
final class EventStream {
  /** When this much was added the table is emptied, which bounds the memory of both sides. */
  private static final int TABLE_BYTES = 4 * 1024 * 1024;

  private final IdentityHashMap<HeapNode, Integer> numbers = new IdentityHashMap<>();
  private final List<HeapNode> nodes = new ArrayList<>();
  private int added;
  private int tableBytes;
  private boolean isStale;

  /** If this fails, nothing of the event may be written, and the next one starts a new table. */
  byte[] encode(TraceEvent event) throws IOException {
    boolean isNew = isStale || tableBytes > TABLE_BYTES;
    if (isNew) {
      clear();
    }
    isStale = true;
    byte[] payload = EventCodec.encode(event, isNew, this);
    isStale = false;
    return payload;
  }

  TraceEvent decode(byte[] payload) throws IOException {
    return EventCodec.decode(payload, this);
  }

  void clear() {
    numbers.clear();
    nodes.clear();
    added = 0;
    tableBytes = 0;
  }

  /** The number of a written node, or -1. */
  int find(HeapNode node) {
    return numbers.getOrDefault(node, -1);
  }

  void wrote(HeapNode node, int bytes) {
    numbers.put(node, added++);
    tableBytes += bytes;
  }

  void read(HeapNode node) {
    nodes.add(node);
  }

  HeapNode get(int number) throws IOException {
    if (number < 0 || number >= nodes.size()) {
      throw new IOException("Unknown shared node " + number);
    }
    return nodes.get(number);
  }
}
