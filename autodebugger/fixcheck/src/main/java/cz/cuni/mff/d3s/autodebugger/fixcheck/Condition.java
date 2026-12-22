package cz.cuni.mff.d3s.autodebugger.fixcheck;

import cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Answer;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.*;
import java.nio.file.Path;
import java.util.*;

/** Pin a trusted predicate once. Only the property worker initializes and runs the class. */
public final class Condition {
  private Condition() {}

  public static JavaProperty pin(List<Path> paths, String name)
      throws IOException, ClassNotFoundException {
    int split = name.indexOf('#');
    if (split <= 0) throw new IllegalArgumentException("Use Class#method for --condition");
    URL[] urls = new URL[paths.size()];
    for (int i = 0; i < urls.length; i++) urls[i] = paths.get(i).toUri().toURL();
    try (var loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
      Class<?> owner = Class.forName(name.substring(0, split), false, loader);
      var matches =
          Arrays.stream(owner.getDeclaredMethods())
              .filter(
                  m ->
                      Modifier.isStatic(m.getModifiers())
                          && m.getName().equals(name.substring(split + 1))
                          && m.getReturnType() == boolean.class)
              .toList();
      if (matches.size() != 1)
        throw new IllegalArgumentException("Expected one static boolean method named " + name);
      return JavaProperty.of(matches.get(0));
    }
  }

  public record Result(Answer answer, String reason) {}

  public static Result evaluate(CallRecord call, JavaProperty predicate, Replayer worker) {
    // JavaProperty accepts the original arguments followed by a result, if present. Give
    // it a void execution with no exit state, even for calls that threw.
    var empty = new Snapshot(List.of(), List.of());
    var input =
        new CallRecord(
            call.id(),
            call.parent(),
            call.method(),
            call.threadId(),
            call.threadName(),
            call.startNanos(),
            0,
            call.caller(),
            call.ambient(),
            call.before(),
            List.of(),
            new Outcome.Returned(empty),
            empty,
            call.losses().stream()
                .filter(
                    loss ->
                        !loss.where().startsWith("after/") && !loss.where().startsWith("outcome/"))
                .toList());
    return judge(input, predicate, worker);
  }

  public static Result judge(CallRecord execution, JavaProperty predicate, Replayer worker) {
    return answer(worker.property(execution, predicate));
  }

  public static Result answer(Observation result) {
    if (result instanceof Observation.NotComparable failure)
      return new Result(Answer.NO_ANSWER, failure.reason());
    var outcome = ((Observation.Observed) result).outcome();
    if (outcome instanceof Outcome.Returned returned
        && returned.result().roots().size() == 1
        && returned.result().roots().get(0) instanceof Value.Primitive value
        && value.type() == PrimitiveType.BOOLEAN)
      return new Result(value.bits() == 1 ? Answer.HOLDS : Answer.DOES_NOT_HOLD, "");
    return new Result(Answer.NO_ANSWER, "No boolean result");
  }
}
