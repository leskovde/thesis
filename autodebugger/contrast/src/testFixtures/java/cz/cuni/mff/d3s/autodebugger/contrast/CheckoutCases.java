package cz.cuni.mff.d3s.autodebugger.contrast;

import static cz.cuni.mff.d3s.autodebugger.contrast.Calls.*;
import static cz.cuni.mff.d3s.autodebugger.contrast.CheckoutProgram.*;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Interaction;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.PrimitiveType;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import cz.cuni.mff.d3s.autodebugger.trace.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

public final class CheckoutCases {
  private CheckoutCases() {}

  public record Case(String name, Checkout checkout, int expected, Set<String> paths) {}

  public static final Judgement TAX_REFERENCE =
      Judgement.agreesWith(
          before -> {
            Order order = Input.restore(before).order;
            return result(order.customer() == 0 ? 0 : (order.cents() + 5) / 10);
          });
  public static final Case TAX = new Case("tax", CheckoutProgram::tax, 10, Set.of("arg[0].cents"));
  public static final Case EMPTY =
      new Case("first", CheckoutProgram::first, 0, Set.of("arg[1][0]"));
  public static final List<Case> CASES =
      List.of(
          new Case("shipping", CheckoutProgram::shipping, 500, Set.of("arg[0].sku")),
          TAX,
          EMPTY,
          new Case("copy", CheckoutProgram::copy, 8, Set.of("arg[2]")),
          new Case("discount", CheckoutProgram::discount, 10, Set.of("arg[0].policy.eligible")),
          new Case(
              "handling", CheckoutProgram::handling, 0, Set.of("arg[0].zone", "arg[0].packSize")),
          new Case("promotion", CheckoutProgram::promotion, 10, Set.of()));

  public static final Snapshot STATIC = new Snapshot(List.of(), List.of(new Value.Null()));
  public static final MethodRef TIME = new MethodRef(CheckoutProgram.class.getName(), "now", "()I");

  public static final class Input {
    final Order order;
    private final int[] picked;
    private final int[] reserved;

    Input(Order order, int[] picked, int[] reserved) {
      this.order = order;
      this.picked = picked;
      this.reserved = reserved;
    }

    Snapshot snapshot() {
      List<HeapNode> nodes = new ArrayList<>();
      String type = Order.class.getName();
      nodes.add(
          new HeapNode.Instance(
              type,
              List.of(
                  new HeapNode.Field(type, "cents", number(order.cents())),
                  new HeapNode.Field(type, "customer", number(order.customer())),
                  new HeapNode.Field(type, "id", number(order.id())),
                  new HeapNode.Field(type, "packSize", number(order.packSize())),
                  new HeapNode.Field(type, "policy", new Value.Ref(1)),
                  new HeapNode.Field(type, "sku", number(order.sku())),
                  new HeapNode.Field(type, "warehouse", number(order.warehouse())),
                  new HeapNode.Field(type, "zone", number(order.zone())))));
      String policy = Policy.class.getName();
      nodes.add(
          new HeapNode.Instance(
              policy,
              List.of(
                  new HeapNode.Field(
                      policy,
                      "eligible",
                      new Value.Primitive(
                          PrimitiveType.BOOLEAN, order.policy().eligible() ? 1 : 0)))));
      nodes.add(array(picked));
      if (picked != reserved) nodes.add(array(reserved));
      return new Snapshot(
          nodes,
          List.of(
              new Value.Null(),
              new Value.Ref(0),
              new Value.Ref(2),
              new Value.Ref(picked == reserved ? 2 : 3)));
    }

    private static HeapNode.Array array(int[] values) {
      List<Value> elements = new ArrayList<>();
      for (int value : values) elements.add(number(value));
      return new HeapNode.Array("[I", elements);
    }

    static Input restore(Snapshot s) {
      List<Value> f = Snapshot.references(node(s, s.roots().get(1)));
      Policy p = new Policy(integer(Snapshot.references(node(s, f.get(4))).get(0)) != 0);
      Order order =
          new Order(
              integer(f.get(2)),
              integer(f.get(1)),
              integer(f.get(6)),
              integer(f.get(5)),
              integer(f.get(0)),
              integer(f.get(7)),
              integer(f.get(3)),
              p);
      Value x = s.roots().get(2);
      Value y = s.roots().get(3);
      int[] picked = decode(node(s, x));
      return new Input(order, picked, x.equals(y) ? picked : decode(node(s, y)));
    }

    private static HeapNode node(Snapshot s, Value value) {
      return s.nodes().get(((Value.Ref) value).node());
    }

    private static int[] decode(HeapNode node) {
      return Snapshot.references(node).stream().mapToInt(CheckoutCases::integer).toArray();
    }
  }

  private static int integer(Value value) {
    return (int) ((Value.Primitive) value).bits();
  }

  static Outcome execute(Case scenario, Input input, List<Interaction> tape) {
    return execute(scenario, input, tape, CheckoutCases::typeOnly);
  }

  private static Outcome typeOnly(Throwable error) {
    String type = error.getClass().getName();
    return new Outcome.Threw(
        type,
        new Snapshot(List.of(new HeapNode.Instance(type, List.of())), List.of(new Value.Ref(0))));
  }

  private static Outcome execute(
      Case scenario, Input input, List<Interaction> tape, Function<Throwable, Outcome> capture) {
    try {
      if (!tape.isEmpty()) {
        Outcome.Returned time = (Outcome.Returned) tape.get(0).outcome();
        CLOCK.set(integer(time.result().roots().get(0)));
      }
      return result(scenario.checkout().run(input.order, input.picked, input.reserved));
    } catch (ArithmeticException | ArrayIndexOutOfBoundsException error) {
      return capture.apply(error);
    } finally {
      CLOCK.remove();
    }
  }

  public static CallRecord record(Case scenario, int id, Random random) {
    return record(scenario, id, random, CheckoutCases::typeOnly);
  }

  public static CallRecord record(
      Case scenario, int id, Random random, Function<Throwable, Outcome> capture) {
    boolean fail = id == 0;
    String name = scenario.name();
    Order order =
        new Order(
            id,
            random.nextInt(1, 5000),
            random.nextInt(1, 50),
            fail ? 7 : random.nextInt(8, 100),
            fail ? 99 : random.nextInt(100, 105),
            fail && name.equals("handling") ? -1 : random.nextInt(1, 3),
            fail ? 0 : random.nextInt(2, 20),
            new Policy(!fail));
    int[] picked =
        fail && name.equals("first") ? new int[0] : new int[] {name.equals("copy") ? 8 : 0};
    int[] reserved = fail && name.equals("copy") ? picked : picked.clone();
    Input input = new Input(order, picked, reserved);
    Snapshot before = input.snapshot();
    List<Interaction> tape =
        name.equals("promotion")
            ? List.of(
                new Interaction(
                    TIME, STATIC, result(fail ? 100 : random.nextInt(90)), STATIC, List.of()))
            : List.of();
    Outcome outcome = execute(scenario, input, tape, capture);
    MethodRef method =
        new MethodRef(
            CheckoutProgram.class.getName(), name, "(" + Order.class.descriptorString() + "[I[I)I");
    return call(id, method, before, outcome, tape, input.snapshot());
  }

  public static Replay adapter(Case scenario) {
    return changed -> {
      List<Interaction> tape = changed.interactions();
      if (scenario.name().equals("promotion")) {
        if (tape.size() != 1
            || !tape.get(0).method().equals(TIME)
            || !tape.get(0).arguments().equals(STATIC))
          return new Replay.NotComparable("clock crossing changed");
      } else if (!tape.isEmpty()) return new Replay.NotComparable("unused tape");
      return new Replay.Observed(execute(scenario, Input.restore(changed.before()), tape));
    };
  }
}
