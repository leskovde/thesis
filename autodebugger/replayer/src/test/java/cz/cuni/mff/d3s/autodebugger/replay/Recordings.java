package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.function.Supplier;
import javax.tools.ToolProvider;
import org.jspecify.annotations.Nullable;

/** A synchronous test-only observer. No probes or instrumentation. */
final class Recordings {
  private Recordings() {}

  static Replayer worker(Set<MethodRef> crossings) throws Exception {
    Path cp = Path.of(Example.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    return new Replayer(List.of(cp), crossings, Duration.ofSeconds(10));
  }

  /**
   * Asks a condition over the receiver and the arguments of this call. It is compiled here, because
   * one on the class path would replace a class of the program.
   */
  static Observation condition(
      Replayer worker, CallRecord call, String parameters, String body, Path directory)
      throws Exception {
    String pack = Recordings.class.getPackageName();
    Path file = directory.resolve("Guess.java");
    Files.writeString(
        file,
        "package %s; import java.util.*; class Guess { static boolean wrong(%s) { %s } }"
            .formatted(pack, parameters, body));
    String path = System.getProperty("java.class.path");
    String to = directory.toString();
    int exit =
        ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "-cp", path, "-d", to, file.toString());
    if (exit != 0) throw new IllegalArgumentException("The condition does not compile");
    String name = pack + ".Guess";
    byte[] bytes = Files.readAllBytes(directory.resolve(name.replace('.', '/') + ".class"));
    String owner = "(L" + call.method().className().replace('.', '/') + ";";
    String given = call.method().descriptor();
    var method =
        new MethodRef(name, "wrong", owner + given.substring(1, given.indexOf(')') + 1) + "Z");
    return worker.condition(
        new Neighbour(call, call.before()), new JavaCondition("", method, Map.of(name, bytes)));
  }

  static CallRecord record(String name, Object... args) throws Exception {
    for (Method m : Example.class.getDeclaredMethods())
      if (m.getName().equals(name)) return capture(m, null, args);
    throw new NoSuchMethodException(name);
  }

  static CallRecord capture(Executable method, @Nullable Object receiver, Object... args)
      throws Exception {
    return captureWithStatics(List.of(), method, receiver, args);
  }

  static CallRecord captureWithStatics(
      List<Field> statics, Executable method, @Nullable Object receiver, Object... args)
      throws Exception {
    return captureWith(ReflectiveCapture::new, statics, method, receiver, args);
  }

  static CallRecord captureWith(
      Supplier<ReflectiveCapture> capture,
      List<Field> statics,
      Executable method,
      @Nullable Object receiver,
      Object... args)
      throws Exception {
    Class<?> owner = method.getDeclaringClass();
    Class<?> result = method instanceof Method m ? m.getReturnType() : void.class;
    MethodType type = MethodType.methodType(result, method.getParameterTypes());
    MethodRef ref =
        new MethodRef(
            owner.getName(),
            method instanceof Method ? method.getName() : "<init>",
            type.descriptorString());
    Class<?>[] types = type.insertParameterTypes(0, owner).parameterArray();
    Object[] roots = new Object[args.length + 1];
    roots[0] = receiver;
    System.arraycopy(args, 0, roots, 1, args.length);
    Snapshot before = capture.get().knowing(owner).capture(types, roots, statics);
    Outcome outcome;
    try {
      Object returned;
      if (method instanceof Method m) returned = m.invoke(receiver, args);
      else {
        roots[0] = ((Constructor<?>) method).newInstance(args);
        returned = null;
      }
      outcome = capture.get().knowing(owner).result(result, returned);
    } catch (InvocationTargetException e) {
      outcome = capture.get().knowing(owner).failure(Objects.requireNonNull(e.getCause()));
    }
    Snapshot after = capture.get().knowing(owner).capture(types, roots, statics);
    List<Loss> losses = new ArrayList<>();
    declare(before, new Places(before, "before"), losses);
    declare(Compare.state(outcome), new Places(outcome, "outcome"), losses);
    declare(after, new Places(after, "after"), losses);
    return new CallRecord(
        1,
        OptionalLong.empty(),
        ref,
        1,
        "main",
        0,
        1,
        new CallSite("Test", "test", "Test.java", 1),
        new Ambient(Locale.getDefault().toLanguageTag(), TimeZone.getDefault().getID(), Map.of()),
        before,
        List.of(),
        outcome,
        after,
        losses);
  }

  private static void declare(Snapshot graph, Places places, List<Loss> losses) {
    for (int i = 0; i < graph.nodes().size(); i++)
      if (graph.nodes().get(i) instanceof HeapNode.Opaque opaque)
        losses.add(new Loss(Loss.Kind.UNSUPPORTED_OBJECT, places.of(i), opaque.reason()));
  }

  static CallRecord change(
      CallRecord c,
      MethodRef method,
      Ambient ambient,
      List<Interaction> interactions,
      Outcome outcome,
      Snapshot after) {
    return new CallRecord(
        c.id(),
        c.parent(),
        method,
        c.threadId(),
        c.threadName(),
        c.startNanos(),
        c.durationNanos(),
        c.caller(),
        ambient,
        c.before(),
        interactions,
        outcome,
        after,
        c.losses());
  }
}
