package org.example.billing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Bills every file in {@code inbox} on a pool of workers. */
public final class BillingService implements AutoCloseable {
  private final Path inbox;
  private final Path outbox;
  private final Path rejected;
  private final OrderParser parser;
  private final TotalsCalculator calculator;
  private final ExecutorService workers = Executors.newFixedThreadPool(4);

  public BillingService(Path root, OrderParser parser, TotalsCalculator calculator)
      throws IOException {
    this.inbox = Files.createDirectories(root.resolve("inbox"));
    this.outbox = Files.createDirectories(root.resolve("outbox"));
    this.rejected = Files.createDirectories(root.resolve("rejected"));
    this.parser = parser;
    this.calculator = calculator;
  }

  public Path inbox() {
    return inbox;
  }

  public Path outbox() {
    return outbox;
  }

  public Path rejected() {
    return rejected;
  }

  /** Processes what is in the inbox now. Failed files are moved aside and reported. */
  public List<BillingException> processInbox() throws IOException, InterruptedException {
    List<Future<?>> jobs = new ArrayList<>();
    try (DirectoryStream<Path> files = Files.newDirectoryStream(inbox, "*.order")) {
      for (Path file : files) {
        jobs.add(
            workers.submit(
                () -> {
                  bill(file);
                  return null;
                }));
      }
    }
    List<BillingException> failures = new ArrayList<>();
    for (Future<?> job : jobs) {
      try {
        job.get();
      } catch (ExecutionException e) {
        if (e.getCause() instanceof BillingException failure) {
          failures.add(failure);
        } else {
          throw new IllegalStateException(e);
        }
      }
    }
    return failures;
  }

  @Override
  public void close() {
    workers.shutdown();
  }

  private void bill(Path file) throws BillingException, IOException {
    String name = String.valueOf(file.getFileName());
    try {
      Order order = parser.parse(Files.readString(file, StandardCharsets.UTF_8));
      Totals totals = calculator.totals(order);
      Files.writeString(outbox.resolve(order.number() + ".invoice"), render(order, totals));
      Files.delete(file);
    } catch (OrderFormatException e) {
      Files.move(file, rejected.resolve(name), StandardCopyOption.REPLACE_EXISTING);
      throw new BillingException("cannot bill " + name, e);
    }
  }

  private static String render(Order order, Totals totals) {
    return String.format(
        Locale.ROOT,
        "invoice %s %s%nnet %d%nvat %d%nrounding %d%npayable %d%n",
        order.number(),
        order.payment(),
        totals.netHellers(),
        totals.vatHellers(),
        totals.roundingHellers(),
        totals.payableHellers());
  }
}
