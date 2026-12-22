package cz.cuni.mff.d3s.autodebugger.evidence;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CanonicalForm;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.List;
import java.util.OptionalInt;

/** Which outcomes are looked for. Rules are data, so evidence never brings code to run. */
public sealed interface Rule {
  /** The verdict on a complete execution. It uses the execution's own input. */
  Verdict judge(Snapshot before, Outcome outcome);

  /** Can only be evaluated with independently supplied workers. */
  sealed interface External extends Rule {
    @Override
    default Verdict judge(Snapshot before, Outcome outcome) {
      return Verdict.NOT_COMPARABLE;
    }

    Verdict evaluate(Rerun runtime, CallRecord call, Snapshot before, Trial.Observed actual);
  }

  record Property(MethodRef method, String sha256) implements External {
    public Property {
      if (!sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Expected SHA-256");
    }

    @Override
    public Verdict evaluate(
        Rerun runtime, CallRecord call, Snapshot before, Trial.Observed actual) {
      return runtime.property(this, call, before, actual);
    }
  }

  record Agrees(String reference) implements External {
    @Override
    public Verdict evaluate(
        Rerun runtime, CallRecord call, Snapshot before, Trial.Observed actual) {
      Trial.Result result = runtime.run(reference, call, before, Trial.Policy.STRICT);
      if (!(result instanceof Trial.Observed other)
          || !Behaviour.isComplete(other.outcome())
          || !other.after().isComplete()) return Verdict.NOT_COMPARABLE;
      // Two versions that fail alike on an invented input show that the input is nonsense, at best.
      if (actual.outcome() instanceof Outcome.Threw
          && other.outcome() instanceof Outcome.Threw
          && !CanonicalForm.equivalent(before, call.before())) return Verdict.NOT_COMPARABLE;
      return Behaviour.of(actual.outcome(), actual.after())
              .equals(Behaviour.of(other.outcome(), other.after()))
          ? Verdict.HIT
          : Verdict.MISS;
    }
  }

  /** Any normal return. */
  record Returns() implements Rule {
    @Override
    public Verdict judge(Snapshot before, Outcome outcome) {
      return outcome instanceof Outcome.Returned ? Verdict.HIT : Verdict.MISS;
    }
  }

  /** An equal result, or an exception of the same type. */
  record Same(Outcome expected) implements Rule {
    @Override
    public Verdict judge(Snapshot before, Outcome outcome) {
      if (!Behaviour.isComplete(expected)) return Verdict.NOT_COMPARABLE;
      boolean same =
          (expected instanceof Outcome.Threw a && outcome instanceof Outcome.Threw b)
              ? a.type().equals(b.type())
              : Behaviour.canonical(expected).equals(Behaviour.canonical(outcome));
      return same ? Verdict.HIT : Verdict.MISS;
    }
  }

  /** The {@code int} that an expression over the input gives. */
  record Computes(Expression expected) implements Rule {
    @Override
    public Verdict judge(Snapshot before, Outcome outcome) {
      OptionalInt value = expected.evaluate(before);
      if (value.isEmpty()) return Verdict.NOT_COMPARABLE;
      Value result = new Value.Primitive(PrimitiveType.INT, value.getAsInt());
      return new Same(new Outcome.Returned(new Snapshot(List.of(), List.of(result))))
          .judge(before, outcome);
    }
  }

  /** Java {@code int} arithmetic; no value if an input is missing or a divisor is zero. */
  sealed interface Expression {
    OptionalInt evaluate(Snapshot before);
  }

  record Literal(int value) implements Expression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      return OptionalInt.of(value);
    }
  }

  /** An {@code int} field of the object that an argument refers to; root 0 is the receiver. */
  record Field(int root, String declaringClass, String name) implements Expression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      if (root >= 0
          && root < before.roots().size()
          && before.roots().get(root) instanceof Value.Ref ref
          && before.nodes().get(ref.node()) instanceof HeapNode.Instance object) {
        for (HeapNode.Field field : object.fields()) {
          if (field.name().equals(name)
              && field.declaringClass().equals(declaringClass)
              && field.value() instanceof Value.Primitive number
              && number.type() == PrimitiveType.INT) return OptionalInt.of((int) number.bits());
        }
      }
      return OptionalInt.empty();
    }
  }

  record Sum(Expression left, Expression right) implements Expression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      OptionalInt a = left.evaluate(before);
      OptionalInt b = right.evaluate(before);
      return a.isPresent() && b.isPresent()
          ? OptionalInt.of(a.getAsInt() + b.getAsInt())
          : OptionalInt.empty();
    }
  }

  record Quotient(Expression left, Expression right) implements Expression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      OptionalInt a = left.evaluate(before);
      OptionalInt b = right.evaluate(before);
      return a.isPresent() && b.isPresent() && b.getAsInt() != 0
          ? OptionalInt.of(a.getAsInt() / b.getAsInt())
          : OptionalInt.empty();
    }
  }

  record IfZero(Expression condition, Expression zero, Expression other) implements Expression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      OptionalInt value = condition.evaluate(before);
      if (value.isEmpty()) return value;
      return (value.getAsInt() == 0 ? zero : other).evaluate(before);
    }
  }
}
