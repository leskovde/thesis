package cz.cuni.mff.d3s.autodebugger.agent.capture;

import org.jspecify.annotations.Nullable;

/** A small map from object identity to a number; never calls {@code hashCode} or {@code equals}. */
final class ObjectIndex {
  private @Nullable Object[] keys = new Object[32];
  private int[] values = new int[32];
  private int size;

  /** Makes room for this many objects; only while the index is empty. */
  void expect(int count) {
    int capacity = Integer.highestOneBit(Math.max(16, count)) * 4;
    keys = new Object[capacity];
    values = new int[capacity];
  }

  /** The number stored for the object, or -1. */
  int get(Object key) {
    int at = find(key);
    return keys[at] == null ? -1 : values[at];
  }

  /** Stores a number unless the object already has one. */
  void putIfAbsent(Object key, int value) {
    int at = find(key);
    if (keys[at] != null) {
      return;
    }
    keys[at] = key;
    values[at] = value;
    if (++size * 2 > keys.length) {
      grow();
    }
  }

  private int find(Object key) {
    int mask = keys.length - 1;
    int hash = System.identityHashCode(key);
    int at = (hash ^ (hash >>> 15)) & mask;
    while (keys[at] != null && keys[at] != key) {
      at = (at + 1) & mask;
    }
    return at;
  }

  private void grow() {
    @Nullable Object[] oldKeys = keys;
    int[] oldValues = values;
    keys = new Object[oldKeys.length * 2];
    values = new int[oldKeys.length * 2];
    for (int i = 0; i < oldKeys.length; i++) {
      Object key = oldKeys[i];
      if (key != null) {
        int at = find(key);
        keys[at] = key;
        values[at] = oldValues[i];
      }
    }
  }
}
