package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.evidence.Change;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.Edit;
import cz.cuni.mff.d3s.autodebugger.evidence.Evidence;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.store.EventCodec;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.zip.CRC32C;
import java.util.zip.CheckedOutputStream;

/** Writes ADCE version 5. The checker has its own reader and does not depend on this class. */
public final class EvidenceWriter {
  private interface Item<T> {
    void write(T item) throws IOException;
  }

  private final DataOutputStream out;

  private EvidenceWriter(DataOutputStream out) {
    this.out = out;
  }

  /** Publishes only a complete file, and never replaces one. */
  public static void write(Path path, Evidence evidence) throws IOException {
    Path temp = Files.createTempFile(path.toAbsolutePath().getParent(), ".adce-", ".tmp");
    try {
      CRC32C crc = new CRC32C();
      try (DataOutputStream out =
          new DataOutputStream(
              new CheckedOutputStream(
                  new BufferedOutputStream(Files.newOutputStream(temp)), crc))) {
        out.writeInt(EvidenceReader.MAGIC);
        out.writeInt(EvidenceReader.VERSION);
        out.writeInt(TraceFile.VERSION);
        new EvidenceWriter(out).evidence(evidence);
        out.writeInt((int) crc.getValue());
      }
      Files.move(temp, path);
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  private void evidence(Evidence evidence) throws IOException {
    list(evidence.versions(), this::text);
    order(evidence.order());
    list(evidence.calls(), this::call);
    rule(evidence.rule());
    list(evidence.trials(), this::trial);
    list(evidence.claims(), this::claim);
    text(evidence.notes());
  }

  private void order(Optional<TraceEvent.ImmutableOrder> order) throws IOException {
    out.writeByte(order.isPresent() ? 1 : 0);
    if (order.isPresent()) {
      out.writeLong(order.get().salt());
      out.writeBoolean(order.get().isReversed());
    }
  }

  private void call(CallRecord call) throws IOException {
    blob(EventCodec.encode(new TraceEvent.CallRecorded(call)));
  }

  private void trial(Trial trial) throws IOException {
    out.writeInt(trial.version());
    out.writeLong(trial.call());
    blob(EventCodec.encodeSnapshot(trial.state()));
    text(trial.policy().name());
    if (trial.result() instanceof Trial.Observed seen) {
      out.writeByte(0);
      blob(EventCodec.encodeOutcome(seen.outcome()));
      blob(EventCodec.encodeSnapshot(seen.after()));
    } else {
      out.writeByte(1);
      text(((Trial.NotComparable) trial.result()).reason());
    }
    text(trial.stated().name());
    text(trial.note());
  }

  private void claim(Claim claim) throws IOException {
    if (claim instanceof Claim.Reproduces c) {
      out.writeByte(0);
      out.writeInt(c.version());
      out.writeLong(c.call());
    } else if (claim instanceof Claim.Flips c) {
      out.writeByte(1);
      out.writeInt(c.version());
      change(c.change());
    } else if (claim instanceof Claim.FlipsMinimally c) {
      out.writeByte(2);
      out.writeInt(c.version());
      change(c.change());
    } else if (claim instanceof Claim.Reverses c) {
      out.writeByte(3);
      out.writeInt(c.version());
      change(c.change());
      out.writeLong(c.other());
    } else if (claim instanceof Claim.ChangesExactly c) {
      out.writeByte(4);
      out.writeInt(c.from());
      out.writeInt(c.to());
      list(c.calls(), out::writeLong);
      list(c.changed(), out::writeLong);
    } else if (claim instanceof Claim.WithGaps c) {
      out.writeByte(5);
      out.writeInt(c.gaps());
      claim(c.claim());
    } else if (claim instanceof Claim.Refutes c) {
      out.writeByte(6);
      out.writeInt(c.version());
      change(c.change());
      text(c.condition().source());
      text(c.condition().method().className());
      text(c.condition().method().name());
      text(c.condition().method().descriptor());
      text(c.condition().sha256());
      out.writeBoolean(c.holds());
    } else if (claim instanceof Claim.LeavingOut c) {
      out.writeByte(8);
      list(
          c.fields(),
          field -> {
            text(field.declaringClass());
            text(field.name());
          });
      claim(c.claim());
    } else if (claim instanceof Claim.ChangesRebased c) {
      out.writeByte(7);
      out.writeInt(c.from());
      out.writeInt(c.to());
      list(c.calls(), out::writeLong);
      list(c.changed(), out::writeLong);
    }
  }

  private void change(Change change) throws IOException {
    out.writeLong(change.call());
    blob(EventCodec.encodeSnapshot(change.joint()));
    list(change.edits(), this::edit);
  }

  private void edit(Edit edit) throws IOException {
    if (edit instanceof Edit.Splice splice) {
      out.writeByte(0);
      list(splice.owner(), out::writeInt);
      out.writeInt(splice.at());
      list(splice.old(), this::value);
      list(splice.now(), this::value);
    } else if (edit instanceof Edit.Text change) {
      out.writeByte(1);
      list(change.owner(), out::writeInt);
      text(change.old());
      text(change.now());
    }
  }

  private void value(Value value) throws IOException {
    if (value instanceof Value.Null) {
      out.writeByte(0);
    } else if (value instanceof Value.Primitive number) {
      out.writeByte(1);
      text(number.type().name());
      out.writeLong(number.bits());
    } else if (value instanceof Value.Ref ref) {
      out.writeByte(2);
      out.writeInt(ref.node());
    }
  }

  private void rule(Rule rule) throws IOException {
    if (rule instanceof Rule.Returns) {
      out.writeByte(0);
    } else if (rule instanceof Rule.Same same) {
      out.writeByte(1);
      blob(EventCodec.encodeOutcome(same.expected()));
    } else if (rule instanceof Rule.Computes computes) {
      out.writeByte(2);
      expression(computes.expected(), 1);
    } else if (rule instanceof Rule.Agrees agrees) {
      out.writeByte(3);
      text(agrees.reference());
    } else if (rule instanceof Rule.Property property) {
      out.writeByte(4);
      text(property.method().className());
      text(property.method().name());
      text(property.method().descriptor());
      text(property.sha256());
    }
  }

  private void expression(Rule.Expression expression, int depth) throws IOException {
    if (depth > EvidenceReader.MAX_DEPTH)
      throw new IOException("an expression is nested too deeply");
    if (expression instanceof Rule.Literal literal) {
      out.writeByte(0);
      out.writeInt(literal.value());
    } else if (expression instanceof Rule.Field field) {
      out.writeByte(1);
      out.writeInt(field.root());
      text(field.declaringClass());
      text(field.name());
    } else if (expression instanceof Rule.Sum sum) {
      out.writeByte(2);
      expression(sum.left(), depth + 1);
      expression(sum.right(), depth + 1);
    } else if (expression instanceof Rule.Quotient quotient) {
      out.writeByte(3);
      expression(quotient.left(), depth + 1);
      expression(quotient.right(), depth + 1);
    } else if (expression instanceof Rule.IfZero branch) {
      out.writeByte(4);
      expression(branch.condition(), depth + 1);
      expression(branch.zero(), depth + 1);
      expression(branch.other(), depth + 1);
    }
  }

  private <T> void list(List<T> items, Item<? super T> write) throws IOException {
    if (items.size() > EvidenceReader.MAX_ITEMS) throw new IOException("too many entries");
    out.writeInt(items.size());
    for (T item : items) write.write(item);
  }

  private void text(String text) throws IOException {
    if (text.length() > EventCodec.LIMIT / 2) throw new IOException("a text is too long");
    out.writeInt(text.length());
    out.writeChars(text);
  }

  private void blob(byte[] bytes) throws IOException {
    out.writeInt(bytes.length);
    out.write(bytes);
  }
}
