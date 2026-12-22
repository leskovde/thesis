package org.example.shop.sim;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.example.shop.CachingQuoteService;
import org.example.shop.Customer;
import org.example.shop.CustomerDiscount;
import org.example.shop.Product;
import org.example.shop.RuleBasedPriceEngine;
import org.example.shop.ShopServer;
import org.example.shop.Tier;
import org.example.shop.VolumeDiscount;
import org.example.support.Journal;
import org.example.support.Lanes;
import org.example.support.Workload;

/**
 * Customers asking for quotes. A few of them are gold or have a contract. Each user checks the
 * answer against the published price conditions, computed here independently of the application.
 */
public final class ShopWorkload implements Workload {
  private static final int CUSTOMERS = 300;
  private static final int PRODUCTS = 150;
  private static final int BATCH = 8;
  private static final int BATCHES_PER_PRICE_LIST = 25;
  private static final int GOLD_PERCENT = 10;
  private static final int[] CONTRACT_PERCENTS = {17, 23};

  private record Request(String customer, String sku, int quantity) {}

  private final SplittableRandom random;
  private final Journal journal;
  private final Map<String, Customer> customers = new LinkedHashMap<>();
  private final Map<String, Product> products = new LinkedHashMap<>();
  private final ShopServer server;
  private final HttpClient client = HttpClient.newHttpClient();
  private final ExecutorService users = Executors.newFixedThreadPool(BATCH);
  private long batches;

  public ShopWorkload(long seed, Journal journal) throws IOException {
    this.random = new SplittableRandom(seed);
    this.journal = journal;
    for (int i = 0; i < CUSTOMERS; i++) {
      // every 40th customer is gold, every 60th has a contract
      Tier tier = i % 40 == 7 ? Tier.GOLD : Tier.STANDARD;
      int contract = i % 60 == 11 ? CONTRACT_PERCENTS[(i / 60) % 2] : 0;
      customers.put("C" + i, new Customer("C" + i, tier, contract));
    }
    for (int i = 0; i < PRODUCTS; i++) {
      products.put("SKU-" + i, new Product("SKU-" + i, 500 + random.nextInt(20_000)));
    }
    var engine =
        LoggedQuotes.engine(
            new RuleBasedPriceEngine(
                List.of(new CustomerDiscount(GOLD_PERCENT), new VolumeDiscount())),
            journal);
    server =
        new ShopServer(
            LoggedQuotes.service(new CachingQuoteService(customers, products, engine), journal));
  }

  @Override
  public int nextBatch() throws Exception {
    if (++batches % BATCHES_PER_PRICE_LIST == 0) {
      send(HttpRequest.newBuilder(uri("/reload")).POST(HttpRequest.BodyPublishers.noBody()));
    }
    // Distinct products in one batch: no two concurrent requests share a cache entry.
    Set<String> skus = new LinkedHashSet<>();
    while (skus.size() < BATCH) {
      // squaring makes some products far more popular than others
      double popularity = random.nextDouble();
      skus.add("SKU-" + (int) (popularity * popularity * PRODUCTS));
    }
    List<Callable<Boolean>> calls = new ArrayList<>();
    for (String sku : skus) {
      int roll = random.nextInt(1000);
      Request request =
          new Request(
              "C" + random.nextInt(CUSTOMERS),
              roll < 3 ? sku + "-DISCONTINUED" : sku,
              1 + random.nextInt(random.nextInt(10) == 0 ? 80 : 20));
      calls.add(() -> ask(request));
    }
    Lanes.all(users, calls);
    return BATCH;
  }

  @Override
  public void close() {
    users.shutdown();
    server.close();
  }

  private boolean ask(Request request) throws IOException, InterruptedException {
    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(
                uri(
                    "/quote?customer="
                        + request.customer()
                        + "&sku="
                        + request.sku()
                        + "&quantity="
                        + request.quantity())));
    Product product = products.get(request.sku());
    if (product == null) {
      if (response.statusCode() != 404) {
        journal.complain("UNEXPECTED_STATUS", response.statusCode() + " for " + request);
      }
      return false;
    }
    if (response.statusCode() != 200) {
      journal.complain("UNEXPECTED_STATUS", response.statusCode() + " for " + request);
      return false;
    }
    check(request, product, Long.parseLong(response.body().split(" ", 2)[0]));
    return true;
  }

  private void check(Request request, Product product, long unit) {
    Customer customer = customers.get(request.customer());
    if (customer == null) {
      throw new IllegalStateException("unknown customer " + request.customer());
    }
    int quantity = request.quantity();
    int percent =
        customer.contractPercent() > 0
            ? customer.contractPercent()
            : customer.tier() == Tier.GOLD ? GOLD_PERCENT : 0;
    long expected = price(product, percent, quantity);
    if (unit == expected) {
      return;
    }
    boolean contract = customer.contractPercent() > 0;
    for (int other : CONTRACT_PERCENTS) {
      contract |= unit == price(product, other, quantity);
    }
    journal.complain(
        contract ? "CONTRACT_PRICE_MIXED_UP" : "TIER_PRICE_MIXED_UP",
        request + " got " + unit + ", expected " + expected);
  }

  private static long price(Product product, int customerPercent, int quantity) {
    int volume = quantity >= 50 ? 8 : quantity >= 10 ? 5 : 0;
    long afterCustomer = (product.listCents() * (100 - customerPercent) + 50) / 100;
    return (afterCustomer * (100 - volume) + 50) / 100;
  }

  private URI uri(String path) {
    return server.address().resolve(path);
  }

  private HttpResponse<String> send(HttpRequest.Builder request)
      throws IOException, InterruptedException {
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }
}
