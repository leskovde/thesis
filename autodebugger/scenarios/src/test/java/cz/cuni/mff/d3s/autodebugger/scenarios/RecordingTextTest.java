package cz.cuni.mff.d3s.autodebugger.scenarios;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import org.example.billing.Line;
import org.example.billing.Order;
import org.example.billing.Payment;
import org.example.support.Text;
import org.junit.jupiter.api.Test;

/** The two renderers must agree, or ground truth and recordings cannot be compared. */
class RecordingTextTest {
  private final List<HeapNode> nodes = new ArrayList<>();

  private Value node(HeapNode node) {
    nodes.add(node);
    return new Value.Ref(nodes.size() - 1);
  }

  private Value instance(String type, Object... namesAndValues) {
    List<HeapNode.Field> fields = new ArrayList<>();
    for (int i = 0; i < namesAndValues.length; i += 2) {
      fields.add(
          new HeapNode.Field(type, (String) namesAndValues[i], (Value) namesAndValues[i + 1]));
    }
    return node(new HeapNode.Instance(type, fields));
  }

  private static Value number(long value) {
    return new Value.Primitive(PrimitiveType.LONG, value);
  }

  private Value text(String value) {
    return node(new HeapNode.Text(value));
  }

  @Test
  void aRecordedCallReadsLikeItsGroundTruth() {
    Order order =
        new Order("a\"\n", Payment.CASH, new ArrayList<>(List.of(new Line("S", 2, 150, 21))));
    Value line =
        instance(
            "org.example.billing.Line",
            "sku",
            text("S"),
            "quantity",
            number(2),
            "unitHellers",
            number(150),
            "vatPercent",
            number(21));
    Value elements =
        node(new HeapNode.Array("[Ljava.lang.Object;", List.of(line, new Value.Null())));
    Value argument =
        instance(
            "org.example.billing.Order",
            "number",
            text("a\"\n"),
            "payment",
            node(new HeapNode.EnumConstant("org.example.billing.Payment", "CASH")),
            "lines",
            instance("java.util.ArrayList", "elementData", elements, "size", number(1)));
    Value date =
        instance("java.time.LocalDate", "year", number(2026), "month", number(3), "day", number(9));
    Value boxed = instance("java.lang.Integer", "value", number(7));
    Snapshot state = new Snapshot(nodes, Arrays.asList(new Value.Null(), argument, date, boxed));

    nodes.clear();
    Value cause =
        instance(
            "java.lang.NumberFormatException",
            "detailMessage",
            new Value.Null(),
            "cause",
            new Value.Ref(0));
    Value message = text("bad");
    Value thrown =
        instance("java.lang.IllegalStateException", "detailMessage", message, "cause", cause);
    Snapshot throwable = new Snapshot(nodes, List.of(thrown));

    GroundTruthCall rendered =
        RecordingText.of(
            new CallRecord(
                1,
                OptionalLong.empty(),
                new MethodRef("x.Y", "z", "()V"),
                1,
                "main",
                0,
                0,
                new CallSite("x.Y", "main", "Y.java", 1),
                new Ambient("en", "UTC", Map.of()),
                state,
                List.of(),
                new Outcome.Threw("java.lang.IllegalStateException", throwable),
                state,
                List.of()),
            5);

    String expected = Text.of(Arrays.asList(order, LocalDate.of(2026, 3, 9), 7));
    assertEquals(expected, rendered.arguments());
    assertEquals(expected, rendered.argumentsAfter());
    assertEquals(
        Text.thrown(new IllegalStateException("bad", new NumberFormatException())),
        rendered.outcome());
  }
}
