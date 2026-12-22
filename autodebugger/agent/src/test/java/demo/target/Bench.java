package demo.target;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;

/**
 * Times calls with object graphs of three sizes; {@code small N} answers with ns per call. It
 * counts the processor time of its own thread, which other programs on the machine disturb least.
 */
public final class Bench {
  private static final int BATCH = 50;

  private Bench() {}

  static final class Counter {
    final String name = "counter";
    final Integer step = 1000;
    private int value;

    int add(int amount) {
      value += amount;
      return value;
    }
  }

  static final class Order {
    final int id;
    final String customer;
    final Integer amount;
    final long[] parts = {1, 2, 3};

    Order(int id) {
      this.id = id;
      this.customer = "customer " + id;
      this.amount = id * 1_000;
    }
  }

  /** Like a service that holds all its data: much state, of which a call changes little. */
  static final class Shelf {
    final Map<String, Order> orders = new HashMap<>();
    int calls;

    Shelf() {
      for (int i = 0; i < 400; i++) {
        orders.put("order " + i, new Order(i));
      }
    }

    long find(String key) {
      calls++;
      Order order = orders.get(key);
      return order == null ? 0 : order.amount;
    }
  }

  static long sum(List<Order> orders) {
    long sum = 0;
    for (Order order : orders) {
      sum += order.amount;
    }
    return sum;
  }

  public static void main(String[] args) throws Exception {
    BufferedReader input =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    Counter counter = new Counter();
    Shelf shelf = new Shelf();
    List<Order> orders = new ArrayList<>();
    for (int i = 0; i < 50; i++) {
      orders.add(new Order(i));
    }
    ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    long sink = 0;
    System.out.println("ready");
    for (String line = input.readLine(); line != null; line = input.readLine()) {
      String[] words = line.split(" ", -1);
      long[] perCall = new long[Integer.parseInt(words[1])];
      for (int batch = 0; batch < perCall.length; batch++) {
        long start = threads.getCurrentThreadCpuTime();
        for (int i = 0; i < BATCH; i++) {
          sink +=
              switch (words[0]) {
                case "small" -> counter.add(i);
                case "medium" -> sum(orders);
                default -> shelf.find("order " + i);
              };
        }
        perCall[batch] = (threads.getCurrentThreadCpuTime() - start) / BATCH;
        // Lets the writer catch up, so that the time of the call itself is measured.
        LockSupport.parkNanos(words[0].equals("small") ? 2_000_000 : 60_000_000);
      }
      // The first half is warm-up.
      long[] warm = Arrays.copyOfRange(perCall, perCall.length / 2, perCall.length);
      Arrays.sort(warm);
      System.out.println(warm[warm.length / 2] + " " + warm[warm.length * 95 / 100]);
    }
    System.err.println(sink);
  }
}
