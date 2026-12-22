package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.FutureTask;
import org.jspecify.annotations.Nullable;

public final class Worker {
  private Worker() {}

  public static void main(String[] args) throws Exception {
    URL[] urls = new URL[args.length];
    for (int i = 0; i < args.length; i++) urls[i] = Path.of(args[i]).toUri().toURL();
    DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
    DataOutputStream out = new DataOutputStream(System.out);
    System.setIn(InputStream.nullInputStream());
    System.setOut(new PrintStream(OutputStream.nullOutputStream()));
    Memory.fixIterationOrder(
        in.readBoolean()
            ? Optional.of(new TraceEvent.ImmutableOrder(in.readLong(), in.readBoolean()))
            : Optional.empty());
    EffectGuard guard = EffectGuard.install();
    Map<MethodRef, Integer> watched = new HashMap<>();
    int count = in.readInt();
    for (int i = 0; i < count; i++)
      watched.put(new MethodRef(in.readUTF(), in.readUTF(), in.readUTF()), i);
    Set<MethodRef> boundary = new HashSet<>();
    for (int i = in.readInt(); i > 0; i--)
      boundary.add(new MethodRef(in.readUTF(), in.readUTF(), in.readUTF()));
    while (true) {
      CrossingPolicy policy;
      try {
        policy = CrossingPolicy.valueOf(in.readUTF());
      } catch (EOFException end) {
        return;
      }
      CallRecord call = ((TraceEvent.CallRecorded) EventCodec.decode(Protocol.read(in))).call();
      Snapshot before =
          in.readBoolean() ? EventCodec.decodeSnapshot(Protocol.read(in)) : call.before();
      JavaProperty property =
          in.readBoolean()
              ? new JavaProperty(
                  new MethodRef(in.readUTF(), in.readUTF(), in.readUTF()), in.readUTF())
              : null;
      Observation proposed =
          property != null && in.readBoolean() ? Protocol.receive(in, policy) : null;
      JavaCondition condition = in.readBoolean() ? JavaCondition.read(in) : null;
      BitSet entered = new BitSet();
      FutureTask<Observation> task =
          new FutureTask<>(
              () ->
                  observe(
                      urls, boundary, watched, entered, call, before, policy, property, proposed,
                      condition));
      new Thread(null, task, "replay", 0, false).start();
      Protocol.reply(out, guard.check(task.get()));
      out.writeInt(entered.cardinality());
      for (int i = entered.nextSetBit(0); i >= 0; i = entered.nextSetBit(i + 1)) out.writeInt(i);
      out.flush();
    }
  }

  private static Observation observe(
      URL[] urls,
      Set<MethodRef> boundary,
      Map<MethodRef, Integer> watched,
      BitSet entered,
      CallRecord call,
      Snapshot before,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      @Nullable Observation proposed,
      @Nullable JavaCondition condition) {
    Properties properties = System.getProperties();
    Locale locale = Locale.getDefault();
    TimeZone zone = TimeZone.getDefault();
    try {
      System.setProperties((Properties) properties.clone());
      Ambient ambient = call.ambient();
      ambient.properties().forEach(System::setProperty);
      Locale.setDefault(Locale.forLanguageTag(ambient.locale()));
      TimeZone timeZone = TimeZone.getTimeZone(ambient.timeZone());
      if (!timeZone.getID().equals(ambient.timeZone()))
        return new Observation.NotComparable("Unknown zone " + ambient.timeZone(), policy);
      TimeZone.setDefault(timeZone);
      Set<MethodRef> methods = new HashSet<>(boundary);
      for (Interaction interaction : call.interactions()) methods.add(interaction.method());
      if (methods.contains(call.method())
          || Catalogue.direct(call.method())
          || JdkCalls.adapts(call.method()))
        return new Observation.NotComparable("Target is itself a crossing", policy);
      try (ApplicationLoader loader =
          new ApplicationLoader(
              urls,
              property != null
                  ? property.method()
                  : condition != null ? condition.method() : call.method(),
              methods,
              property == null && condition == null ? call.interactions() : List.of(),
              policy,
              watched,
              entered)) {
        Thread.currentThread().setContextClassLoader(loader);
        return run(call, before, loader, policy, property, proposed, condition);
      }
    } catch (Throwable failure) {
      return new Observation.NotComparable(failure.toString(), policy);
    } finally {
      System.setProperties(properties);
      Locale.setDefault(locale);
      TimeZone.setDefault(zone);
    }
  }

  private static Observation run(
      CallRecord call,
      Snapshot before,
      ApplicationLoader loader,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      @Nullable Observation proposed,
      @Nullable JavaCondition condition)
      throws ReflectiveOperationException {
    try {
      if (property != null) return property.invoke(call, loader, proposed);
      if (condition != null) {
        loader.host(condition, call.method());
        return condition.ask(call, before, loader);
      }
      return Invocation.run(call, before, loader, policy);
    } catch (Throwable failure) {
      // Whatever went wrong after a gap was read, the gap is the reason.
      if (loader.gaps.touched().isEmpty()) throw failure;
      return new Observation.NotComparable(loader.gaps.reason(), policy, loader.gaps.touched());
    }
  }
}
