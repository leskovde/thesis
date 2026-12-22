package cz.cuni.mff.d3s.autodebugger.server;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.trace.MethodRef;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

public class LocalServerTest {
  private final HttpClient client = HttpClient.newHttpClient();

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private record Browser(URI base, String cookie) {
    HttpRequest.Builder get(String path) {
      return HttpRequest.newBuilder(base.resolve(path)).header("Cookie", cookie);
    }

    HttpRequest.Builder post(String path) {
      return get(path)
          .POST(HttpRequest.BodyPublishers.noBody())
          .header("Origin", "http://" + base.getAuthority());
    }
  }

  private Browser login(LocalServer server) throws Exception {
    URI url = server.url();
    assertEquals("127.0.0.1", url.getHost());
    var login = send(HttpRequest.newBuilder(url));
    assertEquals(303, login.statusCode());
    assertEquals(403, send(HttpRequest.newBuilder(url)).statusCode());
    String cookie = login.headers().firstValue("Set-Cookie").orElseThrow();
    assertTrue(cookie.contains("HttpOnly; SameSite=Strict"));
    assertTrue(
        login
            .headers()
            .firstValue("Content-Security-Policy")
            .orElseThrow()
            .contains("default-src 'none'"));
    return new Browser(
        url.resolve(login.headers().firstValue("Location").orElseThrow()), cookie.split(";", 2)[0]);
  }

  @Test
  void access() throws Exception {
    try (var server = new LocalServer(Optional.empty(), Optional.empty(), Optional.empty())) {
      URI url = server.url();
      try (Socket socket =
          new Socket(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), url.getPort())) {
        socket.setSoTimeout(3000);
        socket
            .getOutputStream()
            .write(
                ("GET /?" + url.getRawQuery() + " HTTP/1.1\r\nHost: attacker.invalid\r\n\r\n")
                    .getBytes(UTF_8));
        assertTrue(
            new BufferedReader(new InputStreamReader(socket.getInputStream(), UTF_8))
                .readLine()
                .contains("403"));
      }
      var b = login(server);
      assertEquals(403, send(HttpRequest.newBuilder(b.base.resolve("api/live"))).statusCode());
      assertEquals(403, send(b.get("api/live").header("Origin", "null")).statusCode());
      assertEquals(
          403, send(b.get("api/attach").POST(HttpRequest.BodyPublishers.noBody())).statusCode());
      assertEquals(
          403,
          send(b.post("api/start").setHeader("Origin", "http://attacker.invalid")).statusCode());
      assertEquals(405, send(b.get("api/detach")).statusCode());
      assertEquals(404, send(b.get("%2e%2e/secret")).statusCode());
      assertEquals(400, send(b.get("api/session?file=/etc/passwd")).statusCode());
      assertTrue(send(b.get("api/live")).body().contains("\"available\":false"));
    }
  }

  public static void main(String[] args) throws Exception {
    System.out.println("ready");
    if (System.in.read() == -1) return;
  }

  @Test
  void recording() throws Exception {
    var events = new ArrayList<String>();
    Path trace = Path.of("chosen");
    var method = new MethodRef("Test", "run", "()V");
    var port =
        new Recorder() {
          @Override
          public List<MethodRef> attach(long pid, Path path) {
            events.add(pid + " " + path);
            return List.of(method);
          }

          @Override
          public void start(List<MethodRef> probes) {
            events.add(probes.toString());
          }

          @Override
          public void stop() {
            events.add("stop");
          }

          @Override
          public void detach() {
            events.add("detach");
          }
        };
    var process =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp",
                Path.of(
                        LocalServerTest.class
                            .getProtectionDomain()
                            .getCodeSource()
                            .getLocation()
                            .toURI())
                    .toString(),
                LocalServerTest.class.getName())
            .start();
    try (var server = new LocalServer(Optional.empty(), Optional.of(port), Optional.of(trace))) {
      assertEquals(
          "ready",
          new BufferedReader(new InputStreamReader(process.getInputStream(), UTF_8)).readLine());
      var b = login(server);
      assertEquals(400, send(b.post("api/start?methods=0")).statusCode());
      assertEquals(200, send(b.post("api/attach?pid=" + process.pid())).statusCode());
      assertEquals(400, send(b.post("api/start?methods=1")).statusCode());
      assertEquals(200, send(b.post("api/start?methods=0")).statusCode());
      assertEquals(200, send(b.post("api/stop")).statusCode());
      assertEquals(200, send(b.post("api/detach")).statusCode());
      assertEquals(
          List.of(process.pid() + " chosen", "[" + method + "]", "stop", "detach"), events);
    } finally {
      process.destroyForcibly();
      assertTrue(process.waitFor(5, TimeUnit.SECONDS));
    }
  }
}
