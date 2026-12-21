package org.example.support;

/**
 * A running application together with the simulated users of it.
 *
 * <p>Operations within one batch run concurrently and never share mutable state, so what the
 * application computes does not depend on how its threads interleave.
 */
public interface Workload extends AutoCloseable {
  /** Performs the next batch, waits for it, and returns the number of operations in it. */
  int nextBatch() throws Exception;

  @Override
  void close();
}
