package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * An untrusted predicate over the state before a call. Unlike a {@link JavaProperty} it judges
 * nothing, never learns the outcome, and is refused if it does more than look at the state.
 *
 * @param source what its author wrote
 * @param classes the compiled classes by binary name; they are sent to the worker
 */
public record JavaCondition(String source, MethodRef method, Map<String, byte[]> classes) {
  public JavaCondition {
    classes = Collections.unmodifiableMap(new TreeMap<>(classes));
  }

  /** The digest of the class file. If there are several, of all names and files in name order. */
  public String sha256() {
    if (classes.size() == 1) return JavaProperty.digest(classes.values().iterator().next());
    var all = new ByteArrayOutputStream();
    classes.forEach(
        (name, bytes) -> {
          byte[] header = (name + "\n" + bytes.length + "\n").getBytes(StandardCharsets.UTF_8);
          all.writeBytes(header);
          all.writeBytes(bytes);
        });
    return JavaProperty.digest(all.toByteArray());
  }

  /** Returns the answer, or the exception that the condition threw. Any other end is a refusal. */
  Observation ask(CallRecord call, Snapshot before, ApplicationLoader loader)
      throws ReflectiveOperationException {
    Restore restore = loader.restore;
    restore.validate(before);
    Class<?> owner = restore.type(call.method().className());
    Class<?>[] types =
        MethodType.fromMethodDescriptorString(call.method().descriptor(), loader)
            .insertParameterTypes(0, owner)
            .parameterArray();
    List<Field> statics = restore.staticFields(before);
    Object[] roots = restore.before(before, statics, types);
    loader.gaps.verify();
    if (!Canonical.equivalent(
        before, restore.capture().knowing(owner).capture(types, roots, statics)))
      throw new IllegalArgumentException("Cannot reconstruct before");
    MethodType type = MethodType.fromMethodDescriptorString(method.descriptor(), loader);
    Method predicate =
        loader
            .loadClass(method.className())
            .getDeclaredMethod(method.name(), type.parameterArray());
    if (!Modifier.isStatic(predicate.getModifiers()) || predicate.getReturnType() != boolean.class)
      throw new IllegalArgumentException("Expected a static boolean condition");
    predicate.setAccessible(true);
    boolean takesReceiver = type.parameterCount() == roots.length;
    if (takesReceiver && roots[0] == null)
      throw new IllegalArgumentException("It wants a receiver, and the call has none");
    Object[] args = Arrays.copyOfRange(roots, takesReceiver ? 0 : 1, roots.length);
    boolean holds = false;
    Throwable thrown = null;
    Crossings crossings = loader.crossings();
    crossings.begin();
    try {
      holds = (boolean) predicate.invoke(null, args);
    } catch (InvocationTargetException error) {
      thrown = Objects.requireNonNull(error.getCause());
    }
    crossings.end();
    // Before anything else, because the condition may have caught the error that a gap raises.
    loader.gaps.verify();
    // And next, because the condition may have caught the exception of a call that it must not
    // make.
    crossings.verify();
    if (thrown instanceof LinkageError || thrown instanceof VirtualMachineError)
      throw new IllegalArgumentException("It failed with " + thrown);
    ReflectiveCapture end = restore.capture().knowing(owner);
    Snapshot left = end.capture(types, roots, statics);
    if (end.unsupported() >= 0 || !Canonical.equivalent(before, left))
      throw new IllegalArgumentException(
          "It changed the state that it was given, at "
              + Compare.difference("after", before, left).path());
    // The recording does not tell enough about the state, which is not the condition's fault.
    if (restore.doubt().isPresent())
      return new Observation.NotComparable(
          restore.doubt().get(), CrossingPolicy.STRICT, Optional.of(new Gap.Unread("before")));
    Outcome outcome =
        thrown != null
            ? restore.capture().failure(thrown)
            : new Outcome.Returned(
                new Snapshot(
                    List.of(), List.of(new Value.Primitive(PrimitiveType.BOOLEAN, holds ? 1 : 0))));
    return new Observation.Observed(outcome, before, CrossingPolicy.STRICT, restore.untouched());
  }

  void write(DataOutputStream out) throws IOException {
    out.writeUTF(method.className());
    out.writeUTF(method.name());
    out.writeUTF(method.descriptor());
    out.writeInt(classes.size());
    for (var type : classes.entrySet()) {
      out.writeUTF(type.getKey());
      Protocol.write(out, type.getValue());
    }
  }

  /** The worker has no use for the source. */
  static JavaCondition read(DataInputStream in) throws IOException {
    MethodRef method = new MethodRef(in.readUTF(), in.readUTF(), in.readUTF());
    Map<String, byte[]> classes = new TreeMap<>();
    for (int i = in.readInt(); i > 0; i--) classes.put(in.readUTF(), Protocol.read(in));
    return new JavaCondition("", method, classes);
  }
}
