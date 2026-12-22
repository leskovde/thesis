package cz.cuni.mff.d3s.autodebugger.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.HeapNode;
import cz.cuni.mff.d3s.autodebugger.trace.Interaction;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Renders call records in the format of the log that {@code demo.target.Main} keeps. */
final class Truth {
  static final String ACCOUNT = "demo.target.Account";
  static final String SAVINGS = "demo.target.Account$Savings";
  static final String WORK = "demo.target.Work";

  private Truth() {}

  /** The log line for a call that the program made itself, or null for nested calls. */
  static @Nullable String line(CallRecord call) {
    if (call.parent().isPresent()) {
      return null;
    }
    int seq = (int) View.root(call.before(), 1).bits();
    String method = call.method().className() + "#" + call.method().name();
    return switch (method) {
      case ACCOUNT + "#<init>" -> {
        String before = arg(call, 1) + " " + (int) View.root(call.before(), 3).bits();
        boolean isBuilt = call.outcome() instanceof Outcome.Returned;
        String after = isBuilt ? View.root(call.after(), 0).field("owner").text() : "none";
        yield join("account", seq, before, isBuilt ? "ok" : outcome(call), after);
      }
      case ACCOUNT + "#withdraw" ->
          join(
              "withdraw",
              seq,
              View.root(call.before(), 0).field("balance").text()
                  + " "
                  + arg(call, 1)
                  + " "
                  + arg(call, 2),
              outcome(call),
              View.root(call.after(), 0).field("balance").text()
                  + " "
                  + ints(View.root(call.after(), 3)));
      case SAVINGS + "#<init>" -> savings(call, seq);
      case WORK + "#mix" -> {
        Snapshot in = call.before();
        assertEquals(Double.doubleToRawLongBits(-0.0), View.root(in, 3).bits());
        assertTrue(Float.isNaN(Float.intBitsToFloat((int) View.root(in, 4).bits())));
        assertEquals('č', (char) View.root(in, 5).bits());
        assertEquals((short) seq, View.root(in, 7).bits());
        assertEquals(1, View.root(in, 8).bits());
        assertTrue(View.root(in, 9).isNull());
        long result = result(call).bits();
        yield join(
            "mix",
            seq,
            arg(call, 1) + " " + arg(call, 5),
            "" + Double.longBitsToDouble(result),
            "");
      }
      case WORK + "#factorial" -> join("factorial", seq, "5 4 3 2 1", outcome(call), "");
      case WORK + "#inspect" -> inspect(call, seq);
      case WORK + "#statics" -> {
        Snapshot in = call.before();
        assertEquals(100, View.ofStatic(in, WORK + "$Config", "rate").bits());
        yield join(
            "statics",
            seq,
            View.ofStatic(in, WORK, "calls").text() + " " + first(in),
            outcome(call),
            first(call.after()));
      }
      case WORK + "#outside" -> outside(call, seq);
      // The program does not use the object, so only the recorder could call its methods.
      case "demo.target.Main#untouched" -> null;
      default -> throw new AssertionError("unexpected call of " + method);
    };
  }

  private static String savings(CallRecord call, int seq) {
    boolean isShort = call.method().descriptor().equals("(I)V");
    String outcome = outcome(call);
    if (call.outcome() instanceof Outcome.Returned) {
      View built = View.root(call.after(), 0);
      outcome = built.field(SAVINGS, "balance").text();
      if (isShort) {
        outcome = built.field(ACCOUNT, "balance").text() + " " + outcome;
      }
    } else {
      // The object exists only if super() had returned before the exception.
      boolean isBuilt = outcome.startsWith("after super");
      assertEquals(!isBuilt, View.root(call.after(), 0).isNull());
    }
    return join(isShort ? "savings" : "savings2", Math.abs(seq), "", outcome, "");
  }

  private static String inspect(CallRecord call, int seq) {
    Snapshot in = call.before();
    View holder = View.root(in, 2);
    assertEquals(holder.value(), holder.field("self").value(), "a cycle");
    assertEquals(holder.field("left").value(), holder.field("right").value(), "an alias");
    assertEquals(holder.field("left").value(), View.root(in, 3).value(), "aliased arguments");
    assertEquals("java.lang.Integer", holder.field("boxed").node().type());
    assertEquals(100_000 + seq, holder.field("boxed").field("value").bits());
    assertEquals(new HeapNode.ClassLiteral(WORK + "$Colour"), holder.field("type").node());
    assertEquals(new HeapNode.StaticConstant("[B", WORK, "EMPTY"), holder.field("sentinel").node());
    assertEquals(new HeapNode.Array("[B", List.of()), holder.field("lookalike").node());
    assertTrue(holder.field("nothing").isNull());
    HeapNode.Hashed set = assertInstanceOf(HeapNode.Hashed.class, holder.field("set").node());
    assertEquals(2, set.entries().size());
    // Mutable, so contents are saved, and the static field keeps the identity.
    assertEquals(View.ofStatic(in, WORK, "REGISTRY").value(), holder.field("registry").value());
    View after = View.root(call.after(), 2);
    assertEquals(1, ((HeapNode.Hashed) after.field("set").node()).entries().size());
    assertTrue(after.field("sentinel").isNull());
    return join(
        "inspect",
        seq,
        holder.field("colour").text() + " " + holder.field("map").text(),
        result(call).at(0).text(),
        after.field("map").text());
  }

  /** Rebuilds what the method returned from nothing but its recorded crossings. */
  private static String outside(CallRecord call, int seq) {
    List<Interaction> made = call.interactions();
    assertEquals(
        List.of(
            "currentTimeMillis",
            "nanoTime",
            "currentInstant",
            "currentTimeMillis",
            "nextInt",
            "random",
            "randomUUID",
            "readString",
            "exists"),
        made.stream().map(each -> each.method().name()).toList(),
        () -> "losses " + call.losses());
    StringBuilder answer = new StringBuilder();
    for (Interaction each : made) {
      View result = View.root(((Outcome.Returned) each.outcome()).result(), 0);
      String text =
          switch (each.method().name()) {
            case "currentInstant" -> result.field("seconds").text();
            case "randomUUID" -> result.field("leastSigBits").text();
            case "exists" -> result.bits() == 1 ? "true" : "false";
            default -> result.text();
          };
      answer.append(answer.length() == 0 ? "" : " ").append(text);
    }
    assertEquals(outcome(call), answer.toString(), "the crossings explain the result");
    return join("outside", seq, "", outcome(call), "");
  }

  static View result(CallRecord call) {
    return View.root(((Outcome.Returned) call.outcome()).result(), 0);
  }

  static String outcome(CallRecord call) {
    if (call.outcome() instanceof Outcome.Threw threw) {
      return View.root(threw.throwable(), 0).field("detailMessage").text();
    }
    return call.method().isConstructor() ? "ok" : result(call).text();
  }

  private static String first(Snapshot snapshot) {
    return View.ofStatic(snapshot, WORK, "REGISTRY").field("elementData").at(0).text();
  }

  private static String arg(CallRecord call, int index) {
    return View.root(call.before(), index + 1).text();
  }

  private static String ints(View array) {
    return array.text();
  }

  private static String join(String method, int seq, String before, String outcome, String after) {
    return String.join("|", method, "" + seq, before, outcome, after);
  }
}
