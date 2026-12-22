package org.example.shop;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** {@code GET /quote?customer=..&sku=..&quantity=..} and {@code POST /reload}, on loopback. */
public final class ShopServer implements AutoCloseable {
  private final HttpServer server;
  private final ExecutorService handlers = Executors.newFixedThreadPool(4);

  public ShopServer(QuoteService quotes) throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/quote", exchange -> quote(quotes, exchange));
    server.createContext(
        "/reload",
        exchange -> {
          quotes.reload();
          reply(exchange, 200, "reloaded");
        });
    server.setExecutor(handlers);
    server.start();
  }

  public URI address() {
    return URI.create(
        "http://"
            + InetAddress.getLoopbackAddress().getHostAddress()
            + ":"
            + server.getAddress().getPort());
  }

  @Override
  public void close() {
    server.stop(0);
    handlers.shutdown();
  }

  private static void quote(QuoteService quotes, HttpExchange exchange) throws IOException {
    try {
      Map<String, String> query = query(exchange.getRequestURI());
      Quote quote =
          quotes.quote(
              query.getOrDefault("customer", ""),
              query.getOrDefault("sku", ""),
              Integer.parseInt(query.getOrDefault("quantity", "1")));
      reply(exchange, 200, quote.unitCents() + " " + quote.totalCents());
    } catch (QuoteException e) {
      reply(exchange, 404, String.valueOf(e.getMessage()));
    } catch (RuntimeException e) {
      e.printStackTrace();
      reply(exchange, 500, "internal error");
    }
  }

  private static Map<String, String> query(URI uri) {
    Map<String, String> parameters = new HashMap<>();
    String query = uri.getQuery();
    for (String pair : (query == null ? "" : query).split("&", -1)) {
      int equals = pair.indexOf('=');
      if (equals > 0) {
        parameters.put(pair.substring(0, equals), pair.substring(equals + 1));
      }
    }
    return parameters;
  }

  private static void reply(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
