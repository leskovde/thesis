package org.example.support;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import org.example.billing.sim.BillingWorkload;
import org.example.library.sim.LibraryWorkload;
import org.example.shop.sim.ShopWorkload;
import org.example.warehouse.sim.WarehouseWorkload;

/**
 * Starts one application with its workload and obeys commands on standard input: {@code run N},
 * {@code start}, {@code pause}, {@code stop}. Replies go to standard output, logs to standard
 * error. The process ends when its input closes, so it cannot outlive whoever started it.
 */
public final class Launcher {
  private static final Duration GRACE = Duration.ofSeconds(5);

  private Launcher() {}

  public static void main(String[] args) throws Exception {
    String scenario = args[0];
    long seed = Long.parseLong(args[1]);
    Path directory = Path.of(args[2]);
    PrintStream replies = System.out;
    System.setOut(System.err);
    BlockingQueue<String> commands = commands();
    try (Journal journal = new Journal(directory);
        Workload workload = create(scenario, seed, directory, journal)) {
      replies.println("ready");
      serve(workload, journal, commands, replies);
    }
    replies.println("stopped");
    System.exit(0);
  }

  private static Workload create(String scenario, long seed, Path directory, Journal journal)
      throws Exception {
    return switch (scenario) {
      case "shop" -> new ShopWorkload(seed, journal);
      case "warehouse" -> new WarehouseWorkload(seed, journal);
      case "library" -> new LibraryWorkload(seed, journal);
      case "billing" -> new BillingWorkload(seed, journal, directory);
      default -> throw new IllegalArgumentException("unknown scenario " + scenario);
    };
  }

  private static void serve(
      Workload workload, Journal journal, BlockingQueue<String> commands, PrintStream replies)
      throws Exception {
    long operations = 0;
    boolean running = false;
    while (true) {
      String command = running ? commands.poll() : commands.take();
      if (command == null) {
        operations += workload.nextBatch();
      } else if (command.startsWith("run ")) {
        long goal = operations + Long.parseLong(command.substring(4));
        while (operations < goal) {
          operations += workload.nextBatch();
        }
        journal.flush();
        replies.println("done " + operations);
      } else if (command.equals("start")) {
        running = true;
        operations += workload.nextBatch();
        replies.println("started");
      } else if (command.equals("pause")) {
        running = false;
        journal.flush();
        replies.println("done " + operations);
      } else if (command.equals("stop")) {
        return;
      } else {
        throw new IllegalArgumentException("unknown command " + command);
      }
    }
  }

  private static BlockingQueue<String> commands() {
    BlockingQueue<String> commands = new LinkedBlockingQueue<>();
    Thread reader =
        new Thread(
            () -> {
              try (BufferedReader input =
                  new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                for (String line = input.readLine(); line != null; line = input.readLine()) {
                  commands.add(line);
                }
              } catch (IOException e) {
                System.err.println("control channel broke: " + e);
              }
              // Leave properly if possible, so that shutdown hooks (an attached agent's too) run.
              // A hung workload must not keep an abandoned process alive, hence the halt.
              commands.add("stop");
              try {
                Thread.sleep(GRACE.toMillis());
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              Runtime.getRuntime().halt(2);
            },
            "control");
    reader.setDaemon(true);
    reader.start();
    return commands;
  }
}
