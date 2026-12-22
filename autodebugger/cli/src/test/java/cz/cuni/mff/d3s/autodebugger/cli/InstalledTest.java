package cz.cuni.mff.d3s.autodebugger.cli;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.experiment.EvidenceFile;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(90)
class InstalledTest {
  private static Process launch(String... args) throws IOException {
    var command = new ArrayList<>(List.of("build/install/autodebugger/bin/autodebugger"));
    Collections.addAll(command, args);
    var builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT);
    builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
    return builder.start();
  }

  private static String run(String... args) throws Exception {
    return expect(0, args);
  }

  private static String expect(int exit, String... args) throws Exception {
    Process process = launch(args);
    try {
      String text =
          new String(
              process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      assertEquals(exit, process.waitFor(), text);
      return text;
    } finally {
      process.destroyForcibly();
    }
  }

  @Test
  void missingApplicationIsIncomparable(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("empty-cart.adbg");
    CheckoutTrace.write(file, 2);
    String response =
        expect(4, "replay", file.toString(), "--id", "0", "--classpath", dir.toString(), "--json");
    assertTrue(response.contains("NOT_COMPARABLE"), response);
    assertFalse(response.contains("DIVERGED"), response);
    Path evidence = dir.resolve("incomplete.adce");
    expect(
        4,
        "explain",
        file.toString(),
        "0",
        "--classpath",
        dir.toString(),
        "--output",
        evidence.toString());
    var report = EvidenceFile.read(evidence);
    assertEquals("BASELINE_FAILED", report.status().name());
    assertEquals("NONE", report.strength().name());
    assertEquals("NOT_COMPARABLE", report.trials().get(0).verdict().name());
  }

  @Test
  void checkout(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("checkout.adbg");
    CheckoutTrace.write(file, 501);
    String trace = file.toString(), program = CheckoutTrace.program().toString();
    Path output = dir.resolve("empty.adce");
    assertTrue(run("calls", trace, "--outcome", "Threw", "--json").contains("\"total\":1,"));
    assertTrue(run("show", trace, "0", "--json").contains("ArrayIndexOutOfBoundsException"));
    assertTrue(
        run("replay", trace, "--id", "0", "--classpath", program, "--json").contains("REPRODUCED"));
    run("explain", trace, "0", "--classpath", program, "--output", output.toString());
    var evidence = EvidenceFile.read(output);
    assertEquals(7, evidence.trials().size());
    assertEquals("arg[1][0]", evidence.trials().get(evidence.bestIndex()).edits().get(0).path());
    Process process = launch("ui", trace, "--no-open", "--classpath", program);
    try {
      URI url =
          URI.create(
              new BufferedReader(
                      new InputStreamReader(
                          process.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))
                  .readLine());
      var client = HttpClient.newHttpClient();
      var login =
          client.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.discarding());
      URI base = url.resolve(login.headers().firstValue("location").orElseThrow());
      String cookie = login.headers().firstValue("set-cookie").orElseThrow().split(";", 2)[0];
      class Api {
        String request(String route, boolean post) throws Exception {
          var request =
              HttpRequest.newBuilder(base.resolve("api/" + route))
                  .timeout(Duration.ofSeconds(25))
                  .header("Cookie", cookie);
          if (post)
            request
                .header("Origin", "http://" + base.getAuthority())
                .POST(HttpRequest.BodyPublishers.noBody());
          var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
          assertEquals(200, response.statusCode(), response.body());
          return response.body();
        }
      }
      var api = new Api();
      String page =
          api.request(
              "calls?limit=1&offset=499&method=FIRST&thread=main&text=test.main&outcome=Returned",
              false);
      assertTrue(page.contains("\"total\":500,"));
      assertTrue(page.contains("\"id\":\"500\""));
      assertTrue(page.contains("<script>alert(1)</script>"));
      assertTrue(api.request("call?id=0", false).contains("ArrayIndexOutOfBoundsException"));
      assertTrue(api.request("compare?id=0&other=1", false).contains("\"path\":\"arg[1][0]\""));
      assertTrue(api.request("replay?id=0", true).contains("Reproduced"));
      String report = api.request("explain?id=0", true);
      assertTrue(report.contains("ONE_MINIMAL"));
      assertTrue(report.contains("FORWARD_ONLY"));
      assertTrue(report.contains("arg[1][0]"));
    } finally {
      process.destroy();
      if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly();
    }
  }
}
