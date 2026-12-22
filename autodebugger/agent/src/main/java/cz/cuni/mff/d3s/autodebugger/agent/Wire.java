package cz.cuni.mff.d3s.autodebugger.agent;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Encoding of the requests and answers exchanged between the client and the target JVM. */
public final class Wire {
  public static final String START = "start";
  public static final String INSTALL = "install";
  public static final String REMOVE = "remove";
  public static final String STATICS = "statics";
  public static final String DETACH = "detach";

  /** Answers are one of these, followed by a payload or an error message. */
  public static final String OK = "ok";

  public static final String ERROR = "error";

  private Wire() {}

  public static void writeConfig(DataOutputStream out, RecorderConfig config) throws IOException {
    out.writeUTF(config.trace().toString());
    writePatterns(out, config.probes());
    out.writeInt(config.budgets().nodesPerSnapshot());
    out.writeInt(config.budgets().callsPerSecond());
    out.writeInt(config.budgets().queueSize());
    writeStatics(out, config.statics());
  }

  public static RecorderConfig readConfig(DataInputStream in) throws IOException {
    return new RecorderConfig(
        Path.of(in.readUTF()),
        readPatterns(in),
        new Budgets(in.readInt(), in.readInt(), in.readInt()),
        readStatics(in));
  }

  public static void writeStatics(DataOutputStream out, List<ExtraStatic> statics)
      throws IOException {
    out.writeInt(statics.size());
    for (ExtraStatic each : statics) {
      out.writeUTF(each.toString());
    }
  }

  public static List<ExtraStatic> readStatics(DataInputStream in) throws IOException {
    List<ExtraStatic> statics = new ArrayList<>();
    for (int i = in.readInt(); i > 0; i--) {
      statics.add(ExtraStatic.parse(in.readUTF()));
    }
    return statics;
  }

  public static void writePatterns(DataOutputStream out, List<MethodPattern> patterns)
      throws IOException {
    out.writeInt(patterns.size());
    for (MethodPattern pattern : patterns) {
      out.writeUTF(pattern.toString());
    }
  }

  public static List<MethodPattern> readPatterns(DataInputStream in) throws IOException {
    List<MethodPattern> patterns = new ArrayList<>();
    for (int i = in.readInt(); i > 0; i--) {
      patterns.add(MethodPattern.parse(in.readUTF()));
    }
    return patterns;
  }

  public static void writeReport(DataOutputStream out, ProbeReport report) throws IOException {
    writeMethods(out, report.installed());
    out.writeInt(report.failed().size());
    for (ProbeReport.Failure failure : report.failed()) {
      writeMethod(out, failure.method());
      out.writeUTF(shortened(failure.reason()));
    }
    writePatterns(out, report.waiting());
  }

  public static ProbeReport readReport(DataInputStream in) throws IOException {
    List<MethodRef> installed = readMethods(in);
    List<ProbeReport.Failure> failed = new ArrayList<>();
    for (int i = in.readInt(); i > 0; i--) {
      failed.add(new ProbeReport.Failure(readMethod(in), in.readUTF()));
    }
    return new ProbeReport(installed, failed, readPatterns(in));
  }

  public static void writeMethods(DataOutputStream out, List<MethodRef> methods)
      throws IOException {
    out.writeInt(methods.size());
    for (MethodRef method : methods) {
      writeMethod(out, method);
    }
  }

  public static List<MethodRef> readMethods(DataInputStream in) throws IOException {
    List<MethodRef> methods = new ArrayList<>();
    for (int i = in.readInt(); i > 0; i--) {
      methods.add(readMethod(in));
    }
    return methods;
  }

  public static void writeSummary(DataOutputStream out, SessionSummary summary) throws IOException {
    out.writeLong(summary.recordedCalls());
    out.writeLong(summary.droppedCalls());
    out.writeInt(summary.restoredClasses());
    out.writeInt(summary.notRestored().size());
    for (String problem : summary.notRestored()) {
      out.writeUTF(shortened(problem));
    }
  }

  public static SessionSummary readSummary(DataInputStream in) throws IOException {
    long recorded = in.readLong();
    long dropped = in.readLong();
    int restored = in.readInt();
    List<String> problems = new ArrayList<>();
    for (int i = in.readInt(); i > 0; i--) {
      problems.add(in.readUTF());
    }
    return new SessionSummary(recorded, dropped, restored, problems);
  }

  /** {@code writeUTF} refuses long strings, and an error report must never fail itself. */
  public static String shortened(String text) {
    return text.length() <= 4_000 ? text : text.substring(0, 4_000) + "...";
  }

  private static void writeMethod(DataOutputStream out, MethodRef method) throws IOException {
    out.writeUTF(method.className());
    out.writeUTF(method.name());
    out.writeUTF(method.descriptor());
  }

  private static MethodRef readMethod(DataInputStream in) throws IOException {
    return new MethodRef(in.readUTF(), in.readUTF(), in.readUTF());
  }
}
