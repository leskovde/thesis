package cz.cuni.mff.d3s.autodebugger.server;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.*;
import cz.cuni.mff.d3s.autodebugger.agent.MethodPattern;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jspecify.annotations.Nullable;

public final class LocalServer implements AutoCloseable {
  private static final Map<String, String> ASSETS =
      Map.of(
          "index.html",
          "text/html",
          "style.css",
          "text/css",
          "app.js",
          "text/javascript",
          "tree.js",
          "text/javascript");
  private final HttpServer server;
  private final ExecutorService pool = Executors.newFixedThreadPool(4);
  private final String origin;
  private final String host;
  private final String ticket = secret();
  private final String base = "/" + secret() + "/";
  private final String cookie = "session=" + secret();
  private final AtomicBoolean redeemed = new AtomicBoolean();
  private volatile Optional<Experiments> experiments;
  private final Live live;

  /**
   * @param recordings the folder for recordings made from the browser
   */
  public LocalServer(Optional<Experiments> experiments, Path recordings) throws IOException {
    this.experiments = experiments;
    live = new Live(recordings);
    server =
        HttpServer.create(
            new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 0), 16);
    host = "127.0.0.1:" + server.getAddress().getPort();
    origin = "http://" + host;
    server.setExecutor(pool);
    server.createContext("/", this::handle);
    server.start();
  }

  private static String secret() {
    byte[] random = new byte[32];
    new SecureRandom().nextBytes(random);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
  }

  public URI url() {
    return URI.create(origin + "/?token=" + ticket);
  }

  @Override
  public void close() throws IOException {
    server.stop(0);
    pool.shutdownNow();
    live.close();
  }

  private void handle(HttpExchange x) throws IOException {
    try (x) {
      var h = x.getResponseHeaders();
      h.set(
          "Content-Security-Policy",
          "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
      h.set("X-Content-Type-Options", "nosniff");
      h.set("Referrer-Policy", "no-referrer");
      h.set("Cache-Control", "no-store");
      h.set("Cross-Origin-Resource-Policy", "same-origin");
      try {
        dispatch(x);
      } catch (IllegalArgumentException e) {
        error(x, 400, e.getMessage());
      } catch (IOException | RuntimeException e) {
        if (x.getResponseCode() < 0) error(x, 500, e.getMessage());
      }
    }
  }

  private void dispatch(HttpExchange x) throws IOException {
    var h = x.getRequestHeaders();
    boolean post = x.getRequestMethod().equals("POST");
    boolean get = x.getRequestMethod().equals("GET");
    URI uri = x.getRequestURI();
    String path = uri.getRawPath();
    if (uri.isAbsolute()
        || uri.getRawAuthority() != null
        || !List.of(host).equals(h.get("Host"))
        || ((post || h.containsKey("Origin")) && !List.of(origin).equals(h.get("Origin")))
        || "cross-site".equals(h.getFirst("Sec-Fetch-Site"))) {
      error(x, 403, "Invalid request origin");
      return;
    }
    if (get
        && path.equals("/")
        && ("token=" + ticket).equals(uri.getRawQuery())
        && redeemed.compareAndSet(false, true)) {
      x.getResponseHeaders()
          .set("Set-Cookie", cookie + "; HttpOnly; SameSite=Strict; Path=" + base);
      x.getResponseHeaders().set("Location", base);
      x.sendResponseHeaders(303, -1);
      return;
    }
    if (!path.startsWith(base)
        || h.getOrDefault("Cookie", List.of()).stream()
            .flatMap(v -> Arrays.stream(v.split("; *", -1)))
            .noneMatch(cookie::equals)) {
      error(x, 403, "Open the launch URL from the terminal");
      return;
    }
    String route = path.substring(base.length());
    if (route.startsWith("api/")) {
      String action = route.substring(4);
      boolean write =
          Set.of("record", "add", "remove", "finish", "replay", "explain").contains(action);
      if (write ? !post : !get) {
        error(x, 405, "Wrong HTTP method");
        return;
      }
      var query = parse(uri.getRawQuery());
      Object result = api(action, query);
      send(x, 200, "application/json", Json.encode(result).getBytes(UTF_8));
      return;
    }
    String file = route.isEmpty() ? "index.html" : route;
    if (get && ASSETS.containsKey(file)) {
      try (var resource = LocalServer.class.getResourceAsStream("/web/" + file)) {
        if (resource != null) {
          send(x, 200, ASSETS.get(file), resource.readAllBytes());
          return;
        }
      }
    }
    error(x, 404, "Resource unavailable");
  }

  private static Map<String, String> parse(@Nullable String raw) {
    Map<String, String> params = new HashMap<>();
    if (raw == null || raw.isEmpty()) return params;
    if (raw.length() > 8192) throw new IllegalArgumentException("Query too long");
    for (String pair : raw.split("&", -1)) {
      String[] parts = pair.split("=", 2);
      if (parts.length != 2 || params.put(parts[0], URLDecoder.decode(parts[1], UTF_8)) != null)
        throw new IllegalArgumentException("Invalid parameter");
    }
    return params;
  }

  private Object api(String action, Map<String, String> p) throws IOException {
    Set<String> allowed =
        switch (action) {
          case "calls" -> Set.of("offset", "limit", "method", "thread", "outcome", "text");
          case "call", "replay" -> Set.of("id");
          case "compare" -> Set.of("id", "other");
          case "explain" -> Set.of("id", "like", "separate");
          case "methods" -> Set.of("pid", "text");
          case "record" -> Set.of("pid", "patterns");
          case "add", "remove" -> Set.of("patterns");
          default -> Set.of();
        };
    if (!allowed.containsAll(p.keySet()))
      throw new IllegalArgumentException("Unexpected parameter");
    String pid = p.getOrDefault("pid", "");
    switch (action) {
      case "live":
        return live.state();
      case "methods":
        return live.methods(pid, p.getOrDefault("text", ""));
      case "record":
        return live.record(pid, patterns(p));
      case "add":
        return live.add(patterns(p));
      case "remove":
        return live.remove(patterns(p));
      case "finish":
        var finished = live.finish();
        experiments =
            Optional.of(
                new Experiments(new Session(finished.trace()), finished.classPath(), Set.of()));
        return Map.of("trace", finished.trace().toString(), "problems", finished.problems());
      default:
        break;
    }
    var open = experiments;
    if (action.equals("session"))
      return Map.of(
          "coverage",
          open.map(e -> e.session().coverage()),
          "replay",
          open.map(e -> !e.classpath().isEmpty()).orElse(false));
    var runner = open.orElseThrow(() -> new IllegalArgumentException("No trace selected"));
    Session session = runner.session();
    if (action.equals("calls"))
      return session.page(
          new Session.Filter(
              p.getOrDefault("method", ""),
              p.getOrDefault("outcome", ""),
              p.getOrDefault("thread", ""),
              p.getOrDefault("text", "")),
          Integer.parseInt(p.getOrDefault("offset", "0")),
          Integer.parseInt(p.getOrDefault("limit", "50")));
    long id = Long.parseLong(p.getOrDefault("id", ""));
    return switch (action) {
      case "call" -> {
        var call = session.call(id);
        yield Map.of("call", call, "changes", Experiments.changes(call.before(), call.after()));
      }
      case "compare" -> {
        var left = session.call(id);
        var right = session.call(Long.parseLong(p.getOrDefault("other", "")));
        yield Map.of(
            "left",
            left,
            "right",
            right,
            "before",
            Experiments.changes(left.before(), right.before()),
            "after",
            Experiments.changes(left.after(), right.after()));
      }
      case "replay" -> {
        try (var worker = runner.worker()) {
          yield worker.replay(session.call(id));
        }
      }
      case "explain" ->
          Experiments.report(
              runner.explain(
                  id,
                  p.containsKey("like")
                      ? OptionalLong.of(Long.parseLong(p.get("like")))
                      : OptionalLong.empty(),
                  switch (p.getOrDefault("separate", "false")) {
                    case "true" -> true;
                    case "false" -> false;
                    default ->
                        throw new IllegalArgumentException("Expected separate=true or false");
                  }));
      default -> throw new IllegalArgumentException("Unknown API route");
    };
  }

  private static List<MethodPattern> patterns(Map<String, String> p) {
    var patterns =
        p.getOrDefault("patterns", "")
            .lines()
            .filter(line -> !line.isBlank())
            .map(line -> MethodPattern.parse(line.strip()))
            .toList();
    if (patterns.isEmpty()) throw new IllegalArgumentException("Name at least one method");
    return patterns;
  }

  private static void error(HttpExchange x, int code, @Nullable String message) throws IOException {
    send(
        x,
        code,
        "application/json",
        Json.encode(Map.of("error", Objects.requireNonNullElse(message, "Request failed")))
            .getBytes(UTF_8));
  }

  private static void send(HttpExchange x, int code, String type, byte[] body) throws IOException {
    x.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
    x.sendResponseHeaders(code, body.length);
    x.getResponseBody().write(body);
  }
}
