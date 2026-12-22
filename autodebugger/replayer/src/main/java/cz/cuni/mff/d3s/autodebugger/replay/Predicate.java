package cz.cuni.mff.d3s.autodebugger.replay;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Optional;

/**
 * The only way to run the code of a judgement or a condition over a restored state. Both could hide
 * that they read what was not recorded, or met the outside world, so the checks after the call are
 * not left to them.
 */
final class Predicate {
  private Predicate() {}

  /** What it answered, or the exception that it threw. */
  record Answer(boolean holds, Optional<Throwable> thrown) {}

  static Answer ask(Method method, Object[] arguments, ApplicationLoader loader)
      throws IllegalAccessException {
    Crossings crossings = loader.crossings();
    Answer answer;
    crossings.begin();
    try {
      answer = new Answer((boolean) method.invoke(null, arguments), Optional.empty());
    } catch (InvocationTargetException error) {
      answer = new Answer(false, Optional.of(Objects.requireNonNull(error.getCause())));
    }
    crossings.end();
    // It may have caught the error that a gap or a crossing raises.
    loader.gaps.verify();
    crossings.verify();
    if (loader.restore.doubt().isPresent())
      throw new IllegalArgumentException(loader.restore.doubt().get());
    return answer;
  }
}
