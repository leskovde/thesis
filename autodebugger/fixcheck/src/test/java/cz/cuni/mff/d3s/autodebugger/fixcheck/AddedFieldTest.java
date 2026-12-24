package cz.cuni.mff.d3s.autodebugger.fixcheck;

import static cz.cuni.mff.d3s.autodebugger.fixcheck.FixReport.Status.*;
import static org.junit.jupiter.api.Assertions.*;

import cz.cuni.mff.d3s.autodebugger.evidence.*;
import cz.cuni.mff.d3s.autodebugger.experiment.EvidenceWriter;
import cz.cuni.mff.d3s.autodebugger.experiment.IsolatedRerun;
import cz.cuni.mff.d3s.autodebugger.replay.*;
import cz.cuni.mff.d3s.autodebugger.trace.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.*;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

/**
 * A new version whose classes have more fields. Each case is one method of the program, called once
 * on a state that the old version made. All cases share the two versions and their replays.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AddedFieldTest {
  /** What comes between «and» is only in the new version. */
  private static final String PROGRAM =
      """
      package demo;
      import java.io.*;
      import java.lang.invoke.*;
      import java.util.*;
      import java.util.concurrent.*;
      import java.util.concurrent.atomic.*;
      public final class Shop {
        public record Key(String sku, int band«, int tier») {
          «Key(String sku, int band) { this(sku, band, 3); }»
        }
        /** The new component does not take part in anything. */
        public record Named(String name«, int extra») {
          «Named(String name) { this(name, 3); }»
          @Override public boolean equals(Object o) { return o instanceof Named n && n.name.equals(name); }
          @Override public int hashCode() { return name.hashCode(); }
          @Override public String toString() { return name; }
        }
        public static class Item implements Cloneable, Serializable {
          int price;
          «volatile int extra = 7; final int fixed;»
          Item(int price) { this.price = price; «this.fixed = 8;» }
          Item copy() throws CloneNotSupportedException { return (Item) clone(); }
        }
        static final class Tagged extends Item { int tag = 1; Tagged(int price) { super(price); } }
        enum Constant { ONE; final int price = 5; «final int fixed = 8;» }
        enum Mutable { ONE; final int price = 5; «int extra = 7;» }
        static final Bare SHARED = new Bare();
        static final Item BASE = new Item(9);
        /** Equal keys can have different hashes. */
        public record Odd(String name«, int extra») {
          «Odd(String name) { this(name, 3); }»
          @Override public boolean equals(Object o) { return o instanceof Odd n && n.name.equals(name); }
          @Override public int hashCode() { return name.hashCode()« + extra»; }
        }
        static final class Bare { «int only = 1;» }
        static final class Lost { int kept; «/*» int gone; «*/» «int fresh;» }
        static final class Renamed { int «new»name; }
        static final class Retyped { «long» «/*» int «*/» count; }
        «static final int LIMIT = 5; static int seen = 4; static int counted;»
        Object one; Object two; Map<Object, Object> map; Set<Object> set; int calls;
        Shop() {}
        public static Shop make(String kind) {
          Shop shop = new Shop();
          switch (kind) {
            case "item" -> { shop.one = new Item(5); shop.two = new Item(5); }
            case "constant" -> shop.one = Constant.ONE;
            case "base" -> shop.one = BASE;
            case "mutable" -> shop.one = Mutable.ONE;
            case "shared" -> shop.one = SHARED;
            case "odd" -> shop.map = new HashMap<>(Map.of(new Odd("n"), 1));
            case "tagged" -> shop.one = new Tagged(5);
            case "bare" -> shop.one = new Bare();
            case "lost" -> shop.one = new Lost();
            case "renamed" -> shop.one = new Renamed();
            case "retyped" -> shop.one = new Retyped();
            case "keys" -> { shop.one = new Key("a", 1); shop.two = new Key("a", 1); }
            case "other keys" -> { shop.one = new Key("a", 1); shop.two = new Key("a", 2); }
            case "named" -> { shop.one = new Named("a"); shop.two = new Named("a"); fill(shop, new HashMap<>(), true); }
            case "hash" -> fill(shop, new HashMap<>(), false);
            case "linked" -> { fill(shop, new LinkedHashMap<>(), false); shop.set = new LinkedHashSet<>(shop.set); }
            case "concurrent" -> fill(shop, new ConcurrentHashMap<>(), false);
            case "immutable" -> shop.map = immutable();
            case "wrapped" -> { fill(shop, new HashMap<>(), false); shop.map = Collections.unmodifiableMap(shop.map); }
            case "list" -> { shop.one = new ArrayList<>(List.of(new Key("a", 1))); }
            default -> {}
          }
          return shop;
        }
        /** Two keys that do not share a place, since the order of such keys cannot be restored. */
        private static Map<Object, Object> immutable() {
          for (int i = 0; ; i++) {
            Map<Object, Object> map = Map.of(new Key("a", i), 1, new Key("b", i), 2);
            var again = Map.copyOf(new LinkedHashMap<>(map));
            if (List.copyOf(again.keySet()).equals(List.copyOf(map.keySet()))) return map;
          }
        }
        private static void fill(Shop shop, Map<Object, Object> map, boolean named) {
          for (int i = 0; i < 20; i++) map.put(named ? new Named("n" + i) : new Key("k" + i, i), (long) i);
          shop.map = map;
          shop.set = new HashSet<>(map.keySet());
        }
      """;

  private record Case(
      String name, String kind, String old, String next, FixReport.Status status, String says) {}

  private static final List<Case> CASES = new ArrayList<>();

  private static void compared(String name, String kind, String old, String next) {
    CASES.add(new Case(name, kind, old, next, UNCHANGED, ""));
  }

  private static void changed(String name, String kind, String old, String next, String path) {
    CASES.add(new Case(name, kind, old, next, CHANGED, path));
  }

  private static void stops(String name, String kind, String old, String next, String says) {
    CASES.add(new Case(name, kind, old, next, UNKNOWN, says));
  }

  static {
    String extra = "demo.Shop$Item.extra";
    String tier = "demo.Shop$Key.tier";
    String price = "return ((Item) one).price;";
    compared("neverRead", "item", price, price);
    compared("neverReadInASubclass", "tagged", price, price);
    String constant = "return ((Constant) one).price;";
    String twoKeys = "map.put(new Key(\"%s\", 1), 1); map.put(new Key(\"%s\", 1), 1); return null;";
    String forth = twoKeys.formatted("x", "y");
    String back = twoKeys.formatted("y", "x");
    changed("otherOrderOfInsertion", "linked", forth, back, "after/");
    compared("orderOfBuckets", "hash", forth, back);
    compared(
        "finalOfAConstant",
        "constant",
        constant,
        "return ((Constant) one).fixed == 8 ? ((Constant) one).price : 0;");
    // The initialiser of the new version has set both, but only one cannot have changed since.
    compared(
        "finalOfABase", "base", price, "Item i = (Item) one; return i.fixed == 8 ? i.price : 0;");
    stops(
        "fieldOfABase",
        "base",
        price,
        "Item i = (Item) one; return i.extra == 7 ? i.price : 0;",
        extra);
    stops(
        "fieldOfAConstant",
        "mutable",
        "return 5;",
        "return ((Mutable) one).extra - 2;",
        "demo.Shop$Mutable.extra");
    compared(
        "enumWrittenFirst",
        "mutable",
        "return 5;",
        "Mutable m = (Mutable) one; m.extra = 5; return m.extra;");
    compared("enumUnread", "mutable", "return 5;", "return 5;");
    stops(
        "fieldOfASharedObject", "shared", "return 1;", "return ((Bare) one).only;", "Shop.SHARED");
    stops(
        "readOfOneNotWritten",
        "item",
        price,
        "Item i = (Item) one; i.extra = 1; return i.fixed == 0 ? i.price : i.price;",
        "demo.Shop$Item.fixed");
    String same = "return map.get(new Odd(\"n\"));";
    stops("equalKeyWithAnotherHash", "odd", same, same, "demo.Shop$Odd.extra");
    String own = "return one.equals(new Key(\"a\", 1));";
    stops("ownEqual", "keys", own, own, tier);
    compared("noFieldBefore", "bare", "return one;", "return one;");
    compared(
        "writtenFirst",
        "item",
        price,
        "Item i = (Item) one; i.extra = 2; return i.price + i.extra - 2;");
    changed(
        "writtenFirstAndMisused",
        "item",
        price,
        "Item i = (Item) one; i.extra = 2; return i.price + i.extra;",
        "outcome/");
    changed("notReadButWrong", "item", price, "return ((Item) one).price + 1;", "outcome/");
    stops("read", "item", price, "Item i = (Item) one; return i.extra == 0 ? 0 : i.price;", extra);
    stops(
        "finalRead",
        "item",
        price,
        "Item i = (Item) one; return i.fixed == 0 ? i.price : i.price;",
        "demo.Shop$Item.fixed");
    stops(
        "readInASubclass",
        "tagged",
        price,
        "Item i = (Item) one; return i.extra == 0 ? i.price : i.price;",
        extra);
    stops(
        "readThroughASubclass",
        "tagged",
        price,
        "return ((Tagged) one).extra == 0 ? ((Item) one).price : ((Item) one).price;",
        extra);
    CASES.add(new Case("misrecorded", "item", price, price, UNFAITHFUL, "Old version differs"));
    stops(
        "readOfTheOnlyField",
        "bare",
        "return 1;",
        "return ((Bare) one).only;",
        "demo.Shop$Bare.only");
    stops(
        "readAfterAnotherWasWritten",
        "item",
        price,
        "((Item) two).extra = 1; return ((Item) one).extra + 5;",
        extra);
    stops(
        "readAndSwallowed",
        "item",
        price,
        "try { int e = ((Item) one).extra; } catch (Throwable t) { } return ((Item) one).price;",
        extra);
    stops(
        "readByAnotherThread",
        "item",
        price,
        "int[] r = new int[1]; Thread t = new Thread(() -> r[0] = ((Item) one).extra); t.start(); t.join(); return ((Item) one).price;",
        "");
    String field = "var f = Item.class.getDeclaredField(\"extra\"); ";
    stops("reflection", "item", price, field + "return f.getInt(one) == 0 ? 5 : 5;", extra);
    stops(
        "reflectionOfAll",
        "item",
        price,
        "for (var f : Item.class.getDeclaredFields()) f.get(one); return ((Item) one).price;",
        "demo.Shop$Item.");
    stops(
        "varHandle",
        "item",
        price,
        "var h = MethodHandles.lookup().findVarHandle(Item.class, \"extra\", int.class); return (int) h.get((Item) one) == 0 ? 5 : 5;",
        extra);
    stops(
        "getter",
        "item",
        price,
        "var h = MethodHandles.lookup().findGetter(Item.class, \"extra\", int.class); return (int) h.invoke((Item) one) == 0 ? 5 : 5;",
        extra);
    stops(
        "unreflected",
        "item",
        price,
        field
            + "var h = MethodHandles.lookup().unreflectGetter(f); return (int) h.invoke((Item) one) == 0 ? 5 : 5;",
        extra);
    stops(
        "updater",
        "item",
        price,
        "var u = AtomicIntegerFieldUpdater.newUpdater(Item.class, \"extra\"); return u.get((Item) one) == 0 ? 5 : 5;",
        extra);
    stops("cloned", "item", "return ((Item) one).copy();", "return ((Item) one).copy();", extra);
    stops(
        "cloneRead",
        "item",
        price,
        "Item c = ((Item) one).copy(); return c.extra == 0 ? c.price : c.price;",
        extra);
    stops(
        "serialized",
        "item",
        price,
        "new ObjectOutputStream(new ByteArrayOutputStream()).writeObject(one); return ((Item) one).price;",
        "");
    compared(
        "ownObject",
        "item",
        "return new Item(3).price;",
        "Item i = new Item(3); return i.extra == 7 && i.fixed == 8 ? i.price : 0;");
    compared("ownObjectInTheResult", "none", "return new Item(3);", "return new Item(3);");

    compared("sameKey", "keys", "return one.equals(one);", "return one.equals(one);");
    compared("otherKey", "other keys", "return one.equals(two);", "return one.equals(two);");
    stops("equalKeys", "keys", "return one.equals(two);", "return one.equals(two);", tier);
    stops(
        "equalKeysInTheJdk",
        "keys",
        "return Objects.equals(one, two);",
        "return Objects.equals(one, two);",
        tier);
    stops(
        "equalToOwn",
        "keys",
        "return one.equals(new Key(\"a\", 1));",
        "return new Key(\"a\", 1).equals(one);",
        tier);
    stops("hashed", "keys", "return one.hashCode() == 0;", "return one.hashCode() == 0;", tier);
    stops(
        "hashedInTheJdk",
        "keys",
        "return Objects.hash(one) == 0;",
        "return Objects.hash(one) == 0;",
        tier);
    stops(
        "hashedByAMap",
        "keys",
        "return new HashMap<>(Map.of(one, 1)).size();",
        "return new HashMap<>(Map.of(one, 1)).size();",
        tier);
    stops(
        "printed",
        "keys",
        "return one.toString().isEmpty();",
        "return one.toString().isEmpty();",
        tier);
    stops(
        "printedByConcatenation",
        "keys",
        "return (one + \"\").isEmpty();",
        "return (one + \"\").isEmpty();",
        tier);
    stops("accessor", "keys", "return 1;", "return ((Key) one).tier() == 9 ? 1 : 1;", tier);
    stops(
        "searchedInAList",
        "list",
        "return ((List<?>) one).contains(new Key(\"a\", 1));",
        "return ((List<?>) one).contains(new Key(\"a\", 1));",
        tier);
    compared(
        "notInAList",
        "list",
        "return ((List<?>) one).contains(new Key(\"b\", 1));",
        "return ((List<?>) one).contains(new Key(\"b\", 1));");

    compared(
        "ownMethods",
        "named",
        "return one.equals(two) && one.hashCode() == two.hashCode() ? one.toString() : null;",
        "return one.equals(two) && one.hashCode() == two.hashCode() ? one.toString() : null;");
    compared(
        "ownMethodsInAMap",
        "named",
        "return map.get(new Named(\"n3\"));",
        "return map.get(new Named(\"n3\"));");

    for (String kind : List.of("hash", "linked", "concurrent")) {
      String id = "In" + kind.substring(0, 1).toUpperCase(Locale.ROOT) + kind.substring(1);
      String miss = "return map.computeIfAbsent(new Key(\"new\", 1), k -> 1L);";
      compared("miss" + id, kind, miss, miss);
      changed("wrongMiss" + id, kind, miss, miss.replace("1L", "2L"), "");
      for (var hit :
          Map.of(
                  "get",
                  "return map.get(new Key(\"k3\", 3));",
                  "put",
                  "return map.put(new Key(\"k3\", 3), 5L);",
                  "compute",
                  miss.replace("new\"", "k1\""))
              .entrySet())
        stops(hit.getKey() + "Hit" + id, kind, hit.getValue(), hit.getValue(), tier);
      String add = "return set.add(new Key(\"new\", 1));";
      if (!kind.equals("concurrent")) compared("add" + id, kind, add, add);
      compared(
          "size" + id, kind, "return map.size() + set.size();", "return map.size() + set.size();");
      compared(
          "clear" + id,
          kind,
          "map.clear(); set.clear(); return map;",
          "map.clear(); set.clear(); return map;");
      String refill =
          "map.clear(); map.put(new Key(\"k3\", 3), 1L); return map.get(new Key(\"k3\", 3));";
      compared("refill" + id, kind, refill, refill);
      for (var use :
          Map.of(
                  "iterate", "int n = 0; for (Object k : map.keySet()) n++; return n;",
                  "print", "return map.toString().isEmpty();",
                  "copy", "return new ArrayList<>(map.values()).size();",
                  "handOver", "return new HashMap<>(map).size();",
                  "forEach", "int[] n = new int[1]; map.forEach((k, v) -> n[0]++); return n[0];")
              .entrySet()) stops(use.getKey() + id, kind, use.getValue(), use.getValue(), "");
    }
    stops(
        "getInImmutable",
        "immutable",
        "return map.get(new Key(\"new\", 1));",
        "return map.get(new Key(\"new\", 1));",
        "");
    compared("immutableLeftAlone", "immutable", "return 1;", "return 1;");
    stops(
        "getInWrapped",
        "wrapped",
        "return map.get(new Key(\"new\", 1));",
        "return map.get(new Key(\"new\", 1));",
        "");

    compared("staticConstant", "none", "return 5;", "return LIMIT;");
    stops("staticRead", "none", "return 4;", "return seen;", "seen");
    compared("staticWrittenFirst", "none", "return 4;", "counted = 4; return counted;");

    stops("removed", "lost", "return 1;", "return 1;", "Lost");
    stops("renamed", "renamed", "return 1;", "return 1;", "Renamed");
    stops("retyped", "retyped", "return 1;", "return 1;", "Retyped");
  }

  @TempDir static Path folder = Path.of("");
  private FixCheck.@org.jspecify.annotations.Nullable Result result;
  private final Map<Long, Case> cases = new HashMap<>();
  private Path oldPath = folder;
  private Path newPath = folder;

  private static Path compile(boolean next) throws Exception {
    Path home = Files.createDirectory(folder.resolve(next ? "new" : "old"));
    StringBuilder source = new StringBuilder(PROGRAM.replaceAll("(?s)«(.*?)»", next ? "$1" : ""));
    for (Case one : CASES)
      source
          .append("  public Object ")
          .append(one.name())
          .append("() throws Throwable { calls++; ")
          .append(next ? one.next() : one.old())
          .append(" }\n");
    Path file = Files.writeString(home.resolve("Shop.java"), source.append("}\n"));
    var javac = Objects.requireNonNull(ToolProvider.getSystemJavaCompiler());
    assertEquals(
        0,
        javac.run(null, null, null, "-proc:none", "--release", "17", "-d", "" + home, "" + file));
    return home;
  }

  private static Snapshot capture(Class<?> type, Object value) throws IllegalAccessException {
    var seen = ReflectiveCapture.snapshot(new Class<?>[] {type}, new Object[] {value});
    if (value == null || !type.getName().equals("demo.Shop")) return seen;
    Value one = Snapshot.references(seen.nodes().get(0)).get(0);
    if (!(one instanceof Value.Ref ref) || !isBase(seen.nodes().get(ref.node()))) return seen;
    // The recorder lists the statics that a call can reach. Here it is only this one.
    return new Snapshot(
        seen.nodes(), seen.roots(), List.of(new Snapshot.StaticField("demo.Shop", "BASE", one)));
  }

  private static boolean isBase(HeapNode node) {
    return node.type().equals("demo.Shop$Item")
        && Snapshot.references(node).equals(List.of(new Value.Primitive(PrimitiveType.INT, 9)));
  }

  @BeforeAll
  void compareAll() throws Exception {
    oldPath = compile(false);
    newPath = compile(true);
    List<CallRecord> calls = new ArrayList<>();
    try (var loader = new URLClassLoader(new URL[] {oldPath.toUri().toURL()})) {
      Class<?> type = loader.loadClass("demo.Shop");
      for (Case one : CASES) {
        Object shop = type.getMethod("make", String.class).invoke(null, one.kind());
        Snapshot before = capture(type, shop);
        Object returned = type.getMethod(one.name()).invoke(shop);
        if (one.status() == UNFAITHFUL) returned = "something else";
        long id = calls.size() + 1L;
        cases.put(id, one);
        calls.add(
            new CallRecord(
                id,
                OptionalLong.empty(),
                new MethodRef("demo.Shop", one.name(), "()Ljava/lang/Object;"),
                1,
                "main",
                0,
                1,
                new CallSite("Test", "test", "Test.java", 1),
                new Ambient("en", "UTC", Map.of()),
                before,
                List.of(),
                new Outcome.Returned(capture(Object.class, returned)),
                capture(type, shop),
                List.of()));
      }
    }
    result =
        new FixCheck(List.of(oldPath), List.of(newPath), Duration.ofSeconds(30), Optional.empty())
            .check(
                new Recording(calls, Set.of(), 0, List.of(), Optional.of(order())),
                Set.of(),
                (c, r, a, b) -> {});
  }

  /** What this JVM drew for all its immutable sets and maps, as the recorder saves it. */
  private static TraceEvent.ImmutableOrder order() throws ReflectiveOperationException {
    Class<?> type = Class.forName("java.util.ImmutableCollections");
    var salt = type.getDeclaredField("SALT32L");
    var reverse = type.getDeclaredField("REVERSE");
    salt.setAccessible(true);
    reverse.setAccessible(true);
    return new TraceEvent.ImmutableOrder(salt.getLong(null), reverse.getBoolean(null));
  }

  private FixCheck.Result result() {
    return Objects.requireNonNull(result);
  }

  @TestFactory
  Stream<DynamicTest> eachCase() {
    return result().report().calls().stream()
        .map(
            row -> {
              Case one = Objects.requireNonNull(cases.get(row.id()));
              return DynamicTest.dynamicTest(
                  one.name(),
                  () -> {
                    assertEquals(one.status(), row.status(), row::toString);
                    String text = row.reason() + row.difference();
                    assertTrue(text.contains(one.says()), row::toString);
                  });
            });
  }

  private static final Claim.NewField EXTRA = new Claim.NewField("demo.Shop$Item", "extra");

  private long expected(Predicate<Case> which) {
    return CASES.stream()
        .filter(c -> Set.of(UNCHANGED, CHANGED).contains(c.status()) && which.test(c))
        .count();
  }

  @Test
  void theReportCountsTheCallsWithAddedFields() {
    var uses = result().report().added();
    long items =
        expected(
            c ->
                Set.of("item", "tagged", "base").contains(c.kind())
                    || c.name().equals("ownObjectInTheResult"));
    assertTrue(uses.contains(new FixReport.AddedUse("demo.Shop$Item", "extra", (int) items)));
    assertTrue(uses.contains(new FixReport.AddedUse("demo.Shop$Item", "fixed", (int) items)));
    assertTrue(uses.contains(new FixReport.AddedUse("demo.Shop$Mutable", "extra", 2)));
    assertTrue(uses.contains(new FixReport.AddedUse("demo.Shop$Bare", "only", 1)));
    assertEquals(
        Set.of(
            "demo.Shop$Item",
            "demo.Shop$Bare",
            "demo.Shop$Key",
            "demo.Shop$Named",
            "demo.Shop$Constant",
            "demo.Shop$Mutable"),
        uses.stream().map(FixReport.AddedUse::declaringClass).collect(Collectors.toSet()));
  }

  @Test
  void theEvidenceSaysWhatWasLeftOut() throws Exception {
    Path file = folder.resolve("evidence.adce");
    EvidenceWriter.write(file, result().evidence());
    var evidence = EvidenceReader.read(file);
    assertEquals(result().evidence(), evidence);
    String text = Checker.check(evidence).toString();
    assertTrue(text.contains("not counting the added fields") && text.contains("Item.extra"), text);
    Set<Long> claimed = new HashSet<>();
    for (var ruling : Checker.check(evidence).rulings()) {
      Claim claim = ruling.claim() instanceof Claim.WithGaps g ? g.claim() : ruling.claim();
      boolean leaving = claim instanceof Claim.LeavingOut;
      if (leaving) assertEquals(Report.Status.WITHOUT_PROOF, ruling.status(), ruling::toString);
      else
        assertTrue(
            Set.of(Report.Status.ACCEPTED, Report.Status.WITH_GAPS).contains(ruling.status()),
            ruling::toString);
      if (claim instanceof Claim.LeavingOut out) {
        assertTrue(out.fields().contains(EXTRA));
        claim = out.claim();
      }
      var exact = assertInstanceOf(Claim.ChangesExactly.class, claim);
      claimed.addAll(exact.calls());
      for (long id : exact.calls()) {
        Case one = Objects.requireNonNull(cases.get(id));
        assertEquals(one.status() == CHANGED, exact.changed().contains(id), one::name);
        if (one.kind().equals("item")) assertTrue(leaving, one::name);
        if (one.name().equals("staticConstant")) assertFalse(leaving, one::name);
      }
    }
    assertEquals(expected(c -> true), claimed.size());
  }

  @Test
  void theEvidenceHoldsWhenItIsRunAgain() {
    var evidence = result().evidence();
    var timeout = Duration.ofSeconds(30);
    var recorded = List.of(oldPath);
    var order = evidence.order();
    try (var old = new Replayer(recorded, Set.of(), timeout, recorded, Set.of(), order);
        var next = new Replayer(List.of(newPath), Set.of(), timeout, recorded, Set.of(), order)) {
      var workers = Map.of("old", old, "new", next);
      var report = Checker.check(evidence, IsolatedRerun.ofVersions(workers));
      assertTrue(report.allConfirmed(), report::toString);
      assertFalse(report.allAccepted());
      // Whoever only wants to know whether a fixed version agrees learns nothing from it.
      assertFalse(Checker.check(evidence, new IsolatedRerun(workers)).allConfirmed());
    }
  }

  private Report.Status ruling(Claim claim, List<Trial> trials) {
    var e = result().evidence();
    var forged =
        new Evidence(e.versions(), e.order(), e.calls(), e.rule(), trials, List.of(claim), "");
    return Checker.check(forged).rulings().get(0).status();
  }

  private long id(String name) {
    for (var one : cases.entrySet()) if (one.getValue().name().equals(name)) return one.getKey();
    throw new NoSuchElementException(name);
  }

  @Test
  void theCheckerRefusesMoreThanWasCompared() {
    var trials = result().evidence().trials();
    var tier = List.of(new Claim.NewField("demo.Shop$Key", "tier"));
    // The new version put the same keys in another order.
    long moved = id("missInHash");
    var same = new Claim.ChangesExactly(0, 1, List.of(moved), List.of());
    assertEquals(Report.Status.WITHOUT_PROOF, ruling(new Claim.LeavingOut(tier, same), trials));
    assertEquals(Report.Status.REJECTED, ruling(same, trials));
    assertEquals(
        Report.Status.REJECTED, ruling(new Claim.LeavingOut(List.of(EXTRA), same), trials));

    long wrong = id("wrongMissInHash");
    for (long id : List.of(moved, wrong)) {
      List<Long> opposite = id == moved ? List.of(id) : List.of();
      var claim = new Claim.ChangesExactly(0, 1, List.of(id), opposite);
      assertEquals(Report.Status.REJECTED, ruling(new Claim.LeavingOut(tier, claim), trials));
    }

    // A field that the trials do show was there to be compared.
    long changed = id("notReadButWrong");
    var price = List.of(new Claim.NewField("demo.Shop$Item", "price"));
    var claim = new Claim.ChangesExactly(0, 1, List.of(changed), List.of(changed));
    assertEquals(Report.Status.ACCEPTED, ruling(claim, trials));
    assertEquals(Report.Status.REJECTED, ruling(new Claim.LeavingOut(price, claim), trials));
  }
}
