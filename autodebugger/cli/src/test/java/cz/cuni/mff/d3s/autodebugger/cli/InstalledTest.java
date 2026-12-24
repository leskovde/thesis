package cz.cuni.mff.d3s.autodebugger.cli;

import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.Checker;
import cz.cuni.mff.d3s.autodebugger.evidence.Claim;
import cz.cuni.mff.d3s.autodebugger.evidence.EvidenceReader;
import cz.cuni.mff.d3s.autodebugger.evidence.Trial;
import cz.cuni.mff.d3s.autodebugger.fixcheck.Condition;
import cz.cuni.mff.d3s.autodebugger.fixcheck.FixCheck;
import cz.cuni.mff.d3s.autodebugger.replay.Writes;
import cz.cuni.mff.d3s.autodebugger.server.Json;
import cz.cuni.mff.d3s.autodebugger.store.TraceFile;
import cz.cuni.mff.d3s.autodebugger.trace.*;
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

  static String expect(int exit, String... args) throws Exception {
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
  void aCallWitnessCanShowCapturedWrites() {
    var writes =
        new Writes(List.of(new Writes.Part("writes/receiver.log", Writes.Kind.TEXT, "line")));
    assertEquals(
        "{\"tag\":\"Writes\",\"parts\":[{\"tag\":\"Part\",\"sink\":\"writes/receiver.log\","
            + "\"kind\":\"TEXT\",\"content\":\"line\"}]}",
        Json.encode(writes));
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
    var written = EvidenceReader.read(evidence);
    assertInstanceOf(Trial.NotComparable.class, written.trials().get(0).result());
    assertEquals(List.of(), written.claims());
    expect(4, "check", evidence.toString(), "--classpath", dir.toString());
  }

  @Test
  void separateFlipsHaveTheirOwnCheckedClaims(@TempDir Path dir) throws Exception {
    // Either argument alone can raise the maximum from zero to one.
    Path trace = dir.resolve("maximum.adbg");
    try (var sink = TraceFile.create(trace)) {
      sink.accept(new TraceEvent.SessionStarted(2, "maximum", 1, false));
      for (int i = 0; i < 2; i++) {
        var n = new Value.Primitive(PrimitiveType.INT, i);
        var state = new Snapshot(List.of(), List.of(new Value.Null(), n, n));
        var call =
            new CallRecord(
                i,
                OptionalLong.empty(),
                new MethodRef("java.lang.Math", "max", "(II)I"),
                1,
                "main",
                0,
                1,
                new CallSite("Test", "main", "Test.java", 1),
                new Ambient("en", "UTC", Map.of()),
                state,
                List.of(),
                new Outcome.Returned(new Snapshot(List.of(), List.of(n))),
                state,
                List.of());
        sink.accept(new TraceEvent.CallRecorded(call));
      }
      sink.accept(new TraceEvent.SessionEnded(2, 0));
    }
    Path output = dir.resolve("both.adce");
    String text =
        run(
            "explain",
            trace.toString(),
            "0",
            "--like",
            "1",
            "--separate",
            "--classpath",
            CheckoutTrace.program().toString(),
            "--output",
            output.toString());
    assertTrue(text.contains("That does not make each one a cause."), text);
    assertTrue(text.contains("Search testimony only"), text);
    assertTrue(text.contains("No further separate flip"), text);
    var alternatives = text.lines().filter(line -> line.contains("one-minimal  ACCEPTED")).toList();
    assertEquals(2, alternatives.size(), text);
    assertTrue(alternatives.get(0).contains("arg[0]"));
    assertTrue(alternatives.get(1).contains("arg[1]"));
    assertEquals(
        2,
        EvidenceReader.read(output).claims().stream()
            .filter(Claim.FlipsMinimally.class::isInstance)
            .count());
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
    var evidence = EvidenceReader.read(output);
    assertEquals(7, evidence.trials().size());
    assertTrue(Checker.check(evidence).toString().contains("arg[1][0]: () -> (INT 0)"));
    assertTrue(run("check", output.toString(), "--classpath", program).contains("was run again"));
    assertTrue(run("check", output.toString()).contains("NOTHING WAS RUN AGAIN"));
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
      assertTrue(report.contains("\"mode\":\"FIRST\""));
      String separate = api.request("explain?id=0&separate=true", true);
      assertTrue(separate.contains("\"mode\":\"SEPARATE\""));
      assertTrue(separate.contains("\"contrasts\":[{"));
      assertTrue(separate.contains("\"ruling\":\"ACCEPTED\""));
      assertTrue(separate.contains("\"stop\":\"REPLAY_LIMIT\""));
      assertTrue(separate.contains("Replay budget ended."));
      assertTrue(report.contains("FORWARD_ONLY"));
      assertTrue(report.contains("arg[1][0]"));
    } finally {
      process.destroy();
      if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly();
    }
  }

  @Test
  @Timeout(180)
  void checkChangesAndRerunOnlySupportedClaims(@TempDir Path dir) throws Exception {
    String old = FixTrace.program(dir.resolve("old"), false);
    String next = FixTrace.program(dir.resolve("new"), true);
    String pair = FixTrace.write(dir.resolve("pair.adbg"), 2, 0);
    String outside = expect(3, "fixcheck", pair, "--old", old, "--new", next, "--json");
    assertTrue(outside.contains("\"unexplained\":[\"2\"]"), outside);
    assertTrue(outside.contains("after/arg[0][0]"), outside);
    String evidence = pair + ".fixcheck.adce";
    assertTrue(run("check", evidence, "--old", old, "--new", next).contains("ACCEPTED"));
    assertTrue(expect(4, "check", evidence, "--old", old, "--new", old).contains("REJECTED"));
    var explained =
        run(
            "fixcheck",
            pair,
            "--old",
            old,
            "--new",
            next,
            "--condition",
            "Batch#affected",
            "--method",
            "Batch#process",
            "--output",
            dir.resolve("explained.adce").toString());
    assertTrue(explained.contains("1 changed (0 unexplained)"), explained);
    assertTrue(explained.contains("2 -> 3"), explained);
    var pin = Condition.pin(List.of(Path.of(next)), "Batch#affected");
    var mismatch =
        new FixCheck(
                List.of(Path.of(old)),
                List.of(Path.of(next)),
                Duration.ofSeconds(15),
                Optional.of(pin))
            .check(Path.of(pair), m -> true)
            .report();
    assertEquals(4, mismatch.exitCode());
    assertEquals(2, mismatch.explanation().orElseThrow().noAnswer());
    assertTrue(
        mismatch.calls().stream()
            .allMatch(row -> row.conditionFailure().contains("digest mismatch")));
    String mixed = FixTrace.write(dir.resolve("mixed.adbg"), 5, 7);
    String unknown =
        expect(4, "fixcheck", mixed, "--old", old, "--new", next, "--condition", "Batch#affected");
    assertTrue(unknown.contains("java.lang.System#nanoTime()J"), unknown);
    assertTrue(
        unknown.contains(
            "2 unchanged, 1 changed (0 unexplained), 1 unknown, 1 unfaithful, 7 dropped"),
        unknown);
    assertTrue(unknown.contains("No answer on 1"), unknown);
    var file = EvidenceReader.read(Path.of(mixed + ".fixcheck.adce"));
    assertEquals(
        List.of(new Claim.ChangesExactly(0, 1, List.of(1L, 2L, 5L), List.of(2L))), file.claims());
    assertTrue(Checker.check(file).allAccepted());
    assertTrue(
        expect(
                4,
                "fixcheck",
                FixTrace.write(dir.resolve("lost.adbg"), 1, 1),
                "--old",
                old,
                "--new",
                old)
            .contains("1 dropped"));
  }

  @Test
  @Timeout(180)
  void gateUsesOnePermissionAndKeepsEveryObjection(@TempDir Path dir) throws Exception {
    String old = FixTrace.program(dir.resolve("old"), false);
    String next = FixTrace.program(dir.resolve("new"), true);
    String pair = FixTrace.write(dir.resolve("pair.adbg"), 2, 0);
    String contract = "Batch#process=Batch$Rules#keepsResult";
    String permission = "Batch#process=Batch$Rules#increment";
    String accepted =
        run(
            "gate",
            pair,
            "--old",
            old,
            "--new",
            next,
            "--method",
            "Batch#process",
            "--permission",
            permission,
            "--allow",
            "after/arg[0][0]",
            "--save-known",
            dir.resolve("known").toString(),
            "--before",
            contract,
            "--after",
            contract,
            "--json");
    assertTrue(accepted.contains("\"decision\":\"ACCEPT\""), accepted);
    assertTrue(accepted.contains("\"firstUnchanged\":\"1\""), accepted);
    assertTrue(accepted.contains("\"coveredByContract\":true"), accepted);
    assertTrue(accepted.contains("\"timingsNanos\""), accepted);
    var noop =
        run(
            "gate",
            pair,
            "--old",
            old,
            "--new",
            old,
            "--permission",
            permission,
            "--allow",
            "after/arg[0][0]",
            "--output",
            dir.resolve("noop.adce").toString());
    assertTrue(noop.contains("No contract covers Batch#process"), noop);
    assertTrue(noop.contains("left 2 calls unchanged"), noop);
    assertTrue(accepted.contains("\"changed\":1"), accepted);
    assertTrue(run("check", pair + ".gate.adce", "--old", old, "--new", next).contains("ACCEPTED"));
    var input = dir.resolve("gate.json");
    String config =
        """
      {"recording":"pair.adbg","old":["old"],"new":["new"],"methods":["Batch#process"],
       "before":["Batch#process=Batch$Rules#keepsResult"],
       "after":["Batch#process=Batch$Rules#keepsResult"],
       "permissions":[{"method":"Batch#process","relation":"Batch$Rules#increment","allow":["after/arg[0][0]"]}],
       "output":"from-json.adce"}
      """;
    Files.writeString(input, config);
    var response = run("gate", "--input", input.toString());
    assertTrue(response.contains("\"decision\":\"ACCEPT\""), response);
    assertTrue(Files.mismatch(dir.resolve("from-json.adce"), Path.of(pair + ".gate.adce")) == -1);
    Files.writeString(
        input,
        config
            .replace("from-json.adce", "generated.adce")
            .replace("\"new\":[\"new\"]", "\"new\":[\"old\"],\"generate\":1,\"seed\":1"));
    var generated = run("gate", "--input", input.toString());
    assertTrue(generated.contains("\"decision\":\"ACCEPT\""), generated);
    assertTrue(generated.contains("\"generated\":2"), generated);
    assertTrue(generated.contains("\"novel\":1"), generated);
    assertTrue(generated.contains("\"includeThrows\":false"), generated);
    Files.writeString(
        input,
        config
            .replace("from-json.adce", "throws.adce")
            .replace("\"output\":", "\"generate\":2,\"includeThrows\":true,\"output\":"));
    var withThrows = run("gate", "--input", input.toString());
    assertTrue(withThrows.contains("\"includeThrows\":true"), withThrows);
    Files.writeString(input, config.replace("permissions", "permissons"));
    assertThrows(IllegalArgumentException.class, () -> GateInput.load(input));
    Files.writeString(input, config.replace("\"old\":", "\"old\":[],\"old\":"));
    assertThrows(IOException.class, () -> GateInput.load(input));
    var history = dir.resolve("known");
    assertEquals(3, Files.readAllLines(history).size());
    String again = FixTrace.write(dir.resolve("updated.adbg"), 2, 0, true);
    String followed =
        run(
            "gate",
            again,
            "--old",
            next,
            "--new",
            next,
            "--before",
            contract,
            "--after",
            contract,
            "--known",
            history.toString(),
            "--json");
    assertTrue(followed.contains("\"decision\":\"ACCEPT\""), followed);
    String fewer = FixTrace.write(dir.resolve("first.adbg"), 1, 0);
    String missing =
        expect(
            4, "gate", fewer, "--old", old, "--new", next, "--known", history.toString(), "--json");
    assertTrue(missing.contains("NOT_ON_HEAD"), missing);
    assertTrue(missing.contains("MISSING_CALL"), missing);
    String denied =
        expect(
            4,
            "gate",
            pair,
            "--old",
            old,
            "--new",
            next,
            "--output",
            dir.resolve("refactor.adce").toString());
    assertTrue(denied.contains("#2  UNEXPLAINED"), denied);
    assertTrue(denied.contains("after/arg[0][0]"), denied);
    assertTrue(denied.contains("Before  Snapshot"), denied);
    String mixed = FixTrace.write(dir.resolve("mixed.adbg"), 5, 7);
    String stopped =
        expect(
            4,
            "gate",
            mixed,
            "--old",
            old,
            "--new",
            next,
            "--after",
            "Batch#process=Batch$Rules#silent",
            "--permission",
            permission,
            "--allow",
            "after/arg[0][0]",
            "--json");
    for (String part :
        List.of(
            "STOP",
            "\"example\":{\"tag\":\"Example\"",
            "INCOMPARABLE",
            "java.lang.System#nanoTime()J",
            "UNFAITHFUL",
            "UNJUDGED",
            "DROPPED",
            "\"rebased\":[{",
            "\"underStrictRule\":{",
            "\"unfaithful\":0",
            "\"dropped\":\"7\"")) assertTrue(stopped.contains(part), stopped);
    // Nobody can take the claim about call 4 for one about its record, which says -1.
    String proof = mixed + ".gate.adce";
    assertTrue(expect(4, "check", proof).contains("FOLLOWS BY A RULE WITHOUT PROOF"));
    String checked = run("check", proof, "--old", old, "--new", next);
    assertTrue(checked.contains("on the calls [4] what was recorded"), checked);
    Files.writeString(
        input,
        """
        {"recording":"mixed.adbg","old":["old"],"new":["old"],"output":"strict.adce",
         "strictRecording":true}
        """);
    String strict = expect(4, "gate", "--input", input.toString());
    assertTrue(strict.contains("\"unfaithful\":1"), strict);
    assertTrue(strict.contains("\"rebased\":[]"), strict);
    String text =
        expect(
            4,
            "gate",
            mixed,
            "--old",
            old,
            "--new",
            old,
            "--output",
            dir.resolve("text.adce").toString());
    assertTrue(text.contains("Under the strict rule  STOP  1 calls INCOMPARABLE"), text);
    assertTrue(text.contains("Re-based 1 of 5 calls of Batch#process"), text);
    assertTrue(text.contains("#4 differs first at outcome/return  recorded -1, replayed 4"), text);
    expect(2, "gate", mixed, "--old", old, "--new", old, "--generate", "1", "--strict-recording");
  }
}
