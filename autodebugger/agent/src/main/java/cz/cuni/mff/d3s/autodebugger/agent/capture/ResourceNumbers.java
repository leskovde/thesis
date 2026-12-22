package cz.cuni.mff.d3s.autodebugger.agent.capture;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;

/**
 * Gives every resource that a session meets a number of its own. Weak, because the application may
 * rely on a forgotten connection being collected, and numbers are never used twice.
 */
final class ResourceNumbers {
  private final ConcurrentHashMap<Key, Long> known = new ConcurrentHashMap<>();
  private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
  private final AtomicLong latest = new AtomicLong();

  long of(Object resource) {
    for (Reference<?> gone = collected.poll(); gone != null; gone = collected.poll()) {
      known.remove(gone);
    }
    return known.computeIfAbsent(new Key(resource, collected), key -> latest.incrementAndGet());
  }

  /** Equal for the same object, or, once that is gone, only to itself. */
  private static final class Key extends WeakReference<Object> {
    private final int hash;

    Key(Object resource, ReferenceQueue<Object> collected) {
      super(resource, collected);
      hash = System.identityHashCode(resource);
    }

    @Override
    public int hashCode() {
      return hash;
    }

    @Override
    public boolean equals(@Nullable Object other) {
      if (this == other) {
        return true;
      }
      Object resource = get();
      return resource != null && other instanceof Key key && key.refersTo(resource);
    }
  }
}
