package demo.target;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;

/**
 * An ordinary long-running program. It is started without any agent and writes its own log of every
 * call, which is the truth that a trace is compared with.
 *
 * <p>Standard input: {@code laps N} answers after every worker has completed N more laps, with the
 * last lap that each had begun; {@code stop} ends it.
 */
public final class Main {
  private static final int WORKERS = 3;

  /** Keeps other workers away from the static state between looking at it and using it. */
  private static final Object STATICS = new Object();

  private static final AtomicIntegerArray BEGUN = new AtomicIntegerArray(WORKERS);
  private static final AtomicIntegerArray DONE = new AtomicIntegerArray(WORKERS);
  private static volatile boolean stopping;

  /** Set while the program itself may call the methods of {@link Work.Hostile}. */
  private static final ThreadLocal<Boolean> ALLOWED = ThreadLocal.withInitial(() -> false);

  private static volatile String violation = "none";

  private Main() {}

  static void trap(String method) {
    if (!ALLOWED.get()) {
      violation = method;
    }
  }

  public static void main(String[] args) throws Exception {
    Locale.setDefault(Locale.forLanguageTag("cs-CZ"));
    System.setProperty("shop.mode", "test");
    Path folder = Path.of(args[0]);
    Path data = folder.resolve("data.txt");
    Files.writeString(data, "outside-text");
    Thread[] workers = new Thread[WORKERS];
    for (int i = 0; i < WORKERS; i++) {
      int id = i;
      workers[i] = new Thread(() -> work(id, folder, data), "worker-" + i);
      workers[i].start();
    }
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    awaitLaps(5);
    System.out.println("ready " + ProcessHandle.current().pid());
    for (String line = input.readLine();
        line != null && !line.equals("stop");
        line = input.readLine()) {
      awaitLaps(Integer.parseInt(line.substring("laps ".length())));
      StringBuilder reply = new StringBuilder("laps");
      for (int i = 0; i < WORKERS; i++) {
        reply.append(' ').append(BEGUN.get(i));
      }
      System.out.println(reply);
    }
    stopping = true;
    for (Thread worker : workers) {
      worker.join();
    }
    System.out.println("violation " + violation);
  }

  private static void awaitLaps(int laps) {
    int[] goal = new int[WORKERS];
    for (int i = 0; i < WORKERS; i++) {
      goal[i] = DONE.get(i) + laps;
    }
    for (int i = 0; i < WORKERS; i++) {
      while (DONE.get(i) < goal[i]) {
        LockSupport.parkNanos(200_000);
      }
    }
  }

  private static void work(int id, Path folder, Path data) {
    try (PrintWriter log =
        new PrintWriter(Files.newBufferedWriter(folder.resolve("truth-" + id + ".log")))) {
      for (int seq = 1; !stopping; seq++) {
        BEGUN.set(id, seq);
        lap(id, seq, data, log);
        DONE.set(id, seq);
        LockSupport.parkNanos(100_000);
        if (seq % 20 == 0) {
          awaitRecorder();
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /**
   * Waits until nothing waits to be written. So the recorder is never more than 20 laps of each
   * worker behind, which fit into its queue: it has no excuse for dropping a call, however slow the
   * machine is.
   */
  private static void awaitRecorder() {
    for (Thread thread : Thread.getAllStackTraces().keySet()) {
      if (thread.getName().equals("auto-debugger-writer")) {
        // It waits with a time limit only when its queue is empty.
        while (thread.isAlive() && thread.getState() != Thread.State.TIMED_WAITING) {
          LockSupport.parkNanos(100_000);
        }
      }
    }
  }

  private static void lap(int id, int seq, Path data, PrintWriter log) {
    Account account = new Account(seq, "owner-" + id, 50 + seq % 100);
    log(log, "account", seq, "owner-" + id + " " + (50 + seq % 100), "ok", account.owner());
    try {
      new Account(seq, null, -seq);
    } catch (IllegalArgumentException e) {
      log(log, "account", seq, "null " + -seq, e.getMessage(), "none");
    }
    int[] tags = {seq, id};
    int before = account.balance();
    int amount = seq * 7 % 160;
    String outcome;
    try {
      outcome = "" + account.withdraw(seq, amount, tags);
    } catch (IllegalStateException e) {
      outcome = e.getMessage();
    }
    log(
        log,
        "withdraw",
        seq,
        before + " " + amount + " [" + seq + ", " + id + "]",
        outcome,
        account.balance() + " " + Arrays.toString(tags));
    savings(seq, log);
    double mixed =
        Work.mix(
            seq, seq * 10_000_000_000L, -0.0, Float.NaN, 'č', (byte) -seq, (short) seq, true, null);
    log(log, "mix", seq, "" + seq * 10_000_000_000L + " " + (byte) -seq, "" + mixed, "");
    long factorial = Work.factorial(seq, 5);
    log(log, "factorial", seq, "5 4 3 2 1", "" + factorial, "");
    inspect(seq, log);
    synchronized (STATICS) {
      int calls = Work.calls;
      String first = Work.REGISTRY.get(0);
      int result = Work.statics(seq);
      log(log, "statics", seq, calls + " " + first, "" + result, Work.REGISTRY.get(0));
    }
    try {
      log(log, "outside", seq, "", Work.outside(seq, data), "");
    } catch (Exception e) {
      log(log, "outside", seq, "", e.toString(), "");
    }
  }

  private static void savings(int seq, PrintWriter log) {
    String outcome;
    try {
      Account.Savings savings = new Account.Savings(seq);
      outcome = savings.balance() + " " + savings.bonus();
    } catch (RuntimeException e) {
      outcome = e.getMessage();
    }
    log(log, "savings", seq, "", outcome, "");
    try {
      outcome = "" + new Account.Savings(-seq, 35L + seq % 2 * 5).bonus();
    } catch (RuntimeException e) {
      outcome = e.getMessage();
    }
    log(log, "savings2", seq, "", outcome, "");
  }

  private static void inspect(int seq, PrintWriter log) {
    Work.Holder holder = new Work.Holder();
    holder.left = new int[] {seq};
    holder.right = holder.left;
    holder.boxed = 100_000 + seq;
    holder.colour = seq % 2 == 0 ? Work.Colour.RED : Work.Colour.GREEN;
    holder.type = Work.Colour.class;
    holder.sentinel = Work.EMPTY;
    holder.lookalike = new byte[0];
    holder.map = new HashMap<>();
    for (int i = 0; i < seq % 20; i++) {
      holder.map.put("key" + i * seq, i);
    }
    ALLOWED.set(true);
    holder.hostile = new Work.Hostile(seq);
    holder.set = new HashSet<>();
    holder.set.add(holder.hostile);
    holder.set.add(holder.colour);
    ALLOWED.set(false);
    holder.registry = Work.REGISTRY;
    String map = text(holder);
    ALLOWED.set(true);
    // Allowed only because inspect() itself uses the set; the recorder runs inside it as well, so
    // the hostile object is also passed to a method that does not touch it.
    Object result = Work.inspect(seq, holder, holder.left);
    ALLOWED.set(false);
    untouched(seq, holder.hostile);
    log(log, "inspect", seq, holder.colour + " " + map, "" + ((int[]) result)[0], text(holder));
  }

  static void untouched(int seq, Object hostile) {}

  private static String text(Work.Holder holder) {
    return holder.map.entrySet().stream()
        .map(e -> e.getKey() + "=" + e.getValue())
        .collect(Collectors.joining(","));
  }

  private static void log(
      PrintWriter log, String method, int seq, String before, String outcome, String after) {
    log.println(String.join("|", method, "" + seq, before, outcome, after));
  }
}
