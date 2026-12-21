package cz.cuni.mff.d3s.autodebugger.replay;

import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.FutureTask;

public final class Worker {
  private Worker() {}

  public static void main(String[] args) throws Exception {
    URL[] urls = new URL[args.length];
    for (int i = 0; i < args.length; i++) urls[i] = Path.of(args[i]).toUri().toURL();
    DataInputStream in = new DataInputStream(new BufferedInputStream(System.in));
    DataOutputStream out = new DataOutputStream(System.out);
    System.setIn(InputStream.nullInputStream());
    System.setOut(new PrintStream(OutputStream.nullOutputStream()));
    EffectGuard guard = EffectGuard.install();
    Set<MethodRef> boundary = new HashSet<>();
    for (int i = in.readInt(); i > 0; i--)
      boundary.add(new MethodRef(in.readUTF(), in.readUTF(), in.readUTF()));
    while (true) {
      int length;
      try {
        length = in.readInt();
      } catch (EOFException end) {
        return;
      }
      CallRecord call = ((TraceEvent.CallRecorded) EventCodec.decode(in.readNBytes(length))).call();
      FutureTask<Verdict> task = new FutureTask<>(() -> replay(urls, boundary, call));
      new Thread(null, task, "replay", 0, false).start();
      Verdict verdict = guard.check(task.get());
      if (verdict instanceof Verdict.Reproduced) out.writeByte(0);
      else if (verdict instanceof Verdict.Diverged d) {
        out.writeByte(1);
        out.writeUTF(limit(d.path()));
      } else {
        out.writeByte(2);
        out.writeUTF(limit(((Verdict.NotComparable) verdict).reason()));
      }
      out.flush();
    }
  }

  private static String limit(String s) {
    return s.length() > 16000 ? s.substring(0, 16000) : s;
  }

  private static Verdict replay(URL[] urls, Set<MethodRef> boundary, CallRecord call) {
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
        return new Verdict.NotComparable("Unknown zone " + ambient.timeZone());
      TimeZone.setDefault(timeZone);
      Set<MethodRef> methods = new HashSet<>(boundary);
      for (Interaction interaction : call.interactions()) methods.add(interaction.method());
      if (methods.contains(call.method()))
        return new Verdict.NotComparable("Target is itself a crossing");
      try (ApplicationLoader loader = new ApplicationLoader(urls, methods, call.interactions())) {
        Thread.currentThread().setContextClassLoader(loader);
        return Invocation.run(call, loader);
      }
    } catch (Throwable failure) {
      return new Verdict.NotComparable(failure.toString());
    } finally {
      System.setProperties(properties);
      Locale.setDefault(locale);
      TimeZone.setDefault(zone);
    }
  }
}
