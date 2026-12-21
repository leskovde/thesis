package org.example.billing.sim;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import org.example.billing.BillingException;
import org.example.billing.BillingService;
import org.example.billing.TextOrderParser;
import org.example.billing.VatTotalsCalculator;
import org.example.support.Journal;
import org.example.support.Workload;

/**
 * Tills dropping order files into the inbox. A few customers pay cash, and now and then a till
 * writes a garbled file. Each invoice is checked against the accounting rules.
 */
public final class BillingWorkload implements Workload {
  private static final int BATCH = 8;
  private static final int[] VAT_RATES = {12, 21};

  /** What the accounting rules say about one order. */
  private record Expected(long payableHellers, String kind) {}

  private final SplittableRandom random;
  private final Journal journal;
  private final BillingService billing;
  private long orders;

  public BillingWorkload(long seed, Journal journal, Path directory) throws IOException {
    this.random = new SplittableRandom(seed);
    this.journal = journal;
    this.billing =
        new BillingService(
            directory.resolve("billing"),
            LoggedBilling.parser(new TextOrderParser(), journal),
            LoggedBilling.calculator(new VatTotalsCalculator(), journal));
  }

  @Override
  public int nextBatch() throws Exception {
    Map<String, Expected> expected = new LinkedHashMap<>();
    List<String> garbled = new ArrayList<>();
    for (int i = 0; i < BATCH; i++) {
      String number = "INV-" + ++orders;
      if (random.nextInt(300) == 0) {
        garbled.add(number + ".order");
        drop(number, "order " + number + " card\nSKU-1 two 10.00 21%\n");
      } else {
        expected.put(number, order(number));
      }
    }
    for (BillingException failure : billing.processInbox()) {
      if (garbled.stream().noneMatch(name -> String.valueOf(failure.getMessage()).endsWith(name))) {
        journal.complain("REJECTED_GOOD_ORDER", String.valueOf(failure.getMessage()));
      }
    }
    for (Map.Entry<String, Expected> invoice : expected.entrySet()) {
      check(invoice.getKey(), invoice.getValue());
    }
    for (String name : garbled) {
      Files.delete(billing.rejected().resolve(name));
    }
    return BATCH;
  }

  @Override
  public void close() {
    billing.close();
  }

  private Expected order(String number) throws IOException {
    boolean cash = random.nextInt(20) == 0;
    int lines = 1 + random.nextInt(6);
    // most shops sell mostly one VAT rate per basket
    boolean mixed = lines > 1 && random.nextInt(3) == 0;
    int mainRate = VAT_RATES[random.nextInt(VAT_RATES.length)];
    StringBuilder content =
        new StringBuilder("order " + number + (cash ? " cash" : " card") + "\n");
    Map<Integer, Long> net = new TreeMap<>();
    for (int i = 0; i < lines; i++) {
      int rate = mixed && i == 0 ? VAT_RATES[0] + VAT_RATES[1] - mainRate : mainRate;
      int quantity = 1 + random.nextInt(5);
      long unit = 100L + random.nextInt(50_000);
      net.merge(rate, quantity * unit, Long::sum);
      content.append(
          String.format(
              Locale.ROOT,
              "SKU-%d %d %d.%02d %d%%%n",
              random.nextInt(500),
              quantity,
              unit / 100,
              unit % 100,
              rate));
    }
    drop(number, content.toString());
    long gross = 0;
    for (Map.Entry<Integer, Long> rate : net.entrySet()) {
      gross += rate.getValue() + (rate.getValue() * rate.getKey() + 50) / 100;
    }
    long payable = cash ? (gross + 50) / 100 * 100 : gross;
    String kind =
        !cash
            ? "CARD_AMOUNT_WRONG"
            : net.size() > 1 ? "CASH_MIXED_RATES_WRONG" : "CASH_SINGLE_RATE_WRONG";
    return new Expected(payable, kind);
  }

  private void drop(String number, String content) throws IOException {
    Files.writeString(billing.inbox().resolve(number + ".order"), content, StandardCharsets.UTF_8);
  }

  private void check(String number, Expected expected) throws IOException {
    Path invoice = billing.outbox().resolve(number + ".invoice");
    if (!Files.exists(invoice)) {
      journal.complain("MISSING_INVOICE", number);
      return;
    }
    long payable =
        Files.readAllLines(invoice).stream()
            .filter(line -> line.startsWith("payable "))
            .mapToLong(line -> Long.parseLong(line.substring("payable ".length())))
            .findFirst()
            .orElseThrow();
    if (payable != expected.payableHellers()) {
      journal.complain(
          expected.kind(),
          number + " asks " + payable + ", should be " + expected.payableHellers());
    }
    Files.delete(invoice);
  }
}
