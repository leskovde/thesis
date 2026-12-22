package org.example.warehouse.sim;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.example.support.Journal;
import org.example.support.Workload;
import org.example.warehouse.Dispatcher;
import org.example.warehouse.DraftingPickStation;
import org.example.warehouse.OrderFailedException;
import org.example.warehouse.OrderLine;
import org.example.warehouse.PickList;
import org.example.warehouse.PickOrder;
import org.example.warehouse.PickStation;
import org.example.warehouse.ShelfStock;

/**
 * Orders for eight zones. The floor manager keeps a paper count of every shelf, so knows which
 * orders can be picked, and checks each parcel against its order.
 */
public final class WarehouseWorkload implements Workload {
  private static final int ZONES = 8;
  private static final int ARTICLES = 20;
  private static final int BATCHES_PER_DELIVERY_ROUND = 10;
  private static final int BATCHES_PER_STOCKTAKE = 250;

  private final SplittableRandom random;
  private final Journal journal;
  private final Map<String, ShelfStock> shelves = new LinkedHashMap<>();
  private final Map<String, Map<String, Integer>> paper = new LinkedHashMap<>();
  private final Dispatcher dispatcher;
  private long batches;
  private long orders;

  public WarehouseWorkload(long seed, Journal journal) {
    this.random = new SplittableRandom(seed);
    this.journal = journal;
    Map<String, PickStation> stations = new LinkedHashMap<>();
    for (int z = 0; z < ZONES; z++) {
      String zone = "Z" + z;
      ShelfStock shelf = new ShelfStock();
      Map<String, Integer> count = new LinkedHashMap<>();
      for (int a = 0; a < ARTICLES; a++) {
        count.put("ART-" + a, 30);
        shelf.recount("ART-" + a, 30);
      }
      shelves.put(zone, shelf);
      paper.put(zone, count);
      stations.put(
          zone,
          LoggedPicking.station(
              new DraftingPickStation(LoggedPicking.stock(shelf, journal)), journal));
    }
    this.dispatcher = new Dispatcher(stations);
  }

  @Override
  public int nextBatch() {
    batches++;
    // between batches no picker is working, so the shelves can be touched from here
    if (batches % BATCHES_PER_STOCKTAKE == 0) {
      paper.forEach((zone, count) -> count.forEach(shelf(zone)::recount));
    } else if (batches % BATCHES_PER_DELIVERY_ROUND == 0) {
      deliver();
    }
    Map<PickOrder, CompletableFuture<PickList>> parcels = new LinkedHashMap<>();
    for (String zone : paper.keySet()) {
      PickOrder order = order(zone);
      parcels.put(order, dispatcher.dispatch(order));
    }
    parcels.forEach(this::check);
    return ZONES;
  }

  @Override
  public void close() {
    dispatcher.close();
  }

  private void deliver() {
    paper.forEach(
        (zone, count) ->
            count.replaceAll(
                (sku, units) -> {
                  if (units >= 5) {
                    return units;
                  }
                  shelf(zone).release(sku, 24);
                  return units + 24;
                }));
  }

  private PickOrder order(String zone) {
    Set<String> skus = new LinkedHashSet<>();
    int lines = 1 + random.nextInt(3);
    while (skus.size() < lines) {
      skus.add("ART-" + random.nextInt(ARTICLES));
    }
    List<OrderLine> ordered = new ArrayList<>();
    for (String sku : skus) {
      ordered.add(new OrderLine(sku, 1 + random.nextInt(3)));
    }
    if (random.nextInt(150) == 0) {
      // somebody orders far more than any shelf holds
      ordered.add(new OrderLine("ART-" + ARTICLES, 500));
    }
    return new PickOrder("O-" + ++orders, zone, ordered);
  }

  private void check(PickOrder order, CompletableFuture<PickList> parcel) {
    Map<String, Integer> count = paper(order.zone());
    boolean available =
        order.lines().stream().allMatch(line -> line.units() <= count.getOrDefault(line.sku(), 0));
    try {
      PickList picked = parcel.join();
      if (!picked.items().equals(order.lines())) {
        journal.complain("WRONG_PARCEL", order.id() + " got " + picked.items());
      }
      order.lines().forEach(line -> count.merge(line.sku(), -line.units(), Integer::sum));
    } catch (CompletionException e) {
      if (!(e.getCause() instanceof OrderFailedException)) {
        throw e;
      }
      if (available) {
        journal.complain("PHANTOM_SHORTAGE", order.id() + ": " + e.getCause().getCause());
      }
    }
  }

  private ShelfStock shelf(String zone) {
    ShelfStock shelf = shelves.get(zone);
    if (shelf == null) {
      throw new IllegalArgumentException(zone);
    }
    return shelf;
  }

  private Map<String, Integer> paper(String zone) {
    Map<String, Integer> count = paper.get(zone);
    if (count == null) {
      throw new IllegalArgumentException(zone);
    }
    return count;
  }
}
