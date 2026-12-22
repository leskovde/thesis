package cz.cuni.mff.d3s.autodebugger.experiment;

import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.OptionalInt;

/** Java int arithmetic. Undefined inputs and division by zero make the judgement abstain. */
public sealed interface IntExpression {
  OptionalInt evaluate(Snapshot before);

  record Literal(int value) implements IntExpression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      return OptionalInt.of(value);
    }
  }

  record Field(int root, String declaringClass, String name) implements IntExpression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      if (root < 0
          || root >= before.roots().size()
          || !(before.roots().get(root) instanceof Value.Ref ref)
          || !(before.nodes().get(ref.node()) instanceof HeapNode.Instance instance))
        return OptionalInt.empty();
      for (HeapNode.Field field : instance.fields()) {
        if (field.declaringClass().equals(declaringClass)
            && field.name().equals(name)
            && field.value() instanceof Value.Primitive p
            && p.type() == PrimitiveType.INT) return OptionalInt.of((int) p.bits());
      }
      return OptionalInt.empty();
    }
  }

  record Add(IntExpression left, IntExpression right) implements IntExpression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      OptionalInt a = left.evaluate(before);
      OptionalInt b = right.evaluate(before);
      return a.isEmpty() || b.isEmpty()
          ? OptionalInt.empty()
          : OptionalInt.of(a.getAsInt() + b.getAsInt());
    }
  }

  record Divide(IntExpression left, IntExpression right) implements IntExpression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      OptionalInt a = left.evaluate(before);
      OptionalInt b = right.evaluate(before);
      return a.isEmpty() || b.orElse(0) == 0
          ? OptionalInt.empty()
          : OptionalInt.of(a.getAsInt() / b.getAsInt());
    }
  }

  record IfZero(IntExpression condition, IntExpression zero, IntExpression other)
      implements IntExpression {
    @Override
    public OptionalInt evaluate(Snapshot before) {
      OptionalInt c = condition.evaluate(before);
      if (c.isEmpty()) return OptionalInt.empty();
      return (c.getAsInt() == 0 ? zero : other).evaluate(before);
    }
  }
}
