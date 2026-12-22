package cz.cuni.mff.d3s.autodebugger.condition;

import cz.cuni.mff.d3s.autodebugger.evidence.Rule;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun.ConditionWorker;
import cz.cuni.mff.d3s.autodebugger.replay.ReflectiveCapture;
import cz.cuni.mff.d3s.autodebugger.replay.Replayer;
import cz.cuni.mff.d3s.autodebugger.trace.Ambient;
import cz.cuni.mff.d3s.autodebugger.trace.CallRecord;
import cz.cuni.mff.d3s.autodebugger.trace.CallSite;
import cz.cuni.mff.d3s.autodebugger.trace.Loss;
import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import cz.cuni.mff.d3s.autodebugger.trace.Outcome;
import cz.cuni.mff.d3s.autodebugger.trace.Snapshot;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.stream.Stream;
import javax.tools.ToolProvider;

/** Two versions of a small program with a list, compiled for the test, and calls of the bad one. */
final class Till implements AutoCloseable {
  private static final String SOURCE =
      """
      package shop;
      import java.util.*;
      public final class Till {
        public enum Payment { CARD, CASH }
        public record Item(int cents, int count) {}
        public static final class Cart {
          public final Payment payment;
          public final List<Item> items;
          public String note;
          public int looked;
          public Object clerk;
          public Cart(Payment payment, List<Item> items, String note) {
            this.payment = payment; this.items = items; this.note = note;
          }
        }
        public static Cart cart(boolean cash, String note, int[] cents) {
          List<Item> items = new ArrayList<>();
          for (int c : cents) items.add(new Item(c, 1));
          return new Cart(cash ? Payment.CASH : Payment.CARD, items, note);
        }
        public static long crowns(long cents) { return (cents + 50) / 100 * 100; }
        public static long total(Cart cart) {
          long sum = 0;
          for (Item i : cart.items) sum += EACH;
          return cart.payment == Payment.CASH ? crowns(sum) : sum;
        }
        public static boolean isRound(Cart cart) { return total(cart) % 100 == 0; }
      }
      """;
  private static final String AMOUNT = "(long) i.cents() * i.count()";

  static final MethodRef TOTAL = new MethodRef("shop.Till", "total", "(Lshop/Till$Cart;)J");

  final List<Path> buggy;
  final List<CallRecord> calls = new ArrayList<>();
  final Replayer condition;
  private final Replayer primary;
  private final Replayer fixed;
  private final URLClassLoader loader;

  Till(Path directory) throws Exception {
    buggy =
        List.of(
            compile(
                directory.resolve("buggy"),
                "cart.payment == Payment.CASH ? crowns(" + AMOUNT + ") : " + AMOUNT));
    Path good = compile(directory.resolve("fixed"), AMOUNT);
    primary = worker(buggy);
    fixed = worker(List.of(good));
    condition = worker(buggy);
    loader = new URLClassLoader(new URL[] {buggy.get(0).toUri().toURL()});
  }

  private static Replayer worker(List<Path> path) {
    return new Replayer(path, Duration.ofSeconds(5));
  }

  private static Path compile(Path directory, String each) throws IOException {
    Files.createDirectories(directory);
    Path file = directory.resolve("Till.java");
    Files.writeString(file, SOURCE.replace("EACH", each));
    int exit =
        ToolProvider.getSystemJavaCompiler()
            .run(null, null, null, "--release", "17", "-d", directory.toString(), file.toString());
    if (exit != 0) throw new IOException("the test program does not compile");
    return directory;
  }

  /** Every third cart is paid in cash. */
  Till record(int count, long seed) throws ReflectiveOperationException {
    Random random = new Random(seed);
    for (int i = 0; i < count; i++) {
      int[] cents = new int[1 + random.nextInt(4)];
      Arrays.setAll(cents, k -> 100 + random.nextInt(900));
      record(i % 3 == 0, "cart " + seed + "." + i, cents);
    }
    return this;
  }

  CallRecord record(boolean cash, String note, int... cents) throws ReflectiveOperationException {
    Class<?> till = loader.loadClass("shop.Till");
    Object cart =
        till.getMethod("cart", boolean.class, String.class, int[].class)
            .invoke(null, cash, note, cents);
    return record(till, cart);
  }

  /** A call with a gap: the clerk is a thread, which no recorder can save. */
  CallRecord recordWithClerk(boolean cash, String note, int... cents)
      throws ReflectiveOperationException {
    Class<?> till = loader.loadClass("shop.Till");
    Object cart =
        till.getMethod("cart", boolean.class, String.class, int[].class)
            .invoke(null, cash, note, cents);
    cart.getClass().getField("clerk").set(cart, new Thread("clerk"));
    return record(till, cart);
  }

  private CallRecord record(Class<?> till, Object cart) throws ReflectiveOperationException {
    Class<?>[] types = {till, cart.getClass()};
    Object[] roots = {null, cart};
    Snapshot before = ReflectiveCapture.snapshot(types, roots);
    Method total = till.getMethod("total", cart.getClass());
    Outcome outcome;
    try {
      outcome = ReflectiveCapture.returned(long.class, total.invoke(null, cart));
    } catch (InvocationTargetException e) {
      outcome = ReflectiveCapture.threw(e.getTargetException());
    }
    CallRecord call =
        new CallRecord(
            calls.size(),
            OptionalLong.empty(),
            TOTAL,
            1,
            "main",
            0,
            1,
            new CallSite("test.Main", "main", "Main.java", 1),
            new Ambient("en-US", "UTC", Map.of()),
            before,
            List.of(),
            outcome,
            ReflectiveCapture.snapshot(types, roots),
            before.isComplete()
                ? List.of()
                : Stream.of("before", "after").map(Till::noClerk).toList());
    calls.add(call);
    return call;
  }

  private static Loss noClerk(String state) {
    return new Loss(Loss.Kind.UNSUPPORTED_OBJECT, state + "/arg[0].clerk", "a thread");
  }

  Program program() {
    return new Program(
        "buggy",
        new Rule.Agrees("fixed"),
        new IsolatedRerun(Map.of("buggy", primary, "fixed", fixed)));
  }

  /** A condition from the body of its method. */
  ConditionWorker condition(String body) throws IOException {
    String source =
        """
        package author;
        import shop.Till;
        import shop.Till.*;
        public class Guess {
          static boolean wrong(Cart cart) { %s }
        }
        """
            .formatted(body);
    return new ConditionWorker(ConditionCompiler.compile(source, buggy, TOTAL), condition);
  }

  static final String CASH = "return cart.payment == Payment.CASH;";
  static final String EXACT =
      """
      if (cart.payment != Payment.CASH) return false;
      long each = 0, sum = 0;
      for (Item i : cart.items) {
        each += Till.crowns((long) i.cents() * i.count());
        sum += (long) i.cents() * i.count();
      }
      return each != Till.crowns(sum);
      """;

  @Override
  public void close() throws IOException {
    primary.close();
    fixed.close();
    condition.close();
    loader.close();
  }
}
