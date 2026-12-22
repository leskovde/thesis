package cz.cuni.mff.d3s.autodebugger.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cuni.mff.d3s.autodebugger.scenarios.Jdk;
import cz.cuni.mff.d3s.autodebugger.scenarios.Launch;
import cz.cuni.mff.d3s.autodebugger.scenarios.RunningTarget;
import cz.cuni.mff.d3s.autodebugger.scenarios.Scenario;
import cz.cuni.mff.d3s.autodebugger.scenarios.Variant;
import cz.cuni.mff.d3s.autodebugger.server.LocalServer;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the Live screen does: choose methods, record a running program, open the result, replay. */
class BrowserFlowTest {
  private static final String TOTALS = "org.example.billing.VatTotalsCalculator#totals";

  /** The page's side of the HTTP interface. */
  private static final class Page {
    private final HttpClient client =
        HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final URI base;

    Page(LocalServer server) throws Exception {
      var request = HttpRequest.newBuilder(server.url()).build();
      base = client.send(request, HttpResponse.BodyHandlers.ofString()).uri();
    }

    String get(String action) throws Exception {
      return send(HttpRequest.newBuilder(base.resolve("api/" + action)));
    }

    String post(String action) throws Exception {
      return send(
          HttpRequest.newBuilder(base.resolve("api/" + action))
              .POST(HttpRequest.BodyPublishers.noBody())
              .header("Origin", "http://" + base.getAuthority()));
    }

    private String send(HttpRequest.Builder request) throws Exception {
      var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode(), response.body());
      return response.body();
    }
  }

  private static RunningTarget billing() {
    return Launch.of(Scenario.BILLING, Variant.BUGGY).on(Jdk.of(17)).start();
  }

  private static String record(RunningTarget target) {
    String patterns = URLEncoder.encode(TOTALS + "\norg.example.Nope#x", StandardCharsets.UTF_8);
    return "record?pid=" + target.pid() + "&patterns=" + patterns;
  }

  @Test
  void recordsARunningProgramAndReplaysIt(@TempDir Path folder) throws Exception {
    try (var target = billing();
        var server = new LocalServer(Optional.empty(), folder)) {
      var page = new Page(server);
      String found = page.get("methods?text=vattotals&pid=" + target.pid());
      assertTrue(found.contains("\"name\":\"totals\""), found);

      String state = page.post(record(target));
      assertTrue(state.contains("\"name\":\"totals\"") && state.contains("Nope"), state);
      target.run(50);
      assertTrue(page.post("finish").contains("\"problems\":[]"));

      assertTrue(page.get("live").contains("\"machines\""));
      assertTrue(page.get("session").contains("\"replay\":true"));
      assertTrue(page.get("calls").contains(TOTALS));
      assertTrue(page.post("replay?id=1").contains("Reproduced"));
      target.run(50);
    }
  }

  @Test
  void keepsWhatWasRecordedWhenTheProgramDies(@TempDir Path folder) throws Exception {
    try (var target = billing();
        var server = new LocalServer(Optional.empty(), folder)) {
      var page = new Page(server);
      page.post(record(target));
      target.run(50);
      TimeUnit.SECONDS.sleep(1); // The recorder writes in the background.
      target.process().destroyForcibly();
      target.process().onExit().get(10, TimeUnit.SECONDS);

      assertTrue(page.post("finish").contains("The program ended"));
      String session = page.get("session");
      assertTrue(session.contains("\"ended\":false"), session);
      assertTrue(page.get("calls").contains(TOTALS));
    }
  }
}
