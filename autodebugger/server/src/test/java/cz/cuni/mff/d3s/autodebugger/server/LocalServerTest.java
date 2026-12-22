package cz.cuni.mff.d3s.autodebugger.server;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.Path;
import java.util.*;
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
    try (var server = new LocalServer(Optional.empty(), Path.of("unused"))) {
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
          403, send(b.get("api/record").POST(HttpRequest.BodyPublishers.noBody())).statusCode());
      assertEquals(
          403,
          send(b.post("api/record").setHeader("Origin", "http://attacker.invalid")).statusCode());
      assertEquals(405, send(b.get("api/finish")).statusCode());
      assertEquals(404, send(b.get("%2e%2e/secret")).statusCode());
      assertEquals(400, send(b.get("api/session?file=/etc/passwd")).statusCode());
      assertEquals(400, send(b.post("api/record?pid=1&patterns=a%23b")).statusCode());
      assertEquals(400, send(b.post("api/finish")).statusCode());
    }
  }
}
