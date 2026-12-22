package demo.target;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Iterates immutable collections, whose order each JVM draws at random. */
public final class Orders {
  private Orders() {}

  static String order(int size, Set<Integer> set, Map<Integer, Integer> map) {
    return set + " " + map.keySet();
  }

  static int one(List<String> list, Set<String> set) {
    return list.size() + set.size();
  }

  public static void main(String[] args) throws Exception {
    BufferedReader in =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    System.out.println("ready");
    while (in.readLine() != null) {
      for (int size = 3; size <= 40; size++) {
        // Even numbers below the size of the table: every key gets the slot of its own value.
        Map<Integer, Integer> map =
            IntStream.range(0, size)
                .mapToObj(i -> 2 * i)
                .collect(Collectors.toUnmodifiableMap(Function.identity(), Function.identity()));
        order(size, Set.copyOf(map.keySet()), map);
      }
      one(List.of("a"), Set.of("a"));
      System.out.println("done");
    }
  }
}
