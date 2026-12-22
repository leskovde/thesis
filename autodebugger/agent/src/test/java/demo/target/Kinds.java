package demo.target;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Scanner;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/** Passes one object of each kind to a method, once per line of input. */
public final class Kinds {
  private Kinds() {}

  record Pair(int left, Object right) {}

  static class Base {
    int value = 1;
  }

  @SuppressWarnings("HidingField") // Two fields of one name are the point.
  static final class Shadow extends Base {
    long value = 2;
    Object self = this;

    @Override
    public String toString() {
      return "shadow " + value + super.value;
    }
  }

  static final class Fragile {
    static int made;

    Fragile(int x) {
      if (x < 0) {
        throw new IllegalArgumentException("negative");
      }
      made++;
    }
  }

  /** Uses the object the way programs do and returns it, so that before, after and result count. */
  static Object use(String kind, Object value) {
    Object text = value.getClass().isArray() ? value.getClass() : value.toString();
    return new Object[] {value, text};
  }

  static String clock(String zone) {
    return System.currentTimeMillis() + zone + LocalDate.now(ZoneId.of("UTC")).getYear();
  }

  static int change(Map<String, List<Integer>> map) {
    map.computeIfAbsent("new", k -> new ArrayList<>()).add(4);
    map.get("old").remove(0);
    return map.size();
  }

  @SuppressWarnings({"JdkObsolete", "JavaUtilDate"}) // Old classes are kinds of objects as well.
  public static void main(String[] args) {
    Scanner input = new Scanner(System.in, "UTF-8");
    System.out.println("ready");
    while (input.hasNextLine()) {
      input.nextLine();
      List<Object> list = new ArrayList<>(List.of("a", 1, 2.5, 'c'));
      list.add(null);
      Map<Object, Object> map = new HashMap<>();
      for (int i = 0; i < 20; i++) {
        map.put("key" + i, (long) i);
      }
      use("string", "příliš žluťoučký");
      use("boxed", 1234567);
      use("bytes", new byte[] {1, -1});
      use("nested array", new Object[] {new int[] {1}, null, new String[][] {{"x"}}});
      use("ArrayList", list);
      use("LinkedList", new LinkedList<>(list));
      use("ArrayDeque", new ArrayDeque<>(List.of(1, 2)));
      use("PriorityQueue", new PriorityQueue<>(List.of(3, 1, 2)));
      use("Arrays.asList", Arrays.asList("p", "q"));
      use("List.of 1", List.of("p"));
      use("Set.of 1", Set.of("p"));
      use("List.of 2", List.of("p", "q"));
      use("List.of 3", List.of("p", "q", "r"));
      use("Set.of", Set.of("p", "q", "r", "s"));
      use("Map.of", Map.of("p", 1, "q", 2, "r", 3));
      use("HashMap", map);
      use("LinkedHashMap", new LinkedHashMap<>(map));
      use("HashSet", new HashSet<>(map.keySet()));
      use("LinkedHashSet", new LinkedHashSet<>(list));
      use("TreeMap", new TreeMap<>(Map.of("b", 1, "a", 2)));
      use("EnumMap", new EnumMap<>(Map.of(TimeUnit.DAYS, 1)));
      use("ConcurrentHashMap", new ConcurrentHashMap<>(map));
      use("Hashtable", new Hashtable<>(map));
      IdentityHashMap<Object, Object> identity = new IdentityHashMap<>();
      identity.put(TimeUnit.DAYS, 1);
      use("IdentityHashMap", identity);
      use("emptyList", Collections.emptyList());
      use("List.of 0", List.of());
      use("Map.of 0", Map.of());
      use("unmodifiable", Collections.unmodifiableList(list));
      use("synchronized", Collections.synchronizedMap(new HashMap<>(Map.of(1, 2))));
      use("subList", list.subList(1, 3));
      use("enum", TimeUnit.DAYS);
      use("class", String.class);
      use("record", new Pair(1, new Pair(2, "x")));
      use("shadow", new Shadow());
      StringBuilder builder = new StringBuilder();
      builder.append("text").append(input.delimiter());
      use("StringBuilder", builder);
      use("AtomicLong", new AtomicLong(5));
      use("BitSet", BitSet.valueOf(new long[] {5}));
      use("BigDecimal", new BigDecimal("12.50"));
      use("LocalDate", LocalDate.of(2026, 12, 22));
      use("LocalDateTime", LocalDateTime.of(2026, 12, 22, 5, 0));
      use("ZonedDateTime", ZonedDateTime.parse("2026-12-22T05:00:00+01:00[Europe/Prague]"));
      use("Duration", Duration.ofMillis(1500));
      use("Date", new java.util.Date(5));
      use("UUID", new UUID(1, 2));
      use("Optional", Optional.of("x"));
      use("Optional.empty", Optional.empty());
      use("Locale", Locale.FRANCE);
      use("Pattern", Pattern.compile("a+b"));
      use("Path", Path.of("some/file"));
      use("Exception", new IllegalStateException("outer", new RuntimeException("inner")));
      clock("Z");
      Map<String, List<Integer>> lists = new HashMap<>();
      lists.put("old", new ArrayList<>(List.of(1, 2)));
      change(lists);
      new Fragile(1);
      try {
        new Fragile(-1);
      } catch (IllegalArgumentException expected) {
        // The exception is the outcome to be recorded.
      }
      System.out.println("done");
    }
  }
}
