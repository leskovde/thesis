package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.FutureTask;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

public final class Worker {
  /** Before the replays of another JVM's calls change the property. */
  static final String JAVA = System.getProperty("java.version", "");

  private Worker() {}

  /** Arguments: the length of the class path, its entries, then those of the recorded program. */
  public static void main(String[] args) throws Exception {
    int length = Integer.parseInt(args[0]);
    URL[] urls = urls(Arrays.asList(args).subList(1, length + 1));
    var programs = new Programs(urls, urls(Arrays.asList(args).subList(length + 1, args.length)));
    DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
    DataOutputStream out = new DataOutputStream(System.out);
    System.setIn(InputStream.nullInputStream());
    System.setOut(new PrintStream(OutputStream.nullOutputStream()));
    EffectGuard guard = EffectGuard.install();
    Memory.fixIterationOrder();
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
      FutureTask<Observation> task =
          new FutureTask<>(
              () -> observe(urls, programs, boundary, call, before, policy, property, guard));
      new Thread(null, task, "replay", 0, false).start();
      Protocol.reply(out, guard.check(task.get()));
      out.flush();
    }
  }

  private static URL[] urls(List<String> paths) throws MalformedURLException {
    URL[] urls = new URL[paths.size()];
    for (int i = 0; i < urls.length; i++) urls[i] = Path.of(paths.get(i)).toUri().toURL();
    return urls;
  }

  /** What a replay needs to know about recorded lambdas. */
  private record Recorded(
      Programs programs, String java, boolean postponed, List<Snapshot> graphs) {
    Lambdas lambdas(Predicate<MethodRef> isCrossing) {
      return new Lambdas(programs, isCrossing, java, postponed, graphs);
    }
  }

  /**
   * Makes the recorded lambdas only for a call that reads one. Then others do not depend on whether
   * that is possible, on the version of the program, nor on what the lambdas captured.
   */
  private static Observation observe(
      URL[] urls,
      Programs programs,
      Set<MethodRef> boundary,
      CallRecord call,
      Snapshot before,
      CrossingPolicy policy,
      @Nullable JavaProperty property,
      EffectGuard guard) {
    List<Snapshot> graphs = new ArrayList<>(List.of(before));
    call.interactions().forEach(crossing -> graphs.add(Compare.state(crossing.outcome())));
    if (property != null) graphs.addAll(List.of(Compare.state(call.outcome()), call.after()));
    String java = call.ambient().properties().getOrDefault("java.version", "");
    if (graphs.stream().anyMatch(Lambdas::areIn)) {
      Optional<Observation> enough =
          observe(
              urls,
              new Recorded(programs, java, true, graphs),
              boundary,
              call,
              before,
              policy,
              property);
      if (enough.isPresent()) return enough.get();
      guard.forget();
    }
    return observe(
            urls,
            new Recorded(programs, java, false, graphs),
            boundary,
            call,
            before,
            policy,
            property)
        .orElseThrow();
  }

  /** Empty if the call has to be replayed again with lambdas. */
  private static Optional<Observation> observe(
      URL[] urls,
      Recorded recorded,
      Set<MethodRef> boundary,
      CallRecord call,
      Snapshot before,
      CrossingPolicy policy,
      @Nullable JavaProperty property) {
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
        return refuse("Unknown zone " + ambient.timeZone(), policy);
      TimeZone.setDefault(timeZone);
      Set<MethodRef> methods = new HashSet<>(boundary);
      for (Interaction interaction : call.interactions()) methods.add(interaction.method());
      if (methods.contains(call.method())
          || Catalogue.direct(call.method())
          || JdkCalls.adapts(call.method())) return refuse("Target is itself a crossing", policy);
      try (ApplicationLoader loader =
          new ApplicationLoader(
              urls,
              property == null ? call.method() : property.method(),
              methods,
              property == null ? call.interactions() : List.of(),
              policy,
              recorded::lambdas)) {
        Thread.currentThread().setContextClassLoader(loader);
        Observation seen = run(call, before, loader, policy, property);
        return loader.gaps.needsLambdas() ? Optional.empty() : Optional.of(seen);
      }
    } catch (Throwable failure) {
      return refuse(failure.toString(), policy);
    } finally {
      System.setProperties(properties);
      Locale.setDefault(locale);
      TimeZone.setDefault(zone);
    }
  }

  private static Optional<Observation> refuse(String reason, CrossingPolicy policy) {
    return Optional.of(new Observation.NotComparable(reason, policy));
  }

  private static Observation run(
      CallRecord call,
      Snapshot before,
      ApplicationLoader loader,
      CrossingPolicy policy,
      @Nullable JavaProperty property)
      throws ReflectiveOperationException {
    try {
      return property == null
          ? Invocation.run(call, before, loader, policy)
          : property.invoke(call, loader);
    } catch (Throwable failure) {
      // Whatever went wrong after a gap was read, the gap is the reason.
      if (loader.gaps.touched().isEmpty()) throw failure;
      return new Observation.NotComparable(loader.gaps.reason(), policy, loader.gaps.touched());
    }
  }
}
