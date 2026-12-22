package cz.cuni.mff.d3s.autodebugger.agent.capture;

import org.jspecify.annotations.Nullable;

/**
 * A finished copy and the number that each object had in it. Giving an object the same number again
 * keeps the nodes that refer to it unchanged, so a later copy can share them.
 *
 * <p>Objects are recognised by identity hash code alone, so none is kept alive. Two objects with
 * the same code only cost some sharing, because a number is a free choice.
 */
public final class Earlier {
  final RawGraph graph;
  private final int[] hashes;
  private final int[] numbers;

  Earlier(RawGraph graph, int[] hashOf) {
    this.graph = graph;
    int capacity = Integer.highestOneBit(Math.max(8, hashOf.length * 2)) * 2;
    hashes = new int[capacity];
    numbers = new int[capacity];
    for (int i = 0; i < hashOf.length; i++) {
      int at = find(hashOf[i]);
      if (numbers[at] == 0) {
        hashes[at] = hashOf[i];
        numbers[at] = i + 1;
      }
    }
  }

  /** A later copy that contains the same objects under the same numbers. */
  Earlier(RawGraph graph, Earlier sameObjects) {
    this.graph = graph;
    hashes = sameObjects.hashes;
    numbers = sameObjects.numbers;
  }

  public RawGraph graph() {
    return graph;
  }

  /** Whether this copy began with the object as its receiver. */
  boolean startsWith(@Nullable Object receiver) {
    return receiver != null && numberOf(System.identityHashCode(receiver)) == 0;
  }

  /** The number of the object with this identity hash code, or -1. */
  int numberOf(int hash) {
    return numbers[find(hash)] - 1;
  }

  private int find(int hash) {
    int mask = hashes.length - 1;
    int at = (hash ^ (hash >>> 15)) & mask;
    while (numbers[at] != 0 && hashes[at] != hash) {
      at = (at + 1) & mask;
    }
    return at;
  }
}
