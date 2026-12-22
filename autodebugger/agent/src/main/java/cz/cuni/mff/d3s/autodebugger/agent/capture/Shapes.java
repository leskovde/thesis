package cz.cuni.mff.d3s.autodebugger.agent.capture;

import java.util.concurrent.ConcurrentHashMap;

/**
 * The shapes and resources seen in one session. Kept out of the classes themselves so detaching
 * frees it.
 */
public final class Shapes {
  private final ConcurrentHashMap<Class<?>, Shape> known = new ConcurrentHashMap<>();

  final ResourceNumbers resources = new ResourceNumbers();

  Shape of(Class<?> type) {
    Shape shape = known.get(type);
    if (shape == null) {
      shape = Shape.of(type);
      known.put(type, shape);
    }
    return shape;
  }
}
