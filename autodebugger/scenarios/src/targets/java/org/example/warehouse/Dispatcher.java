package org.example.warehouse;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Hands each order to the picker of its zone; a zone's orders are picked one after another. */
public final class Dispatcher implements AutoCloseable {
  private record Lane(PickStation station, ExecutorService picker) {}

  private final Map<String, Lane> lanes = new LinkedHashMap<>();

  public Dispatcher(Map<String, PickStation> stations) {
    stations.forEach(
        (zone, station) ->
            lanes.put(
                zone,
                new Lane(
                    station,
                    Executors.newSingleThreadExecutor(
                        task -> new Thread(task, "picker-" + zone)))));
  }

  /** Completes with the pick list, or with the {@link OrderFailedException}. */
  public CompletableFuture<PickList> dispatch(PickOrder order) {
    Lane lane = lanes.get(order.zone());
    if (lane == null) {
      throw new IllegalArgumentException("no such zone: " + order.zone());
    }
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            return lane.station().prepare(order);
          } catch (OrderFailedException e) {
            throw new CompletionException(e);
          }
        },
        lane.picker());
  }

  @Override
  public void close() {
    lanes.values().forEach(lane -> lane.picker().shutdown());
  }
}
