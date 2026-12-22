package cz.cuni.mff.d3s.autodebugger.agent.capture;

import cz.cuni.mff.d3s.autodebugger.trace.TraceEvent;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;

/**
 * Lists the entries of the JDK's hash containers in iteration order, without calling application
 * code, taking locks, or creating the views that containers cache in their own fields. Only for
 * exact JDK classes: a subclass could override anything.
 */
final class HashedContents {
  /** Thrown to stop early; carries no stack trace because it is only a signal. */
  static final class TooMany extends RuntimeException {
    TooMany() {
      super(null, null, false, false);
    }
  }

  private static final Slot MAP_TABLE = slot("java.util.HashMap", "table");
  private static final Slot MAP_KEY = slot("java.util.HashMap$Node", "key");
  private static final Slot MAP_VALUE = slot("java.util.HashMap$Node", "value");
  private static final Slot MAP_NEXT = slot("java.util.HashMap$Node", "next");
  private static final Slot LINKED_HEAD = slot("java.util.LinkedHashMap", "head");
  private static final Slot LINKED_ORDER = slot("java.util.LinkedHashMap", "accessOrder");
  private static final Slot LINKED_AFTER = slot("java.util.LinkedHashMap$Entry", "after");
  private static final Slot SET_MAP = slot("java.util.HashSet", "map");
  private static final Slot OLD_TABLE = slot("java.util.Hashtable", "table");
  private static final Slot OLD_KEY = slot("java.util.Hashtable$Entry", "key");
  private static final Slot OLD_VALUE = slot("java.util.Hashtable$Entry", "value");
  private static final Slot OLD_NEXT = slot("java.util.Hashtable$Entry", "next");

  private static final Slot SALT = slot("java.util.ImmutableCollections", "SALT32L");
  private static final Slot REVERSE = slot("java.util.ImmutableCollections", "REVERSE");

  private HashedContents() {}

  /** What this JVM drew for all its immutable sets and maps. */
  static TraceEvent.ImmutableOrder immutableOrder() {
    return new TraceEvent.ImmutableOrder(SALT.bits(null), REVERSE.bits(null) != 0);
  }

  static boolean isAccessOrdered(Object container) {
    return container.getClass().getName().equals("java.util.LinkedHashMap")
        && LINKED_ORDER.bits(container) != 0;
  }

  /** Adds each key followed by its value (null for sets). */
  static void read(Object container, List<@Nullable Object> pairs, long limit) {
    BiConsumer<@Nullable Object, @Nullable Object> add =
        (key, value) -> {
          if (pairs.size() / 2 >= limit) {
            throw new TooMany();
          }
          pairs.add(key);
          pairs.add(value);
        };
    switch (container.getClass().getName()) {
      case "java.util.HashMap" -> buckets(container, add);
      case "java.util.LinkedHashMap" -> linked(container, add);
      case "java.util.HashSet", "java.util.LinkedHashSet" -> {
        Object map = SET_MAP.reference(container);
        BiConsumer<@Nullable Object, @Nullable Object> addKey =
            (key, present) -> add.accept(key, null);
        if (map != null && map.getClass().getName().equals("java.util.LinkedHashMap")) {
          linked(map, addKey);
        } else if (map != null) {
          buckets(map, addKey);
        }
      }
      case "java.util.Hashtable" -> hashtable(container, add);
      case "java.util.concurrent.ConcurrentHashMap" ->
          ((ConcurrentHashMap<?, ?>) container).forEach(add);
      case "java.util.IdentityHashMap" -> ((IdentityHashMap<?, ?>) container).forEach(add);
      case "java.util.ImmutableCollections$MapN" -> ((Map<?, ?>) container).forEach(add);
      case "java.util.ImmutableCollections$SetN" ->
          ((Set<?>) container).forEach(element -> add.accept(element, null));
      default -> throw new IllegalArgumentException(container.getClass().getName());
    }
  }

  private static void buckets(Object map, BiConsumer<@Nullable Object, @Nullable Object> add) {
    @Nullable Object[] table = (@Nullable Object[]) MAP_TABLE.reference(map);
    if (table != null) {
      for (Object bucket : table) {
        for (Object node = bucket; node != null; node = MAP_NEXT.reference(node)) {
          add.accept(MAP_KEY.reference(node), MAP_VALUE.reference(node));
        }
      }
    }
  }

  private static void linked(Object map, BiConsumer<@Nullable Object, @Nullable Object> add) {
    Object node = LINKED_HEAD.reference(map);
    while (node != null) {
      add.accept(MAP_KEY.reference(node), MAP_VALUE.reference(node));
      node = LINKED_AFTER.reference(node);
    }
  }

  private static void hashtable(Object map, BiConsumer<@Nullable Object, @Nullable Object> add) {
    @Nullable Object[] table = (@Nullable Object[]) OLD_TABLE.reference(map);
    for (int i = table == null ? -1 : table.length - 1; table != null && i >= 0; i--) {
      for (Object node = table[i]; node != null; node = OLD_NEXT.reference(node)) {
        add.accept(OLD_KEY.reference(node), OLD_VALUE.reference(node));
      }
    }
  }

  private static Slot slot(String owner, String field) {
    try {
      return Memory.slot(Class.forName(owner, false, null).getDeclaredField(field));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("unknown JDK layout: " + owner + "." + field, e);
    }
  }
}
