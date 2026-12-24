package cz.cuni.mff.d3s.autodebugger.gate;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Which methods of a changed record somebody wrote, so that they have to run. */
class RecordCodeTest {
  private static final String OLD = "public record Key(String sku, int band) {}";
  @TempDir Path dir = Path.of(".");
  private int versions;

  private Path compile(String source) throws Exception {
    Path folder = Files.createDirectory(dir.resolve("v" + versions++));
    if (source.isEmpty()) return folder;
    Path file = Files.writeString(folder.resolve("Key.java"), source);
    var javac = ToolProvider.getSystemJavaCompiler();
    assertEquals(0, javac.run(null, null, null, "-proc:none", "--release", "17", "" + file));
    return folder;
  }

  private Set<String> mustRun(String old, String next) throws Exception {
    var delta = Bytecode.compare(List.of(compile(old)), List.of(compile(next)));
    for (var method : delta.changed())
      assertFalse(
          delta
              .structure()
              .contains("Changed code that the compiler wrote for a record " + method));
    return delta.changed().stream().map(m -> m.name()).collect(Collectors.toSet());
  }

  @Test
  void codeOfTheCompilerNeedNotRun() throws Exception {
    String next = "public record Key(String sku, int band, long tier, double[] rates) {}";
    assertEquals(Set.of("<init>"), mustRun(OLD, next));
    assertEquals(Set.of("<init>"), mustRun("", next));
    // The same fields in another order. The accessors have not changed.
    assertEquals(Set.of("<init>"), mustRun(OLD, "public record Key(int band, String sku) {}"));
    var delta = Bytecode.compare(List.of(compile(OLD)), List.of(compile(next)));
    String text = String.join("\n", delta.structure());
    for (String method : List.of("equals(", "hashCode(", "toString(", "tier(", "rates("))
      assertTrue(text.contains("compiler wrote for a record Key#" + method), text);
  }

  @Test
  void codeOfAPersonHasToRun() throws Exception {
    String record = "public record Key(String sku, int band, int tier) { %s }";
    Map<String, String> written = new LinkedHashMap<>();
    written.put("public synchronized int tier() { return tier; }", "tier");
    written.put("public int tier() { return band; }", "tier");
    written.put("public int tier() { return tier + 1; }", "tier");
    written.put("public int tier() { System.gc(); return tier; }", "tier");
    written.put("public int tier() { try { return tier; } finally { System.gc(); } }", "tier");
    written.put("public int tier(int other) { return tier; }", "tier");
    written.put("public int other() { return tier; }", "other");
    written.put("public boolean equals(Object o) { return o == this; }", "equals");
    written.put("public int hashCode() { return tier; }", "hashCode");
    written.put("public int hashCode() { return java.util.Objects.hash(sku, band); }", "hashCode");
    written.put("public String toString() { return sku; }", "toString");
    for (var one : written.entrySet())
      assertEquals(
          Set.of("<init>", one.getValue()),
          mustRun(OLD, record.formatted(one.getKey())),
          one.getKey());
  }

  @Test
  void droppingWhatAPersonWroteIsAChangeToo() throws Exception {
    String own = "public record Key(String sku) { public int hashCode() { return 1; } }";
    assertEquals(Set.of("hashCode"), mustRun(own, "public record Key(String sku) {}"));
    String loud = "public record Key(String sku) { public String sku() { return sku + 1; } }";
    assertEquals(Set.of("sku"), mustRun(loud, "public record Key(String sku) {}"));
    String plain = "public class Key { public String sku() { return null; } }";
    assertEquals(
        Set.of("<init>", "sku", "equals", "hashCode", "toString"),
        mustRun(plain, "public record Key(String sku) {}"));
  }

  @Test
  void aClassThatOnlyLooksLikeARecordHasNoGeneratedCode() throws Exception {
    assertEquals(
        Set.of("<init>", "sku"),
        mustRun("", "public class Key { String sku; public String sku() { return sku; } }"));
  }
}
