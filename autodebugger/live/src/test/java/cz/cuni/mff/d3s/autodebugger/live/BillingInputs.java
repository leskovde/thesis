package cz.cuni.mff.d3s.autodebugger.live;

import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.util.ArrayList;
import java.util.List;
import org.example.billing.*;

/** Read the story's records and ArrayList layout for reporting, independently of the workers. */
record BillingInputs(Snapshot state) {
  private HeapNode node(Value ref) {
    return state.nodes().get(((Value.Ref) ref).node());
  }

  private static Value field(HeapNode object, String name) {
    return ((HeapNode.Instance) object)
        .fields().stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow().value();
  }

  private static long number(HeapNode object, String name) {
    return ((Value.Primitive) field(object, name)).bits();
  }

  private String text(HeapNode object, String name) {
    return ((HeapNode.Text) node(field(object, name))).value();
  }

  String invoice() {
    return text(node(state.roots().get(1)), "number");
  }

  Order order() {
    HeapNode order = node(state.roots().get(1));
    var payment = (HeapNode.EnumConstant) node(field(order, "payment"));
    HeapNode list = node(field(order, "lines"));
    var data = (HeapNode.Array) node(field(list, "elementData"));
    List<Line> lines = new ArrayList<>();
    for (Value ref : data.elements().subList(0, Math.toIntExact(number(list, "size")))) {
      HeapNode line = node(ref);
      lines.add(
          new Line(
              text(line, "sku"),
              Math.toIntExact(number(line, "quantity")),
              number(line, "unitHellers"),
              Math.toIntExact(number(line, "vatPercent"))));
    }
    return new Order(invoice(), Payment.valueOf(payment.constant()), lines);
  }

  static Totals totals(Outcome outcome) {
    Snapshot result = ((Outcome.Returned) outcome).result();
    HeapNode totals = new BillingInputs(result).node(result.roots().get(0));
    return new Totals(
        number(totals, "netHellers"),
        number(totals, "vatHellers"),
        number(totals, "roundingHellers"),
        number(totals, "payableHellers"));
  }
}
