package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.contrast.ContrastSearch.*;
import cz.cuni.mff.d3s.autodebugger.contrast.Replay;
import cz.cuni.mff.d3s.autodebugger.experiment.Evidence.Selection;
import cz.cuni.mff.d3s.autodebugger.experiment.Evidence.Step;
import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.zip.CRC32C;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

/** ADCE 1. Framing and checksum only. Reading makes no assertion about the claims. */
public final class EvidenceFile {
  private static final int MAGIC = 0x41444345;
  public static final int VERSION = 1;
  private static final int MAX_ITEMS = 500_000;

  private EvidenceFile() {}

  /** Publish only after a complete write. Does not replace an existing file. */
  public static void write(Path path, Evidence evidence) throws IOException {
    requireCodec();
    Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), ".adce-", ".tmp");
    try {
      CRC32C crc = new CRC32C();
      try (DataOutputStream out =
          new DataOutputStream(
              new CheckedOutputStream(
                  new BufferedOutputStream(Files.newOutputStream(temp)), crc))) {
        out.writeInt(MAGIC);
        out.writeInt(VERSION);
        out.writeInt(TraceFile.VERSION);
        call(out, evidence.source());
        count(out, evidence.recording().size());
        for (CallRecord donor : evidence.recording()) call(out, donor);
        rule(out, evidence.judgement());
        Limits limits = evidence.limits();
        out.writeInt(limits.replays());
        out.writeInt(limits.donors());
        out.writeLong(limits.maxDistance());
        out.writeLong(limits.seed());
        count(out, evidence.trials().size());
        for (Step step : evidence.trials()) step(out, step);
        out.writeInt(evidence.bestIndex());
        text(out, evidence.status().name());
        text(out, evidence.strength().name());
        out.writeInt((int) crc.getValue());
      }
      Files.move(temp, path);
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  public static Evidence read(Path path) throws IOException {
    requireCodec();
    CRC32C crc = new CRC32C();
    try (DataInputStream in =
        new DataInputStream(
            new CheckedInputStream(new BufferedInputStream(Files.newInputStream(path)), crc))) {
      if (in.readInt() != MAGIC || in.readInt() != VERSION || in.readInt() != TraceFile.VERSION)
        throw new IOException("Unsupported evidence header");
      CallRecord source = call(in);
      List<CallRecord> recording = new ArrayList<>();
      for (int i = count(in); i > 0; i--) recording.add(call(in));
      Rule rule = rule(in);
      Limits limits = new Limits(in.readInt(), in.readInt(), in.readLong(), in.readLong());
      List<Step> trials = new ArrayList<>();
      for (int i = count(in); i > 0; i--) trials.add(step(in));
      int best = in.readInt();
      Status status = Status.valueOf(text(in));
      Strength strength = Strength.valueOf(text(in));
      int actual = (int) crc.getValue();
      if (in.readInt() != actual || in.read() != -1)
        throw new IOException("Corrupt or trailing evidence bytes");
      return new Evidence(source, recording, rule, limits, trials, best, status, strength);
    } catch (IllegalArgumentException ex) {
      throw new IOException("Malformed evidence", ex);
    }
  }

  private static void requireCodec() throws IOException {
    if (TraceFile.VERSION != 2) throw new IOException("ADCE 1 requires trace format 2");
  }

  private static void call(DataOutputStream out, CallRecord call) throws IOException {
    blob(out, EventCodec.encode(new TraceEvent.CallRecorded(call)));
  }

  private static CallRecord call(DataInputStream in) throws IOException {
    if (EventCodec.decode(blob(in)) instanceof TraceEvent.CallRecorded event) return event.call();
    throw new IOException("Expected call");
  }

  private static void step(DataOutputStream out, Step step) throws IOException {
    text(out, step.origin().name());
    out.writeBoolean(step.donorId().isPresent());
    if (step.donorId().isPresent()) out.writeLong(step.donorId().getAsLong());
    count(out, step.edits().size());
    for (Selection edit : step.edits()) {
      out.writeInt(edit.index());
      text(out, edit.path());
    }
    blob(out, EventCodec.encodeSnapshot(step.before()));
    text(out, step.observation().policy().name());
    if (step.observation() instanceof Replay.Observed actual) {
      out.writeByte(0);
      blob(out, EventCodec.encodeOutcome(actual.outcome()));
      blob(
          out,
          EventCodec.encodeSnapshot(
              actual.after().orElseThrow(() -> new IOException("Missing replay after-state"))));
    } else {
      out.writeByte(1);
      text(out, ((Replay.NotComparable) step.observation()).reason());
    }
    text(out, step.verdict().name());
  }

  private static Step step(DataInputStream in) throws IOException {
    Origin origin = Origin.valueOf(text(in));
    OptionalLong donor =
        switch (in.readUnsignedByte()) {
          case 0 -> OptionalLong.empty();
          case 1 -> OptionalLong.of(in.readLong());
          default -> throw new IOException("Invalid ID flag");
        };
    List<Selection> edits = new ArrayList<>();
    for (int i = count(in); i > 0; i--) edits.add(new Selection(in.readInt(), text(in)));
    Snapshot before = EventCodec.decodeSnapshot(blob(in));
    Replay.Policy policy = Replay.Policy.valueOf(text(in));
    Replay.Result observation =
        switch (in.readUnsignedByte()) {
          case 0 ->
              new Replay.Observed(
                  EventCodec.decodeOutcome(blob(in)),
                  Optional.of(EventCodec.decodeSnapshot(blob(in))),
                  policy);
          case 1 -> new Replay.NotComparable(text(in), policy);
          default -> throw new IOException("Unknown observation");
        };
    return new Step(origin, donor, edits, before, observation, Verdict.valueOf(text(in)));
  }

  private static void rule(DataOutputStream out, Rule rule) throws IOException {
    if (rule instanceof Rule.Returns) out.writeByte(0);
    else if (rule instanceof Rule.Same same) {
      out.writeByte(1);
      blob(out, EventCodec.encodeOutcome(same.expected()));
    } else {
      out.writeByte(2);
      expression(out, ((Rule.IntResult) rule).expected(), 0);
    }
  }

  private static Rule rule(DataInputStream in) throws IOException {
    return switch (in.readUnsignedByte()) {
      case 0 -> new Rule.Returns();
      case 1 -> new Rule.Same(EventCodec.decodeOutcome(blob(in)));
      case 2 -> new Rule.IntResult(expression(in, 0));
      default -> throw new IOException("Unknown judgement");
    };
  }

  private static void expression(DataOutputStream out, IntExpression expr, int depth)
      throws IOException {
    if (depth >= 64) throw new IOException("Expression nesting limit");
    if (expr instanceof IntExpression.Literal value) {
      out.writeByte(0);
      out.writeInt(value.value());
    } else if (expr instanceof IntExpression.Field field) {
      out.writeByte(1);
      out.writeInt(field.root());
      text(out, field.declaringClass());
      text(out, field.name());
    } else if (expr instanceof IntExpression.Add add) {
      out.writeByte(2);
      expression(out, add.left(), depth + 1);
      expression(out, add.right(), depth + 1);
    } else if (expr instanceof IntExpression.Divide divide) {
      out.writeByte(3);
      expression(out, divide.left(), depth + 1);
      expression(out, divide.right(), depth + 1);
    } else {
      IntExpression.IfZero branch = (IntExpression.IfZero) expr;
      out.writeByte(4);
      expression(out, branch.condition(), depth + 1);
      expression(out, branch.zero(), depth + 1);
      expression(out, branch.other(), depth + 1);
    }
  }

  private static IntExpression expression(DataInputStream in, int depth) throws IOException {
    if (depth >= 64) throw new IOException("Expression nesting limit");
    return switch (in.readUnsignedByte()) {
      case 0 -> new IntExpression.Literal(in.readInt());
      case 1 -> new IntExpression.Field(in.readInt(), text(in), text(in));
      case 2 -> new IntExpression.Add(expression(in, depth + 1), expression(in, depth + 1));
      case 3 -> new IntExpression.Divide(expression(in, depth + 1), expression(in, depth + 1));
      case 4 ->
          new IntExpression.IfZero(
              expression(in, depth + 1), expression(in, depth + 1), expression(in, depth + 1));
      default -> throw new IOException("Unknown expression");
    };
  }

  private static void count(DataOutputStream out, int n) throws IOException {
    if (n > MAX_ITEMS) throw new IOException("Too many entries");
    out.writeInt(n);
  }

  private static int count(DataInputStream in) throws IOException {
    int n = in.readInt();
    if (n < 0 || n > MAX_ITEMS) throw new IOException("Invalid entry count");
    return n;
  }

  private static void text(DataOutputStream out, String value) throws IOException {
    if (value.length() > EventCodec.LIMIT / 2) throw new IOException("String too long");
    out.writeInt(value.length());
    out.writeChars(value);
  }

  private static String text(DataInputStream in) throws IOException {
    int n = in.readInt();
    if (n < 0 || n > EventCodec.LIMIT / 2) throw new IOException("Invalid string length");
    StringBuilder result = new StringBuilder();
    for (int i = 0; i < n; i++) result.append(in.readChar());
    return result.toString();
  }

  private static void blob(DataOutputStream out, byte[] value) throws IOException {
    out.writeInt(value.length);
    out.write(value);
  }

  private static byte[] blob(DataInputStream in) throws IOException {
    int n = in.readInt();
    if (n <= 0 || n > EventCodec.LIMIT) throw new IOException("Invalid payload length");
    byte[] bytes = in.readNBytes(n);
    if (bytes.length != n) throw new EOFException("Incomplete payload");
    return bytes;
  }
}
