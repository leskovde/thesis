package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.net.*;
import java.nio.file.Path;
import java.security.*;
import java.util.*;
import org.jspecify.annotations.Nullable;

/** A locally trusted entry point. The child checks the bytes it actually defines. */
public record JavaProperty(MethodRef method, String sha256) {
  private static final int LONGEST_CAUSE = 500;

  public static JavaProperty of(Method method) throws IOException {
    Class<?> owner = method.getDeclaringClass();
    String descriptor =
        MethodType.methodType(method.getReturnType(), method.getParameterTypes())
            .descriptorString();
    String resource = "/" + owner.getName().replace('.', '/') + ".class";
    try (InputStream input = owner.getResourceAsStream(resource)) {
      if (input == null) throw new IOException("Missing " + resource);
      return new JavaProperty(
          new MethodRef(owner.getName(), method.getName(), descriptor),
          digest(input.readAllBytes()));
    }
  }

  /** Pins the class as it is on this path now, without loading it. */
  public static JavaProperty of(MethodRef method, List<Path> classPath) throws IOException {
    URL[] urls = new URL[classPath.size()];
    for (int i = 0; i < urls.length; i++) urls[i] = classPath.get(i).toUri().toURL();
    String resource = method.className().replace('.', '/') + ".class";
    try (URLClassLoader loader = new URLClassLoader(urls, null);
        InputStream input = loader.getResourceAsStream(resource)) {
      if (input == null) throw new IOException("Missing " + resource);
      return new JavaProperty(method, digest(input.readAllBytes()));
    }
  }

  static String digest(byte[] raw) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
    } catch (NoSuchAlgorithmException missing) {
      throw new AssertionError(missing);
    }
  }

  private static final MethodType FULL =
      MethodType.methodType(
          boolean.class, Object[].class, Object.class, Throwable.class, Object[].class);

  private static final MethodType RELATION =
      FULL.appendParameterTypes(Object.class, Throwable.class, Object[].class);

  public boolean isRelation() {
    return method.descriptor().equals(RELATION.descriptorString());
  }

  Observation invoke(CallRecord call, ApplicationLoader loader, @Nullable Observation proposed)
      throws ReflectiveOperationException {
    Class<?> owner = loader.define(method.className(), this);
    MethodType type = MethodType.fromMethodDescriptorString(method.descriptor(), loader);
    Method target = owner.getDeclaredMethod(method.name(), type.parameterArray());
    if (!Modifier.isStatic(target.getModifiers())
        || type.returnType() != boolean.class
        || target.getReturnType() != boolean.class)
      throw new IllegalArgumentException("Expected a static boolean property");
    target.setAccessible(true);
    Restore restore = loader.restore;
    Object[] before = values(restore, call.before(), "before");
    Object[] result = values(restore, Compare.state(call.outcome()), "outcome");
    Object[] args;
    if (proposed != null) {
      if (!type.equals(RELATION) || !(proposed instanceof Observation.Observed next))
        throw new IllegalArgumentException("Expected two behaviours and a seven-argument relation");
      boolean threw = call.outcome() instanceof Outcome.Threw;
      boolean failed = next.outcome() instanceof Outcome.Threw;
      Object[] second = values(restore, Compare.state(next.outcome()), "new/outcome");
      args =
          new Object[] {
            before,
            threw || result.length == 0 ? null : result[0],
            threw ? result[0] : null,
            values(restore, call.after(), "after"),
            failed || second.length == 0 ? null : second[0],
            failed ? second[0] : null,
            values(restore, next.after(), "new/after")
          };
    } else if (type.equals(FULL)) {
      boolean threw = call.outcome() instanceof Outcome.Threw;
      args =
          new Object[] {
            before,
            threw || result.length == 0 ? null : result[0],
            threw ? result[0] : null,
            values(restore, call.after(), "after")
          };
    } else {
      if (call.outcome() instanceof Outcome.Threw)
        throw new IllegalArgumentException("Typed property requires normal return");
      args = Arrays.copyOfRange(before, 1, call.before().roots().size() + result.length);
      if (result.length != 0) args[args.length - 1] = result[0];
    }
    Predicate.Answer said = Predicate.ask(target, args, loader);
    if (said.thrown().isPresent())
      return new Observation.NotComparable(cause(said.thrown().get()), CrossingPolicy.STRICT);
    Value answer = new Value.Primitive(PrimitiveType.BOOLEAN, said.holds() ? 1 : 0);
    return new Observation.Observed(
        new Outcome.Returned(new Snapshot(List.of(), List.of(answer))),
        call.after(),
        CrossingPolicy.STRICT);
  }

  /** For whoever wrote the rule: what it threw and in which of its lines. */
  private String cause(Throwable thrown) throws NoSuchMethodException {
    Class<?> type = thrown.getClass();
    String text = type.getName();
    // The rule has finished. Only use the JDK's getters, which cannot run code from the rule.
    if (type.getMethod("getMessage").getDeclaringClass() == Throwable.class) {
      String message = thrown.getMessage();
      if (message != null) text += ": " + message;
    }
    // An address differs in each run, and a report should not.
    text = text.replaceAll("@[0-9a-f]+\\b", "@...");
    if (text.length() > LONGEST_CAUSE) text = text.substring(0, LONGEST_CAUSE) + "...";
    String reason = "The rule threw " + text;
    if (type.getMethod("getStackTrace").getDeclaringClass() == Throwable.class)
      for (var frame : thrown.getStackTrace())
        if (frame.getClassName().equals(method.className()))
          return reason + ", at " + frame.getFileName() + ":" + frame.getLineNumber();
    return reason;
  }

  // Keep the two graphs independent, even when both mention a static field.
  private static Object[] values(Restore restore, Snapshot state, String where)
      throws ReflectiveOperationException {
    restore.validate(state);
    List<Value> roots = new ArrayList<>(state.roots());
    for (var field : state.statics()) roots.add(field.value());
    return restore.values(new Snapshot(state.nodes(), roots), where);
  }
}
